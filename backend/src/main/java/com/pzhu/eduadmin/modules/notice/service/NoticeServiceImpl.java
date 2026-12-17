package com.pzhu.eduadmin.modules.notice.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.support.SFunction;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.common.QueryHelper;
import com.pzhu.eduadmin.modules.notice.entity.Notice;
import com.pzhu.eduadmin.modules.notice.mapper.NoticeMapper;
import com.pzhu.eduadmin.modules.statistics.service.OperationLogService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class NoticeServiceImpl implements NoticeService {

    private final NoticeMapper noticeMapper;
    private final OperationLogService operationLogService;

    /**
     * INC-126：公告投递到通知中心。
     *
     * <p>原实现只把公告写进 {@code notice} 表并记一条操作日志，用户端只能主动进公告列表才能看到——
     * 而系统里其它对外承诺（调课、发证、退费、课次变更）全部走通知中心 + SSE 实时推送，
     * 管理员以为「发了公告就等于告知了」，实际上一部分家长/教师从不打开公告页，公告形同未发布。</p>
     *
     * <p>说明（有意不做的事）：本条只做「投递 + 通知已读」，不复用 {@code notice} 表做已读回执。
     * 已读状态记录在 {@code notification.is_read} 上，可回答「谁收到过这条公告」；
     * 若业务要求「谁确认读过公告正文」，需要另建 notice_read 明细表，属新需求、不在本条范围。</p>
     */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.pzhu.eduadmin.modules.notification.service.NotificationService notificationService;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.pzhu.eduadmin.modules.user.mapper.UserMapper userMapper;

    /** 单次公告投递的最大接收人，防止误发 ALL 时把通知表瞬间打爆。 */
    private static final int NOTICE_DISPATCH_LIMIT = 5000;

    /**
     * 本进程已投递公告的轻量去重集合：键为 {@code noticeId + ":" + updateTime}。
     * 定时兜底任务每分钟回扫一次，若每次都重新解析接收人并逐人查通知去重表，
     * 7 天窗口内的历史公告会持续产生无效查询；内存记一笔后同一版本只投递一次，
     * 公告正文被改（updateTime 变化）会得到新键并正常重投。上限兜底防长期运行无限增长。
     */
    private final java.util.Set<String> dispatchedInProcess = java.util.concurrent.ConcurrentHashMap.newKeySet();

    private static final int DISPATCHED_IN_PROCESS_MAX = 5000;

    /** 进程内投递去重键：公告 ID + 更新时间（无更新时间的历史公告退化为仅按 ID）。 */
    private String dispatchKey(Notice notice) {
        if (notice == null || notice.getId() == null) {
            return null;
        }
        return notice.getId() + ":" + (notice.getUpdateTime() != null
                ? notice.getUpdateTime().truncatedTo(java.time.temporal.ChronoUnit.SECONDS) : "");
    }

    /** 统一把时间截断到秒：MySQL DATETIME 不保存纳秒，内存时间与回查时间必须同精度。 */
    private static java.time.LocalDateTime versionOf(java.time.LocalDateTime time) {
        return time == null ? null : time.truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
    }

    private static final Map<String, SFunction<Notice, ?>> NOTICE_SORT_MAP = Map.of(
            "id", Notice::getId,
            "title", Notice::getTitle,
            "publishTime", Notice::getPublishTime
    );

    /** 公告接收范围白名单：ALL / PARENT / TEACHER / STUDENT（VIP 等角色代码按需追加）。 */
    private static final java.util.Set<String> ALLOWED_RECEIVER_TYPES =
            java.util.Set.of("ALL", "PARENT", "TEACHER", "STUDENT");

    /** 归一化接收范围：大小写统一，非法值直接拒绝（INC-39）。 */
    private void normalizeReceiver(Notice notice) {
        String type = notice.getReceiverType();
        if (type == null || type.isBlank()) {
            return;
        }
        String upper = type.trim().toUpperCase(java.util.Locale.ROOT);
        if (!ALLOWED_RECEIVER_TYPES.contains(upper)) {
            throw new BusinessException(400, "公告接收范围不合法：" + type
                    + "（仅支持 ALL/PARENT/TEACHER/STUDENT）");
        }
        notice.setReceiverType(upper);
    }

    @Override
    public Page<Notice> page(int pageNum, int pageSize, String keyword, String sortField, String sortOrder) {
        LambdaQueryWrapper<Notice> wrapper = new LambdaQueryWrapper<>();
        QueryHelper.applyKeyword(wrapper, keyword, Notice::getTitle);
        QueryHelper.applySort(wrapper, sortField, sortOrder, NOTICE_SORT_MAP, () -> wrapper.orderByDesc(Notice::getId));
        return noticeMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
    }

    @Override
    public Page<Notice> pageForTeacher(Long userId, int pageNum, int pageSize) {
        LambdaQueryWrapper<Notice> wrapper = new LambdaQueryWrapper<Notice>()
                .in(Notice::getReceiverType, "ALL", "TEACHER")
                .and(w -> w.isNull(Notice::getReceiverId).or().eq(Notice::getReceiverId, userId))
                .and(w -> w.isNull(Notice::getPublishTime)
                        .or().le(Notice::getPublishTime, java.time.LocalDateTime.now()))
                .orderByDesc(Notice::getPublishTime)
                .orderByDesc(Notice::getId);
        return noticeMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
    }

    @Override
    public Notice getById(Long id) {
        return noticeMapper.selectById(id);
    }

    @Override
    public Notice create(Notice notice) {
        if (notice.getTitle() == null || notice.getTitle().isBlank()) {
            throw new BusinessException(400, "公告标题不能为空");
        }
        if (notice.getContent() == null || notice.getContent().isBlank()) {
            throw new BusinessException(400, "公告内容不能为空");
        }
        // INC-39/54 字段白名单：公告只允许写入业务字段。
        // 原实现直接 insert 前端实体，可以塞 id / create_time / is_deleted，
        // 例如传 isDeleted=1 就能让公告"创建即被删除"，或覆盖既有 id 造成主键冲突。
        notice.setId(null);
        notice.setCreateTime(null);
        notice.setUpdateTime(null);
        notice.setIsDeleted(null);
        normalizeReceiver(notice);
        if (notice.getReceiverType() == null || notice.getReceiverType().isBlank()) {
            notice.setReceiverType("ALL");
        }
        noticeMapper.insert(notice);
        // V53：回查 DB 后再投递。insert 时内存 updateTime 带纳秒，落库 DATETIME 截断到秒，
        // 若直接用内存时间生成去重键，20~60 秒后定时任务回扫读出的秒级时间会对不上而重复推送。
        Notice saved = noticeMapper.selectById(notice.getId());
        if (saved == null) {
            saved = notice;
        }

        // 操作日志
        try {
            operationLogService.log("公告管理", "发布公告（标题=" + saved.getTitle() + "）");
        } catch (Exception e) {
            log.warn("操作日志记录失败: {}", e.getMessage());
        }

        dispatchNotice(saved, false);
        return saved;
    }

    /**
     * INC-126：按接收范围把公告投递进通知中心（仅已发布/到点的公告才投递）。
     *
     * <p>去重键为 {@code NOTICE:{id}:{版本标识}:{userId}}，版本标识取公告更新时间——
     * 同一公告重复调用不再重复打扰，改正文后会作为新一条投递。</p>
     */
    private void dispatchNotice(Notice notice, boolean republish) {
        if (notificationService == null || userMapper == null || notice == null || notice.getId() == null) {
            return;
        }
        // 定时发布且未到点的公告不投递，到点前用户端公告列表同样不可见
        if (notice.getPublishTime() != null
                && notice.getPublishTime().isAfter(java.time.LocalDateTime.now())) {
            return;
        }
        // 同一版本（noticeId + updateTime）本进程已投递过：直接跳过，不再解析接收人、不再逐人查去重表
        String key = dispatchKey(notice);
        if (key != null && dispatchedInProcess.contains(key)) {
            return;
        }
        try {
            java.util.List<Long> targets = resolveReceivers(notice);
            if (targets.isEmpty()) {
                return;
            }
            java.time.LocalDateTime version = versionOf(notice.getUpdateTime() != null
                    ? notice.getUpdateTime() : java.time.LocalDateTime.now());
            String body = notice.getContent() == null ? "" : notice.getContent().trim();
            String content = republish ? "公告已更新：" + brief(body, 120) : brief(body, 300);
            String stamp = version.toString().replace(':', '-');
            for (Long userId : targets) {
                try {
                    // 每个接收人必须使用独立实体，避免第 1 人 insert 回填 id 后被后续接收人复用触发主键冲突
                    com.pzhu.eduadmin.modules.notification.entity.Notification notification =
                            new com.pzhu.eduadmin.modules.notification.entity.Notification();
                    notification.setType("NOTICE");
                    notification.setTitle("公告：" + notice.getTitle());
                    notification.setContent(content);
                    notification.setRelatedId(notice.getId());
                    notificationService.sendOnce(userId, notification,
                            "NOTICE:" + notice.getId() + ":" + stamp + ":" + userId);
                } catch (Exception e) {
                    log.warn("公告投递失败, noticeId={}, userId={}", notice.getId(), userId, e);
                }
            }
            log.info("公告已投递通知中心, noticeId={}, receiverType={}, count={}",
                    notice.getId(), notice.getReceiverType(), targets.size());
            // 投递完成记入进程内已投递集合（容量兜底，超限清空最多导致一次重扫，sendOnce 仍保幂等）
            if (key != null) {
                if (dispatchedInProcess.size() >= DISPATCHED_IN_PROCESS_MAX) {
                    dispatchedInProcess.clear();
                }
                dispatchedInProcess.add(key);
            }
        } catch (Exception e) {
            log.warn("公告投递整体失败（不影响公告本身保存）, noticeId={}", notice.getId(), e);
        }
    }

    private String brief(String text, int max) {
        return text.length() > max ? text.substring(0, max) + "…" : text;
    }

    /** INC-153：定时公告回扫窗口（天）。 */
    static final int SCHEDULED_LOOKBACK_DAYS = 7;

    /**
     * INC-153：定时发布公告到点后的投递兜底。
     *
     * <p>{@code create/update} 里的 {@link #dispatchNotice} 对「发布时间在未来」的公告直接 return，
     * 而全项目没有任何到点投递的入口（此前只有 7 个定时任务，均与公告无关）。
     * 于是设了定时公告的管理员看到的结果是：到点后公告列表里正常出现，
     * 但通知中心一条都没有、SSE 也不推——公告形同没发。</p>
     *
     * <p>这里每分钟回扫最近 {@value #SCHEDULED_LOOKBACK_DAYS} 天内已到点且发布过未来时间的公告，
     * 重复调用由 {@code sendOnce} 的去重键（含公告更新时间）天然幂等，
     * 因此不新增投递状态列、不改 DDL；公告正文被改过会作为新一条再投递一次，与 update 行为一致。</p>
     */
    @org.springframework.scheduling.annotation.Scheduled(fixedRate = 60000, initialDelay = 20000)
    public void dispatchDueScheduledNotices() {
        if (notificationService == null || userMapper == null) {
            return;
        }
        java.time.LocalDateTime now = java.time.LocalDateTime.now();
        try {
            java.util.List<Notice> due = noticeMapper.selectList(new LambdaQueryWrapper<Notice>()
                    .isNotNull(Notice::getPublishTime)
                    .le(Notice::getPublishTime, now)
                    .ge(Notice::getPublishTime, now.minusDays(SCHEDULED_LOOKBACK_DAYS))
                    .orderByAsc(Notice::getPublishTime)
                    .last("LIMIT 200"));
            if (due.isEmpty()) {
                return;
            }
            for (Notice notice : due) {
                dispatchNotice(notice, false);
            }
        } catch (Exception e) {
            log.warn("定时公告到点投递任务异常（不影响公告展示）", e);
        }
    }

    /** 解析接收人：显式 receiverId 只发该用户，否则按角色取启用账号。 */
    private java.util.List<Long> resolveReceivers(Notice notice) {
        if (notice.getReceiverId() != null) {
            return java.util.List.of(notice.getReceiverId());
        }
        String type = notice.getReceiverType() == null ? "ALL" : notice.getReceiverType();
        java.util.List<String> roles = switch (type) {
            case "TEACHER" -> java.util.List.of("TEACHER");
            case "PARENT" -> java.util.List.of("PARENT");
            case "STUDENT" -> java.util.List.of("STUDENT");
            // ALL：面向学员家庭与教师，不含后台角色（管理员本来就在公告列表页）
            default -> java.util.List.of("TEACHER", "PARENT", "STUDENT");
        };
        java.util.List<com.pzhu.eduadmin.modules.user.entity.User> users = userMapper.selectList(
                new LambdaQueryWrapper<com.pzhu.eduadmin.modules.user.entity.User>()
                        .eq(com.pzhu.eduadmin.modules.user.entity.User::getStatus, 1)
                        .in(com.pzhu.eduadmin.modules.user.entity.User::getRoleCode, roles)
                        .select(com.pzhu.eduadmin.modules.user.entity.User::getId)
                        .last("LIMIT " + NOTICE_DISPATCH_LIMIT));
        return users.stream()
                .map(com.pzhu.eduadmin.modules.user.entity.User::getId)
                .filter(java.util.Objects::nonNull)
                .distinct()
                .collect(java.util.stream.Collectors.toList());
    }

    @Override
    public Notice update(Notice notice) {
        Notice existing = noticeMapper.selectById(notice.getId());
        if (existing == null) {
            throw new BusinessException(404, "公告不存在");
        }
        // INC-39：更新只允许改标题/内容/接收范围/类型/发布时间（含撤回定时发布）。
        // 原实现 updateById 全字段覆盖，客户端可以把 create_time 改成任意值，或用 is_deleted 软删公告。
        Notice patch = new Notice();
        patch.setId(existing.getId());
        patch.setTitle(notice.getTitle());
        patch.setContent(notice.getContent());
        patch.setReceiverType(notice.getReceiverType());
        patch.setReceiverId(notice.getReceiverId());
        patch.setNoticeType(notice.getNoticeType());
        patch.setPublishTime(notice.getPublishTime());
        normalizeReceiver(patch);
        if (patch.getTitle() != null && patch.getTitle().isBlank()) {
            throw new BusinessException(400, "公告标题不能为空");
        }
        if (patch.getContent() != null && patch.getContent().isBlank()) {
            throw new BusinessException(400, "公告内容不能为空");
        }
        noticeMapper.updateById(patch);

        // 操作日志
        try {
            operationLogService.log("公告管理", "更新公告（标题=" + notice.getTitle() + "）");
        } catch (Exception e) {
            log.warn("操作日志记录失败: {}", e.getMessage());
        }

        Notice saved = noticeMapper.selectById(notice.getId());
        saved = saved == null ? existing : saved;
        // INC-126：更新后按最新范围与正文重新投递（去重键含更新时间，正文没改不会重复打扰）
        dispatchNotice(saved, true);
        return saved;
    }

    @Override
    public boolean delete(Long id) {
        Notice notice = noticeMapper.selectById(id);
        boolean deleted = noticeMapper.deleteById(id) > 0;
        if (deleted) {
            try {
                operationLogService.log("公告管理", "删除公告（标题=" + (notice != null ? notice.getTitle() : "id=" + id) + "）");
            } catch (Exception e) {
                log.warn("操作日志记录失败: {}", e.getMessage());
            }
        }
        return deleted;
    }
}
