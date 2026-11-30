package com.pzhu.eduadmin;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.modules.schedule.entity.Period;
import com.pzhu.eduadmin.modules.schedule.entity.RoomBooking;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;
import com.pzhu.eduadmin.modules.schedule.mapper.ClassroomMapper;
import com.pzhu.eduadmin.modules.schedule.mapper.PeriodMapper;
import com.pzhu.eduadmin.modules.schedule.mapper.RoomBookingMapper;
import com.pzhu.eduadmin.modules.schedule.mapper.ScheduleLessonMapper;
import com.pzhu.eduadmin.modules.schedule.service.ClassroomServiceImpl;
import com.pzhu.eduadmin.modules.schedule.service.PeriodService;
import com.pzhu.eduadmin.modules.statistics.service.OperationLogService;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.time.LocalTime;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * V25：教室预约取消 + 排课时段引用/时间/序号保护。
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("教室预约取消与排课时段保护")
class RoomBookingPeriodTest {

    @Mock private ClassroomMapper classroomMapper;
    @Mock private RoomBookingMapper roomBookingMapper;
    @Mock private ScheduleLessonMapper scheduleLessonMapper;
    @Mock private PeriodMapper periodMapper;
    @Mock private OperationLogService operationLogService;

    private ClassroomServiceImpl classroomService;
    private PeriodService periodService;

    @BeforeAll
    static void initLambdaCache() {
        MybatisConfiguration cfg = new MybatisConfiguration();
        MapperBuilderAssistant asst = new MapperBuilderAssistant(cfg, "");
        TableInfoHelper.initTableInfo(asst, RoomBooking.class);
        TableInfoHelper.initTableInfo(asst, ScheduleLesson.class);
        TableInfoHelper.initTableInfo(asst, Period.class);
    }

    private ClassroomServiceImpl classroomService() {
        if (classroomService == null) {
            classroomService = new ClassroomServiceImpl(
                    classroomMapper, roomBookingMapper, scheduleLessonMapper, operationLogService);
        }
        return classroomService;
    }

    private PeriodService periodService() {
        if (periodService == null) {
            periodService = new PeriodService(periodMapper, scheduleLessonMapper);
        }
        return periodService;
    }

    @Test
    @DisplayName("取消教室预约：逻辑删除并写操作日志")
    void deleteRoomBooking_success() {
        RoomBooking booking = new RoomBooking();
        booking.setId(9L);
        booking.setClassroomId(3L);
        booking.setStartTime(LocalDateTime.now().plusDays(1));
        when(roomBookingMapper.selectById(9L)).thenReturn(booking);
        when(roomBookingMapper.deleteById(9L)).thenReturn(1);

        classroomService().deleteRoomBooking(9L);

        verify(roomBookingMapper).deleteById(9L);
        verify(operationLogService).log(any(), any());
    }

    @Test
    @DisplayName("取消不存在的预约：404")
    void deleteRoomBooking_notFound() {
        when(roomBookingMapper.selectById(99L)).thenReturn(null);

        assertThatThrownBy(() -> classroomService().deleteRoomBooking(99L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("教室预约不存在");
        verify(roomBookingMapper, never()).deleteById(anyLong());
    }

    @Test
    @DisplayName("删除被课次引用的时段：409 且不删除")
    void deletePeriod_referencedRejected() {
        Period period = new Period();
        period.setId(1L);
        when(periodMapper.selectById(1L)).thenReturn(period);
        when(scheduleLessonMapper.selectCount(any(LambdaQueryWrapper.class))).thenReturn(2L);

        assertThatThrownBy(() -> periodService().delete(1L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("该时段已被课次引用，不可删除");
        verify(periodMapper, never()).deleteById(anyLong());
    }

    @Test
    @DisplayName("新增时段 slotOrder 重复：409 且不落库")
    void createPeriod_duplicateSlotOrder() {
        Period period = new Period();
        period.setName("第一节");
        period.setSlotOrder(1);
        period.setStartTime(LocalTime.of(9, 0));
        period.setEndTime(LocalTime.of(10, 0));
        when(periodMapper.selectCount(any(LambdaQueryWrapper.class))).thenReturn(1L);

        assertThatThrownBy(() -> periodService().create(period))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("节次序号已存在");
        verify(periodMapper, never()).insert(any(Period.class));
    }

    @Test
    @DisplayName("新增时段结束时间不晚于开始时间：400")
    void createPeriod_invalidTimeRange() {
        Period period = new Period();
        period.setName("第一节");
        period.setSlotOrder(1);
        period.setStartTime(LocalTime.of(10, 0));
        period.setEndTime(LocalTime.of(9, 0));

        assertThatThrownBy(() -> periodService().create(period))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("结束时间必须晚于开始时间");
        verify(periodMapper, never()).insert(any(Period.class));
    }
}
