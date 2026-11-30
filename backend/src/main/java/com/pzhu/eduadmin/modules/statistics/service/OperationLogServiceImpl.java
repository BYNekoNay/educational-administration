package com.pzhu.eduadmin.modules.statistics.service;

import com.pzhu.eduadmin.common.IpUtil;
import com.pzhu.eduadmin.modules.statistics.entity.OperationLog;
import com.pzhu.eduadmin.modules.statistics.mapper.OperationLogMapper;
import com.pzhu.eduadmin.security.CurrentUserHolder;
import com.pzhu.eduadmin.security.LoginUser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class OperationLogServiceImpl implements OperationLogService {

    private final OperationLogMapper operationLogMapper;

    @Override
    public void log(String module, String operation) {
        log(module, operation, null, null);
    }

    @Override
    public void log(String module, String operation, String targetType, Long targetId) {
        LoginUser operator = CurrentUserHolder.get();
        Long operatorId = operator != null ? operator.getUserId() : 0L;
        String operatorName = operator != null ? operator.getUsername() : null;
        write(operatorId, operatorName, module, operation, targetType, targetId);
    }

    @Override
    public void logAs(Long operatorId, String operatorName, String module, String operation,
                      String targetType, Long targetId) {
        write(operatorId, operatorName, module, operation, targetType, targetId);
    }

    private void write(Long operatorId, String operatorName, String module, String operation,
                       String targetType, Long targetId) {
        try {
            OperationLog record = new OperationLog();
            record.setOperatorId(operatorId != null ? operatorId : 0L);
            record.setOperatorName(truncate(operatorName, 64));
            record.setModule(module);
            record.setOperation(operation);
            record.setTargetType(truncate(targetType, 30));
            record.setTargetId(targetId);
            record.setHitCount(1);
            record.setIp(IpUtil.getCurrentIp());
            operationLogMapper.insert(record);
        } catch (Exception e) {
            log.warn("操作日志写入失败: module={}, operation={}", module, operation, e);
        }
    }

    private String truncate(String value, int max) {
        if (value == null) return null;
        return value.length() <= max ? value : value.substring(0, max);
    }
}
