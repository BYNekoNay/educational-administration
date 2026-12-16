package com.pzhu.eduadmin.modules.statistics.service;

import com.pzhu.eduadmin.common.IpUtil;
import com.pzhu.eduadmin.modules.statistics.entity.OperationLog;
import com.pzhu.eduadmin.modules.statistics.mapper.OperationLogMapper;
import com.pzhu.eduadmin.modules.user.entity.User;
import com.pzhu.eduadmin.modules.user.mapper.UserMapper;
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
    private final UserMapper userMapper;

    @Override
    public void log(String module, String operation) {
        log(module, operation, null, null);
    }

    @Override
    public void log(String module, String operation, String targetType, Long targetId) {
        LoginUser operator = CurrentUserHolder.get();
        Long operatorId = operator != null ? operator.getUserId() : 0L;
        String operatorName = operator != null ? operator.getUsername() : null;
        write(operatorId, resolveOperatorName(operatorId, operatorName), module, operation, targetType, targetId);
    }

    @Override
    public void logAs(Long operatorId, String operatorName, String module, String operation,
                      String targetType, Long targetId) {
        write(operatorId, resolveOperatorName(operatorId, operatorName), module, operation, targetType, targetId);
    }

    @Override
    public void logStrict(String module, String operation, String targetType, Long targetId) {
        LoginUser operator = CurrentUserHolder.get();
        Long operatorId = operator != null ? operator.getUserId() : 0L;
        String operatorName = operator != null ? operator.getUsername() : null;
        OperationLog record = new OperationLog();
        record.setOperatorId(operatorId != null ? operatorId : 0L);
        record.setOperatorName(truncate(resolveOperatorName(operatorId, operatorName), 64));
        record.setModule(module);
        record.setOperation(fitOperation(operation));
        record.setTargetType(truncate(targetType, 30));
        record.setTargetId(targetId);
        record.setHitCount(1);
        record.setIp(IpUtil.getCurrentIp());
        operationLogMapper.insert(record);
    }

    /** operation_log.operation 为 VARCHAR(100)；超长会在 MySQL 严格模式抛 Data too long， */
    private static final int OPERATION_MAX_LEN = 100;

    /**
     * 线上验证（V41）发现：多个 logStrict 调用点把用户输入的 reason（最长 200 字）
     * 或文件地址拼进 operation，超过 100 字符即抛 Data too long → 被全局异常处理器
     * 转成 400，且 logStrict 所在业务事务整体回滚（撤销/作废根本落不了库）。
     * 审计事件本身比尾部细节更重要，统一截断保留前半段（module/动作/对象 id 都在前面）。
     */
    private String fitOperation(String operation) {
        if (operation == null) return null;
        if (operation.length() <= OPERATION_MAX_LEN) return operation;
        int[] cp = operation.codePoints().toArray();
        if (cp.length <= OPERATION_MAX_LEN) return operation;
        return new String(cp, 0, OPERATION_MAX_LEN - 1) + "…";
    }

    private void write(Long operatorId, String operatorName, String module, String operation,
                       String targetType, Long targetId) {
        try {
            OperationLog record = new OperationLog();
            record.setOperatorId(operatorId != null ? operatorId : 0L);
            record.setOperatorName(truncate(operatorName, 64));
            record.setModule(module);
            record.setOperation(fitOperation(operation));
            record.setTargetType(truncate(targetType, 30));
            record.setTargetId(targetId);
            record.setHitCount(1);
            record.setIp(IpUtil.getCurrentIp());
            operationLogMapper.insert(record);
        } catch (Exception e) {
            log.warn("操作日志写入失败: module={}, operation={}", module, operation, e);
        }
    }

    /**
     * 操作人名称兜底：上下文缺失/异步线程时按 operatorId 回查用户表，仍取不到则记 system。
     * 避免新日志 operator_name 为空导致审计页看不到操作人。
     */
    private String resolveOperatorName(Long operatorId, String operatorName) {
        if (operatorName != null && !operatorName.isBlank()) {
            return operatorName;
        }
        if (operatorId != null && operatorId > 0) {
            try {
                User user = userMapper.selectById(operatorId);
                if (user != null && user.getUsername() != null && !user.getUsername().isBlank()) {
                    return user.getUsername();
                }
            } catch (Exception e) {
                log.warn("回查操作人用户名失败: operatorId={}", operatorId, e);
            }
        }
        return "system";
    }

    private String truncate(String value, int max) {
        if (value == null) return null;
        return value.length() <= max ? value : value.substring(0, max);
    }
}
