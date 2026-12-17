package com.pzhu.eduadmin.modules.notification.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.pzhu.eduadmin.modules.notification.entity.Notification;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;

public interface NotificationService {

    /** 客户端订阅 SSE 长连接 */
    SseEmitter subscribe(Long userId);

    /** 主动断开指定用户的全部 SSE 连接（登出/改密/禁用/改角色后调用） */
    void disconnect(Long userId);

    /** 异步发送通知（持久化 + 推送） */
    void send(Long userId, Notification notification);

    /** 原子发送一次，用于定时提醒去重 */
    boolean sendOnce(Long userId, Notification notification, String dedupeKey);

    /** 批量发送 */
    void sendToUsers(List<Long> userIds, Notification notification);

    /** 分页查询 */
    Page<Notification> listByUser(Long userId, int pageNum, int pageSize);

    /** 未读数 */
    long countUnread(Long userId);

    /** 标记已读（只能标记自己的） */
    void markRead(Long id, Long userId);

    /** 将当前用户全部未读通知置为已读，返回更新条数 */
    int markAllRead(Long userId);

    /** 周期性 SSE 心跳：向在线连接发送注释事件，防止反代层静默断连 */
    void sendHeartbeat();
}
