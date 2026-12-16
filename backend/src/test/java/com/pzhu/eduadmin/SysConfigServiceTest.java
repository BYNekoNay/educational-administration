package com.pzhu.eduadmin;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.modules.statistics.service.OperationLogService;
import com.pzhu.eduadmin.modules.system.entity.SysConfig;
import com.pzhu.eduadmin.modules.system.mapper.SysConfigMapper;
import com.pzhu.eduadmin.modules.system.service.SysConfigServiceImpl;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * V27：系统业务参数读取、更新缓存刷新与类型/可编辑校验。
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("系统业务参数")
class SysConfigServiceTest {

    @Mock private SysConfigMapper sysConfigMapper;
    @Mock private OperationLogService operationLogService;

    @BeforeAll
    static void initLambdaCache() {
        MybatisConfiguration cfg = new MybatisConfiguration();
        MapperBuilderAssistant asst = new MapperBuilderAssistant(cfg, "");
        TableInfoHelper.initTableInfo(asst, SysConfig.class);
    }

    private SysConfig config(String key, String value, String type, int editable) {
        SysConfig c = new SysConfig();
        c.setConfigKey(key);
        c.setConfigValue(value);
        c.setValueType(type);
        c.setGroupCode("BUSINESS");
        c.setDescription("测试参数");
        c.setEditable(editable);
        return c;
    }

    @Test
    @DisplayName("读取：未配置时使用默认值")
    void getInt_default() {
        when(sysConfigMapper.selectList(any())).thenReturn(List.of());
        SysConfigServiceImpl service = new SysConfigServiceImpl(sysConfigMapper, operationLogService);
        assertThat(service.getInt("missing.key", 24)).isEqualTo(24);
        assertThat(service.getDecimal("missing.key", new BigDecimal("3"))).isEqualByComparingTo("3");
        assertThat(service.getBoolean("missing.key", true)).isTrue();
    }

    @Test
    @DisplayName("更新：刷新单 key 缓存并写审计")
    void update_refreshesCache() {
        SysConfig existing = config("enrollment.hold_hours", "24", "INT", 1);
        when(sysConfigMapper.selectById("enrollment.hold_hours")).thenReturn(existing);
        when(sysConfigMapper.updateById(any(SysConfig.class))).thenReturn(1);
        SysConfigServiceImpl service = new SysConfigServiceImpl(sysConfigMapper, operationLogService);

        service.updateValue("enrollment.hold_hours", "48", 7L);

        assertThat(service.getInt("enrollment.hold_hours", 24)).isEqualTo(48);
        verify(operationLogService).logAs(eq(7L), any(), eq("系统参数"), any(), eq("SYS_CONFIG"), any());
    }

    @Test
    @DisplayName("INC-159：并发读参数不会读到缓存重建过程中的空窗")
    void concurrentRead_neverSeesEmptyWindow() throws Exception {
        SysConfig baseline = config("enrollment.hold_hours", "24", "INT", 1);
        when(sysConfigMapper.selectList(any())).thenReturn(List.of(baseline));
        when(sysConfigMapper.selectById("enrollment.hold_hours")).thenReturn(baseline);
        when(sysConfigMapper.updateById(any(SysConfig.class))).thenReturn(1);
        SysConfigServiceImpl service = new SysConfigServiceImpl(sysConfigMapper, operationLogService);

        java.util.concurrent.atomic.AtomicBoolean stop = new java.util.concurrent.atomic.AtomicBoolean(false);
        java.util.concurrent.atomic.AtomicInteger nullHits = new java.util.concurrent.atomic.AtomicInteger();
        java.util.List<Thread> readers = new java.util.ArrayList<>();
        for (int i = 0; i < 6; i++) {
            Thread t = new Thread(() -> {
                while (!stop.get()) {
                    // 旧实现是 clear + 逐条 put，读线程正好落在中间就会拿到 null 并回落默认值
                    if (service.getString("enrollment.hold_hours", null) == null) {
                        nullHits.incrementAndGet();
                    }
                }
            });
            readers.add(t);
            t.start();
        }
        for (int round = 0; round < 400; round++) {
            service.updateValue("enrollment.hold_hours", String.valueOf(24 + (round % 5)), 7L);
        }
        stop.set(true);
        for (Thread t : readers) {
            t.join(5000);
        }

        assertThat(nullHits.get()).isZero();
    }

    @Test
    @DisplayName("非法类型：400")
    void update_invalidType() {
        when(sysConfigMapper.selectById("enrollment.hold_hours"))
                .thenReturn(config("enrollment.hold_hours", "24", "INT", 1));
        SysConfigServiceImpl service = new SysConfigServiceImpl(sysConfigMapper, operationLogService);

        assertThatThrownBy(() -> service.updateValue("enrollment.hold_hours", "abc", 7L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("整数");
    }

    @Test
    @DisplayName("非正数：400")
    void update_nonPositive() {
        when(sysConfigMapper.selectById("reminder.low_lesson_threshold"))
                .thenReturn(config("reminder.low_lesson_threshold", "3", "DECIMAL", 1));
        SysConfigServiceImpl service = new SysConfigServiceImpl(sysConfigMapper, operationLogService);

        assertThatThrownBy(() -> service.updateValue("reminder.low_lesson_threshold", "0", 7L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("正数");
    }

    @Test
    @DisplayName("不可编辑参数：400")
    void update_notEditable() {
        when(sysConfigMapper.selectById("fixed.key"))
                .thenReturn(config("fixed.key", "1", "INT", 0));
        SysConfigServiceImpl service = new SysConfigServiceImpl(sysConfigMapper, operationLogService);

        assertThatThrownBy(() -> service.updateValue("fixed.key", "2", 7L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("不可在线编辑");
    }
}
