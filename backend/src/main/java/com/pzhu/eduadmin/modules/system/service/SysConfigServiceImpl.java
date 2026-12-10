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

    private final Map<String, String> cache = new ConcurrentHashMap<>();
    private volatile boolean loaded = false;

    @Override
    public List<SysConfig> listAll() {
        List<SysConfig> list = sysConfigMapper.selectList(new LambdaQueryWrapper<SysConfig>()
                .orderByAsc(SysConfig::getGroupCode).orderByAsc(SysConfig::getConfigKey));
        cache.clear();
        for (SysConfig config : list) {
            if (config.getConfigKey() != null && config.getConfigValue() != null) {
                cache.put(config.getConfigKey(), config.getConfigValue());
            }
        }
        loaded = true;
        return list;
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
        validateByType(existing.getValueType(), value);

        existing.setConfigValue(value.trim());
        existing.setOperatorId(operatorId);
        existing.setUpdateTime(LocalDateTime.now());
        sysConfigMapper.updateById(existing);
        cache.put(key, value.trim());
        loaded = true;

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
        return key != null ? cache.get(key) : null;
    }

    private void ensureLoaded() {
        if (loaded) return;
        synchronized (this) {
            if (loaded) return;
            try {
                List<SysConfig> list = sysConfigMapper.selectList(new LambdaQueryWrapper<>());
                cache.clear();
                for (SysConfig config : list) {
                    if (config.getConfigKey() != null && config.getConfigValue() != null) {
                        cache.put(config.getConfigKey(), config.getConfigValue());
                    }
                }
                loaded = true;
            } catch (Exception e) {
                log.warn("系统参数加载失败，本次使用默认值: {}", e.getMessage());
            }
        }
    }

    private void validateByType(String valueType, String value) {
        String v = value.trim();
        switch (valueType == null ? "" : valueType) {
            case "INT" -> {
                int parsed;
                try {
                    parsed = Integer.parseInt(v);
                } catch (NumberFormatException e) {
                    throw new BusinessException(400, "参数值必须为整数");
                }
                if (parsed <= 0) throw new BusinessException(400, "参数值必须为正数");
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
