package com.pzhu.eduadmin.modules.notification.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.pzhu.eduadmin.modules.notification.channel.NotificationChannelDispatcher;
import com.pzhu.eduadmin.modules.notification.channel.OutboundEnvelope;
import com.pzhu.eduadmin.modules.notification.entity.Notification;
import com.pzhu.eduadmin.modules.notification.mapper.NotificationMapper;
import com.pzhu.eduadmin.modules.system.service.SysConfigService;
import com.pzhu.eduadmin.modules.user.entity.User;
import com.pzhu.eduadmin.modules.user.mapper.UserMapper;
import com.pzhu.eduadmin.observability.BusinessMetrics;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationServiceImpl implements NotificationService {

    private final NotificationMapper notificationMapper;
    private final BusinessMetrics businessMetrics;
    private final NotificationChannelDispatcher channelDispatcher;

    /**
     * INC-97：连接池由 {@code Map<Long, SseEmitter>} 改为每用户一组连接。
     *
     * <p>原实现同一个 userId 只保留一个 emitter，且新连接 {@code put} 时会 complete 掉旧连接——
     * 同一账号在管理端 + 家长端 H5 两个浏览器（或手机/PC 同时在线）登录时，后连的把先连的踢下线，
     * 表现为「一边在线另一边收不到实时通知」，且被踢的一端并不会自动重连（SSE 已 complete）。</p>
     *
     * <p>现按用户维护最多 {@link #MAX_EMITTERS_PER_USER} 个连接，超出时淘汰最早的一个，
     * 既支持多端并存，又避免长时间挂着的僵尸连接把内存吃满。</p>
     */
    private final Map<Long, java.util.Deque<SseEmitter>> emitters = new ConcurrentHashMap<>();

    /** 单用户允许的并发 SSE 连接数上限（多端并存 + 冗余标签页）。 */
    private static final int MAX_EMITTERS_PER_USER = 3;

    /** 外发通道配置与接收人手机号回填（可选依赖，便于单测）。 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private SysConfigService sysConfigService;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private UserMapper userMapper;

    /** 心跳周期配置项（毫秒），默认 25s；低于 60s 的 nginx read 超时即可被刷新 */
    public static final String HEARTBEAT_MS_PROPERTY = "${app.notification.sse.heartbeat-ms:25000}";

    @Override
    public SseEmitter subscribe(Long userId) {
        SseEmitter emitter = new SseEmitter(30 * 60 * 1000L); // 30分钟超时
        // 订阅与断线清理都通过 ConcurrentHashMap.compute 原子执行同一 key，避免 removeEmitter 恰好移除空队列时丢连接
        emitters.compute(userId, (k, existing) -> {
            java.util.Deque<SseEmitter> group = existing != null
                    ? existing : new java.util.concurrent.ConcurrentLinkedDeque<>();
            group.addLast(emitter);
            return group;
        });
        // 淘汰最早连接放在 compute 之外执行：complete() 可能同步触发 onCompletion 回调再次操作 emitters，
        // 若在 compute 函数内递归更新同一个 key 会抛 IllegalStateException
        java.util.Deque<SseEmitter> group = emitters.get(userId);
        java.util.List<SseEmitter> evicted = new java.util.ArrayList<>();
        if (group != null) {
            while (group.size() > MAX_EMITTERS_PER_USER) {
                SseEmitter oldest = group.pollFirst();
                if (oldest == null) {
                    break;
                }
                evicted.add(oldest);
            }
        }
        for (SseEmitter oldest : evicted) {
            try {
                oldest.complete();
            } catch (Exception ignored) {
                // 旧连接可能已断开
            }
        }

        // 回调只摘掉自己这一个连接，不影响同一用户的其它端
        emitter.onCompletion(() -> removeEmitter(userId, emitter));
        emitter.onTimeout(() -> {
            businessMetrics.recordNotificationConnectionFailure("timeout");
            removeEmitter(userId, emitter);
        });
        emitter.onError(e -> {
            businessMetrics.recordNotificationConnectionFailure("connection_error");
            removeEmitter(userId, emitter);
        });

        // 发送一条连接成功事件（可选）
        try {
            emitter.send(SseEmitter.event().name("connected").data("ok"));
        } catch (IOException | IllegalStateException e) {
            businessMetrics.recordNotificationConnectionFailure("connect");
            removeEmitter(userId, emitter);
        }
        return emitter;
    }

    @Override
    public void disconnect(Long userId) {
        if (userId == null) {
            return;
        }
        java.util.Deque<SseEmitter> group = emitters.remove(userId);
        if (group == null || group.isEmpty()) {
            return;
        }
        for (SseEmitter emitter : new ArrayList<>(group)) {
            try {
                emitter.complete();
            } catch (Exception ignored) {
                // 已断开的连接忽略
            }
        }
    }

    /** 从用户的连接组里摘掉指定连接，组空则整体移除，避免 Map 无界增长。 */
    private void removeEmitter(Long userId, SseEmitter emitter) {
        emitters.computeIfPresent(userId, (k, group) -> {
            group.remove(emitter);
            return group.isEmpty() ? null : group;
        });
    }

    @Override
    @Async("sseExecutor")
    public void send(Long userId, Notification notification) {
        notification.setUserId(userId);
        notification.setIsRead(0);
        notificationMapper.insert(notification);

        emit(userId, notification);
        dispatchAfterPersist(userId, notification);
    }

    @Override
    public boolean sendOnce(Long userId, Notification notification, String dedupeKey) {
        notification.setId(null);
        notification.setUserId(userId);
        notification.setIsRead(0);
        notification.setDedupeKey(dedupeKey);
        try {
            notificationMapper.insert(notification);
        } catch (DuplicateKeyException ignored) {
            return false;
        }
        emit(userId, notification);
        dispatchAfterPersist(userId, notification);
        return true;
    }

    /**
     * 站内通知入库成功后，将信封交给外发通道派发器（模拟短信等）。
     * 派发失败不影响主流程。
     */
    private void dispatchAfterPersist(Long userId, Notification notification) {
        try {
            if (channelDispatcher == null) {
                return;
            }
            String channelType = resolveOutboundChannel();
            if (channelType == null || "NONE".equalsIgnoreCase(channelType)) {
                return;
            }
            // 回填接收人手机号（家长/教师），外发通道据此触达；未维护手机号时仍保留站内通知
            String phone = null;
            if (userMapper != null) {
                User user = userMapper.selectById(userId);
                phone = user != null ? user.getPhone() : null;
            }
            channelDispatcher.dispatch(OutboundEnvelope.builder()
                    .userId(userId)
                    .phone(phone)
                    .title(notification.getTitle())
                    .content(notification.getContent())
                    .type(notification.getType())
                    .relatedId(notification.getRelatedId())
                    .dedupeKey(notification.getDedupeKey())
                    // 通道类型来自系统参数：NONE/SMS/WECHAT；无真实凭据时由模拟通道明确标注 [模拟]
                    .channelType(channelType)
                    .build());
        } catch (Exception e) {
            log.warn("通知外发派发失败，已忽略: userId={}", userId, e);
        }
    }

    /** 外发通道配置：默认 SMS；未配置/异常时退回 SMS（模拟通道会标注 [模拟]）。 */
    private String resolveOutboundChannel() {
        if (sysConfigService == null) {
            return "SMS";
        }
        return sysConfigService.getString("notification.outbound_channel", "SMS");
    }

    // ==================== SSE 心跳 ====================

    /**
     * 周期心跳入口。周期性向所有在线连接发送注释行（对浏览器 EventSource 透明），
     * 防止 nginx 反向代理因长连静默超时而断开 SSE。
     */
    @Scheduled(fixedRateString = HEARTBEAT_MS_PROPERTY)
    public void sendHeartbeat() {
        heartbeatAll();
    }

    /**
     * 心跳执行体：遍历连接池逐个发送注释事件；失败连接移除并记指标。
     * 抽出为 public 方法以便纯 Mockito 单测（测试与实现不在同一包）。
     */
    public void heartbeatAll() {
        if (emitters.isEmpty()) {
            return;
        }
        for (Map.Entry<Long, java.util.Deque<SseEmitter>> entry : emitters.entrySet()) {
            for (SseEmitter emitter : new ArrayList<>(entry.getValue())) {
                heartbeatEmitter(entry.getKey(), emitter);
            }
        }
    }

    /**
     * 向单个连接发送心跳注释事件。
     *
     * @param userId  用户 ID
     * @param emitter 目标 SSE 连接
     */
    public void heartbeatEmitter(Long userId, SseEmitter emitter) {
        try {
            emitter.send(SseEmitter.event().comment("hb"));
        } catch (Exception e) {
            businessMetrics.recordNotificationConnectionFailure("heartbeat");
            removeEmitter(userId, emitter);
            try {
                emitter.complete();
            } catch (Exception ignored) {
                // 已完成/断开的连接无需重复 complete
            }
        }
    }

    private void emit(Long userId, Notification notification) {
        java.util.Deque<SseEmitter> group = emitters.get(userId);
        if (group == null || group.isEmpty()) {
            return;
        }
        // 快照遍历：发送失败会在回调里摘除连接，直接遍历原 Deque 可能并发修改
        for (SseEmitter emitter : new ArrayList<>(group)) {
            try {
                emitter.send(SseEmitter.event().name("notification").data(notification));
            } catch (IOException | IllegalStateException e) {
                businessMetrics.recordNotificationConnectionFailure("emit");
                removeEmitter(userId, emitter);
                log.debug("SSE send failed for user {}, removed emitter", userId);
            }
        }
    }

    @Override
    @Async("sseExecutor")
    public void sendToUsers(List<Long> userIds, Notification notification) {
        for (Long userId : userIds) {
            try {
                // 为每个用户创建独立的通知记录
                Notification copy = new Notification();
                copy.setUserId(userId);
                copy.setType(notification.getType());
                copy.setTitle(notification.getTitle());
                copy.setContent(notification.getContent());
                copy.setRelatedId(notification.getRelatedId());
                // 为每个用户追加 userId，防止共享 dedupeKey 导致后续用户通知丢失
                String baseKey = notification.getDedupeKey();
                copy.setDedupeKey(baseKey != null ? baseKey + ":" + userId : null);
                send(userId, copy);
            } catch (Exception e) {
                businessMetrics.recordNotificationConnectionFailure("dispatch");
                log.error("通知发送失败, userId={}", userId, e);
            }
        }
    }

    @Override
    public Page<Notification> listByUser(Long userId, int pageNum, int pageSize) {
        return notificationMapper.selectPage(new Page<>(pageNum, pageSize),
                new LambdaQueryWrapper<Notification>()
                        .eq(Notification::getUserId, userId)
                        .orderByDesc(Notification::getCreateTime));
    }

    @Override
    public long countUnread(Long userId) {
        return notificationMapper.selectCount(
                new LambdaQueryWrapper<Notification>()
                        .eq(Notification::getUserId, userId)
                        .eq(Notification::getIsRead, 0));
    }

    @Override
    public void markRead(Long id, Long userId) {
        Notification n = notificationMapper.selectById(id);
        // userId 来自当前登录用户必非空，反向调用 equals 避免 n.getUserId() 为 null 时 NPE
        if (n != null && userId.equals(n.getUserId())) {
            n.setIsRead(1);
            notificationMapper.updateById(n);
        }
    }

    @Override
    public int markAllRead(Long userId) {
        return notificationMapper.update(null,
                new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<Notification>()
                        .eq(Notification::getUserId, userId)
                        .eq(Notification::getIsRead, 0)
                        .set(Notification::getIsRead, 1));
    }
}
