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

        // 操作日志
        try {
            operationLogService.log("公告管理", "发布公告（标题=" + notice.getTitle() + "）");
        } catch (Exception e) {
            log.warn("操作日志记录失败: {}", e.getMessage());
        }

        return notice;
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

        return noticeMapper.selectById(notice.getId());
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
