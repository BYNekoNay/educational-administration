package com.pzhu.eduadmin.security;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.pzhu.eduadmin.modules.user.entity.User;
import com.pzhu.eduadmin.modules.user.mapper.UserMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * SSE 一次性票据。
 *
 * <p>EventSource 不支持自定义 Header，凭证只能放进 URL。原先直接把 JWT 拼到查询串，
 * 会落进 nginx 日志、浏览器历史、Referer，且长有效期 JWT 一旦泄露即长期有效。
 *
 * <p>改为：先用正常 Bearer 鉴权调用 {@code POST /api/auth/stream-ticket} 换一个
 * 60 秒、单次使用的 ticket，再用它建立 SSE 连接。ticket 取出即删，重放无效。
 * 票据同时绑定签发时的 User.version，消费时回库比对：登出、改密、禁用或改角色后
 * 尚未使用的票据立即失效，不再存在 60 秒吊销窗口。
 */
@Service
public class StreamTicketService {

    private static final long TTL_MILLIS = 60_000L;

    private record Entry(Long userId, Integer tokenVersion, long expireAt) {}

    private final Map<String, Entry> tickets = new ConcurrentHashMap<>();

    /** 可选依赖：纯单测未注入时退化为仅校验票据 TTL。 */
    @Autowired(required = false)
    private UserMapper userMapper;

    /** 签发一次性票据（生产环境会记录当前 User.version）。 */
    public String issue(Long userId) {
        cleanup();
        Integer tokenVersion = null;
        if (userMapper != null && userId != null) {
            User user = userMapper.selectOne(new LambdaQueryWrapper<User>()
                    .select(User::getId, User::getVersion)
                    .eq(User::getId, userId));
            tokenVersion = user != null && user.getVersion() != null ? user.getVersion() : 0;
        }
        String ticket = UUID.randomUUID().toString().replace("-", "");
        tickets.put(ticket, new Entry(userId, tokenVersion, System.currentTimeMillis() + TTL_MILLIS));
        return ticket;
    }

    /** 消费票据：取出即删；不存在、已过期或用户会话已吊销返回 null */
    public Long consume(String ticket) {
        if (ticket == null || ticket.isBlank()) {
            return null;
        }
        Entry entry = tickets.remove(ticket);
        if (entry == null || entry.expireAt() < System.currentTimeMillis()) {
            return null;
        }
        if (userMapper != null) {
            User current = userMapper.selectOne(new LambdaQueryWrapper<User>()
                    .select(User::getId, User::getVersion, User::getStatus)
                    .eq(User::getId, entry.userId()));
            if (current == null || !Integer.valueOf(1).equals(current.getStatus())) {
                return null;
            }
            int dbVersion = current.getVersion() != null ? current.getVersion() : 0;
            int ticketVersion = entry.tokenVersion() != null ? entry.tokenVersion() : 0;
            if (dbVersion != ticketVersion) {
                return null;
            }
        }
        return entry.userId();
    }

    /** 顺带清理过期票据，避免长期运行后 Map 膨胀 */
    private void cleanup() {
        long now = System.currentTimeMillis();
        tickets.entrySet().removeIf(e -> e.getValue().expireAt() < now);
    }
}