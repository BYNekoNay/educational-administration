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
 * 导出直链下载一次性票据。
 *
 * <p>与 {@link StreamTicketService} 同一模式（60 秒、取出即删），但绑定端点：
 * 票据签发时锁定目标导出 URI，消费时校验 URI 一致——票据不可跨端点挪用，
 * 拿 A 端点票据请求 B 端点会被拒。同时记录签发时的 User.version，
 * 消费时回库校验，登出/改密/禁用后票据立即失效（封住 60 秒导出窗口）。</p>
 *
 * <p>背景：前端导出原本走 fetch+blob，本机浏览器对 Office 文件的下载安全扫描
 * 会让下载停在 .crdownload；改直链（&lt;a href&gt;）后浏览器走原生下载通道，
 * 但 &lt;a&gt; 无法带 Authorization 头，因此先用 Bearer 鉴权换一次性票据。</p>
 */
@Service
public class DownloadTicketService {

    private static final long TTL_MILLIS = 60_000L;

    private record Entry(Long userId, String endpoint, Integer tokenVersion, long expireAt) {}

    private final Map<String, Entry> tickets = new ConcurrentHashMap<>();

    /** 可选依赖：纯单测未注入时退化为仅校验 TTL / 端点。 */
    @Autowired(required = false)
    private UserMapper userMapper;

    /** 签发绑定端点的一次性票据（生产环境会记录当前 User.version）。 */
    public String issue(Long userId, String endpoint) {
        cleanup();
        Integer tokenVersion = null;
        if (userMapper != null && userId != null) {
            User user = userMapper.selectOne(new LambdaQueryWrapper<User>()
                    .select(User::getId, User::getVersion)
                    .eq(User::getId, userId));
            tokenVersion = user != null && user.getVersion() != null ? user.getVersion() : 0;
        }
        String ticket = UUID.randomUUID().toString().replace("-", "");
        tickets.put(ticket, new Entry(userId, endpoint, tokenVersion, System.currentTimeMillis() + TTL_MILLIS));
        return ticket;
    }

    /**
     * 消费票据：取出即删；不存在 / 过期 / 端点不匹配 / 用户会话已吊销返回 null。
     *
     * @param ticket   签发时返回的票据
     * @param endpoint 请求目标 URI（须与签发时一致）
     */
    public Long consume(String ticket, String endpoint) {
        if (ticket == null || ticket.isBlank() || endpoint == null) {
            return null;
        }
        Entry entry = tickets.remove(ticket);
        if (entry == null || entry.expireAt() < System.currentTimeMillis()
                || !entry.endpoint().equals(endpoint)) {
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

    private void cleanup() {
        long now = System.currentTimeMillis();
        tickets.entrySet().removeIf(e -> e.getValue().expireAt() < now);
    }
}