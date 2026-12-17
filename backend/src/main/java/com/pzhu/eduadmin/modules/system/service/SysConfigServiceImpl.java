package com.pzhu.eduadmin.modules.system.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.modules.statistics.service.OperationLogService;
import com.pzhu.eduadmin.modules.system.entity.SysConfig;
import com.pzhu.eduadmin.modules.system.mapper.SysConfigMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 系统业务参数服务（V27）：启动后懒加载，全部读取走内存缓存，更新时精确刷新单个 key。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SysConfigServiceImpl implements SysConfigService {

    private final SysConfigMapper sysConfigMapper;
    private final OperationLogService operationLogService;

    /**
     * INC-120：缓存带 TTL 重载。
     *
     * <p>原先 {@code loaded} 一旦置真就永久为真，只有重启或有人点开「系统参数」页触发
     * {@link #listAll()} 才会刷新。于是 DBA 直改库、或另一个实例改了参数以后，
     * 本进程的 {@code getInt/getString/getBoolean} 仍读旧值——页面显示的是数据库新值、
     * 业务判断用的却是内存旧值，两边对不上，表现为「改了阈值不生效」这类难以定位的问题。</p>
     *
     * <p>取 60 秒：既让改参数在一分钟内自然生效，又不至于每次业务调用都打一次库
     * （参数读取分布在点名、提醒、风险评分等高频路径上）。</p>
     */
    private static final long CACHE_TTL_MILLIS = 60_000L;

    private volatile long loadedAt = 0L;

    /**
     * INC-159：缓存改为「不可变快照 + 整体换引用」。
     *
     * <p>原先是一个共享的 {@code ConcurrentHashMap}，{@code ensureLoaded()} 在
     * {@code synchronized(this)} 里做「读库 → cache.clear() → 逐条 put」，而
     * {@code updateValue()} 与 {@code listAll()} 根本不受同一把锁保护，直接读写这张表。
     * 两种交错都会出错：</p>
     * <ol>
     *   <li><b>空窗</b>：{@code clear()} 之后到 put 完成之前，并发请求读到的是缺 key 的缓存，
     *       于是 {@code getInt/getBoolean} 全部回落到代码默认值——参数页明明配了 30 天，
     *       这一瞬间业务却按默认 7 天跑；</li>
     *   <li><b>旧值覆盖新值</b>：重载线程先 {@code selectList} 拿到旧快照，随后管理员改了参数并
     *       {@code cache.put} 新值，重载线程再 clear+put 把旧快照盖回去，
     *       新值最长要等一个 TTL 才重新可见（且期间页面显示与生效值不一致）。</li>
     * </ol>
     *
     * <p>现在所有写路径都在 {@link #reloadLock} 内「构造新 Map → 一次性替换引用」，
     * 读路径把 volatile 引用取到局部变量再查，既没有空窗也不会被半更新的缓存打断。</p>
     */
    private final Object reloadLock = new Object();
    private volatile Map<String, String> cache = Map.of();
    private volatile boolean loaded = false;

    @Override
    public List<SysConfig> listAll() {
        // 读库与替换缓存放在同一把锁内：否则 selectList 读到的旧快照可能在
        // updateValue 写入新值之后才替换 cache，把刚改的新值覆盖回旧值（INC-159 残留窗口）
        synchronized (reloadLock) {
            List<SysConfig> list = sysConfigMapper.selectList(new LambdaQueryWrapper<SysConfig>()
                    .orderByAsc(SysConfig::getGroupCode).orderByAsc(SysConfig::getConfigKey));
            replaceCacheLocked(list);
            // INC-120：listAll 是强制刷新入口（参数页保存后也会回读），刷新时间戳避免紧接着又重载一次
            loadedAt = System.currentTimeMillis();
            return list;
        }
    }

    @Override
    public int getInt(String key, int defaultValue) {
        String value = getValue(key);
        if (value == null) return defaultValue;
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }

    @Override
    public long getLong(String key, long defaultValue) {
        String value = getValue(key);
        if (value == null) return defaultValue;
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }

    @Override
    public BigDecimal getDecimal(String key, BigDecimal defaultValue) {
        String value = getValue(key);
        if (value == null) return defaultValue;
        try {
            return new BigDecimal(value.trim());
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }

    @Override
    public String getString(String key, String defaultValue) {
        String value = getValue(key);
        return value == null || value.isBlank() ? defaultValue : value.trim();
    }

    @Override
    public boolean getBoolean(String key, boolean defaultValue) {
        String value = getValue(key);
        if (value == null) return defaultValue;
        String v = value.trim().toLowerCase();
        if ("true".equals(v) || "1".equals(v) || "yes".equals(v)) return true;
        if ("false".equals(v) || "0".equals(v) || "no".equals(v)) return false;
        return defaultValue;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public SysConfig updateValue(String key, String value, Long operatorId) {
        if (key == null || key.isBlank()) {
            throw new BusinessException(400, "参数键不能为空");
        }
        if (value == null || value.isBlank()) {
            throw new BusinessException(400, "参数值不能为空");
        }
        SysConfig existing = sysConfigMapper.selectById(key);
        if (existing == null) {
            throw new BusinessException(404, "参数不存在");
        }
        if (existing.getEditable() == null || existing.getEditable() != 1) {
            throw new BusinessException(400, "该参数不可在线编辑");
        }
        validateByType(existing.getConfigKey(), existing.getValueType(), value);

        existing.setConfigValue(value.trim());
        existing.setOperatorId(operatorId);
        existing.setUpdateTime(LocalDateTime.now());
        // INC-159：updateById 也必须进锁——若在锁外改库，并发的 reload 线程可能先读库（旧值）
        // 再在这里拿到锁，把这个刚写的新值用旧快照盖回去。改库 + 换缓存引用作为同一临界区。
        synchronized (reloadLock) {
            // 先确保缓存已加载，避免冷启动时直接基于空缓存拷贝导致其他参数丢失
            ensureLoaded();
            sysConfigMapper.updateById(existing);
            Map<String, String> next = new java.util.HashMap<>(cache);
            next.put(key, value.trim());
            cache = java.util.Collections.unmodifiableMap(next);
            loaded = true;
            // INC-120：本实例改的值立刻可见，刷新时间戳；其它实例最迟一个 TTL 后自动跟上
            loadedAt = System.currentTimeMillis();
        }

        try {
            operationLogService.logAs(operatorId, null, "系统参数",
                    "更新参数（key=" + key + "，value=" + value.trim() + "）", "SYS_CONFIG", null);
        } catch (Exception e) {
            log.warn("系统参数更新审计失败: {}", e.getMessage());
        }
        return existing;
    }

    private String getValue(String key) {
        ensureLoaded();
        // INC-159：先把 volatile 引用取到局部变量，读的是完整快照，不会撞上「正在重建」的中间态
        Map<String, String> snapshot = cache;
        return key != null ? snapshot.get(key) : null;
    }

    /** 用一批数据库记录整体替换缓存快照（调用方必须持有 {@link #reloadLock}）。 */
    private void replaceCacheLocked(List<SysConfig> list) {
        Map<String, String> next = new java.util.HashMap<>();
        for (SysConfig config : list) {
            if (config.getConfigKey() != null && config.getConfigValue() != null) {
                next.put(config.getConfigKey(), config.getConfigValue());
            }
        }
        cache = java.util.Collections.unmodifiableMap(next);
        loaded = true;
    }

    private void ensureLoaded() {
        // INC-120：超时视为过期，重新查库（double-check 避免并发下同 TTL 内重复打库）
        if (loaded && System.currentTimeMillis() - loadedAt < CACHE_TTL_MILLIS) {
            return;
        }
        synchronized (reloadLock) {
            if (loaded && System.currentTimeMillis() - loadedAt < CACHE_TTL_MILLIS) {
                return;
            }
            try {
                List<SysConfig> list = sysConfigMapper.selectList(new LambdaQueryWrapper<>());
                // INC-159：读库 → 建新 Map → 一次性换引用，全程不出现「缓存被清空」的窗口
                replaceCacheLocked(list);
                loadedAt = System.currentTimeMillis();
            } catch (Exception e) {
                log.warn("系统参数加载失败，本次使用默认值: {}", e.getMessage());
                // 加载失败不要紧接着每个请求都重试打库：把过期时间前移，等下一个 TTL 周期再试
                loadedAt = System.currentTimeMillis();
            }
        }
    }

    private void validateByType(String configKey, String valueType, String value) {
        String v = value.trim();
        switch (valueType == null ? "" : valueType) {
            case "INT" -> {
                int parsed;
                try {
                    parsed = Integer.parseInt(v);
                } catch (NumberFormatException e) {
                    throw new BusinessException(400, "参数值必须为整数");
                }
                // 明确允许 0 的业务参数：0 表示当天失效/不补录，支持在线配置为 0
                boolean allowZero = "enrollment.pending_expire_days".equals(configKey)
                        || "exam.result_backfill_days".equals(configKey);
                if (allowZero ? parsed < 0 : parsed <= 0) {
                    throw new BusinessException(400, allowZero ? "参数值不能为负数" : "参数值必须为正数");
                }
            }
            case "DECIMAL" -> {
                BigDecimal parsed;
                try {
                    parsed = new BigDecimal(v);
                } catch (NumberFormatException e) {
                    throw new BusinessException(400, "参数值必须为数字");
                }
                if (parsed.compareTo(BigDecimal.ZERO) <= 0) {
                    throw new BusinessException(400, "参数值必须为正数");
                }
            }
            case "BOOLEAN" -> {
                String lower = v.toLowerCase();
                if (!"true".equals(lower) && !"false".equals(lower)
                        && !"1".equals(lower) && !"0".equals(lower)) {
                    throw new BusinessException(400, "参数值必须为布尔值");
                }
            }
            case "STRING" -> {
                if (v.isEmpty()) throw new BusinessException(400, "参数值不能为空");
            }
            default -> throw new BusinessException(400, "不支持的参数类型");
        }
    }
}
