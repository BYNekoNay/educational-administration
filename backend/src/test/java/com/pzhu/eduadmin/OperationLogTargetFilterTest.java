package com.pzhu.eduadmin;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.pzhu.eduadmin.modules.statistics.entity.OperationLog;
import com.pzhu.eduadmin.modules.statistics.mapper.OperationLogMapper;
import com.pzhu.eduadmin.modules.statistics.service.OperationLogServiceImpl;
import com.pzhu.eduadmin.modules.statistics.service.StatisticsServiceImpl;
import com.pzhu.eduadmin.modules.user.mapper.UserMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * V27：操作人快照 + 按业务对象反查。
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("操作日志对象反查")
class OperationLogTargetFilterTest {

    @Mock private OperationLogMapper operationLogMapper;
    @Mock private UserMapper userMapper;

    @BeforeAll
    static void initLambdaCache() {
        MybatisConfiguration cfg = new MybatisConfiguration();
        MapperBuilderAssistant asst = new MapperBuilderAssistant(cfg, "");
        TableInfoHelper.initTableInfo(asst, OperationLog.class);
    }

    @Test
    @DisplayName("logAs：显式 operatorId/operatorName 快照")
    void logAs_writesSnapshot() {
        OperationLogServiceImpl service = new OperationLogServiceImpl(operationLogMapper, userMapper);

        service.logAs(0L, "ghost", "登录认证", "用户登录失败", "USER", null);

        ArgumentCaptor<OperationLog> captor = ArgumentCaptor.forClass(OperationLog.class);
        verify(operationLogMapper).insert(captor.capture());
        OperationLog log = captor.getValue();
        assertThat(log.getOperatorId()).isZero();
        assertThat(log.getOperatorName()).isEqualTo("ghost");
        assertThat(log.getTargetType()).isEqualTo("USER");
        assertThat(log.getTargetId()).isNull();
    }

    @Test
    @DisplayName("logAs：operatorName 为空时按 operatorId 回查用户名")
    void logAs_fillsNameFromUserWhenMissing() {
        com.pzhu.eduadmin.modules.user.entity.User user = new com.pzhu.eduadmin.modules.user.entity.User();
        user.setId(1L);
        user.setUsername("admin");
        when(userMapper.selectById(1L)).thenReturn(user);

        OperationLogServiceImpl service = new OperationLogServiceImpl(operationLogMapper, userMapper);
        service.logAs(1L, null, "系统参数", "更新参数", null, null);

        ArgumentCaptor<OperationLog> captor = ArgumentCaptor.forClass(OperationLog.class);
        verify(operationLogMapper).insert(captor.capture());
        assertThat(captor.getValue().getOperatorName()).isEqualTo("admin");
    }

    @Test
    @DisplayName("logAs：无用户上下文时兜底记为 system")
    void logAs_fallsBackToSystem() {
        OperationLogServiceImpl service = new OperationLogServiceImpl(operationLogMapper, userMapper);

        service.logAs(0L, null, "定时任务", "自动结课", null, null);

        ArgumentCaptor<OperationLog> captor = ArgumentCaptor.forClass(OperationLog.class);
        verify(operationLogMapper).insert(captor.capture());
        assertThat(captor.getValue().getOperatorName()).isEqualTo("system");
    }

    @Test
    @DisplayName("按 targetType + targetId 反查，优先保留 operatorName 快照")
    @SuppressWarnings("unchecked")
    void pageOperationLogs_filtersTargetAndKeepsSnapshot() {
        OperationLog log = new OperationLog();
        log.setId(1L);
        log.setOperatorId(0L);
        log.setOperatorName("ghost");
        log.setTargetType("USER");
        log.setTargetId(5L);
        Page<OperationLog> page = new Page<>(1, 10);
        page.setRecords(List.of(log));
        when(operationLogMapper.selectPage(any(Page.class), any(LambdaQueryWrapper.class))).thenReturn(page);

        StatisticsServiceImpl service = new StatisticsServiceImpl(
                null, operationLogMapper, null, userMapper,
                null, null, null, null, null, null, null, null, null);
        Page<OperationLog> result = service.pageOperationLogs(1, 10, null, null, null,
                null, null, "USER", 5L);

        assertThat(result.getRecords()).hasSize(1);
        assertThat(result.getRecords().get(0).getOperatorName()).isEqualTo("ghost");
        ArgumentCaptor<LambdaQueryWrapper<OperationLog>> captor =
                ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        verify(operationLogMapper).selectPage(any(Page.class), captor.capture());
        String sql = captor.getValue().getSqlSegment();
        assertThat(sql).contains("target_type").contains("target_id");
        assertThat(captor.getValue().getParamNameValuePairs().values()).contains("USER", 5L);
        verifyNoInteractions(userMapper);
    }
}
