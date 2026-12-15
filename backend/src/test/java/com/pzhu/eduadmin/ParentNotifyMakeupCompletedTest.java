package com.pzhu.eduadmin;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.pzhu.eduadmin.common.EntityNameResolver;
import com.pzhu.eduadmin.modules.course.mapper.ClassStudentMapper;
import com.pzhu.eduadmin.modules.course.mapper.ClassGroupMapper;
import com.pzhu.eduadmin.modules.finance.mapper.LessonAccountMapper;
import com.pzhu.eduadmin.modules.notification.entity.Notification;
import com.pzhu.eduadmin.modules.notification.service.NotificationService;
import com.pzhu.eduadmin.modules.notification.service.ParentNotifyService;
import com.pzhu.eduadmin.modules.schedule.mapper.ScheduleLessonMapper;
import com.pzhu.eduadmin.modules.student.dto.MakeupVO;
import com.pzhu.eduadmin.modules.student.entity.ParentStudent;
import com.pzhu.eduadmin.modules.student.mapper.ParentStudentMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * V25：补课完成通知（MAKEUP_COMPLETED）文案与幂等键。
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("补课完成家长通知")
class ParentNotifyMakeupCompletedTest {

    @Mock private NotificationService notificationService;
    @Mock private ParentStudentMapper parentStudentMapper;
    @Mock private ScheduleLessonMapper scheduleLessonMapper;
    @Mock private ClassGroupMapper classGroupMapper;
    @Mock private ClassStudentMapper classStudentMapper;
    @Mock private LessonAccountMapper lessonAccountMapper;
    @Mock private EntityNameResolver nameResolver;
    @Mock private com.pzhu.eduadmin.modules.system.service.SysConfigService sysConfigService;
    @Mock private com.pzhu.eduadmin.modules.schedule.mapper.ClassroomMapper classroomMapper;

    @BeforeAll
    static void initLambdaCache() {
        MybatisConfiguration cfg = new MybatisConfiguration();
        MapperBuilderAssistant asst = new MapperBuilderAssistant(cfg, "");
        TableInfoHelper.initTableInfo(asst, ParentStudent.class);
    }

    @Test
    @DisplayName("完成补课：发 MAKEUP_COMPLETED，含补课ID幂等键")
    void notifyMakeupCompleted_success() {
        ParentStudent link = new ParentStudent();
        link.setParentUserId(7L);
        link.setStudentId(5L);
        when(parentStudentMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of(link));
        when(nameResolver.getStudentName(5L)).thenReturn("刘子轩");
        when(notificationService.sendOnce(eq(7L), any(Notification.class),
                startsWith("MAKEUP_COMPLETED:9:"))).thenReturn(true);

        ParentNotifyService service = new ParentNotifyService(notificationService, parentStudentMapper,
                scheduleLessonMapper, classGroupMapper, classStudentMapper, lessonAccountMapper,
                nameResolver, sysConfigService, classroomMapper);
        MakeupVO vo = new MakeupVO();
        vo.setId(9L);
        vo.setStudentId(5L);
        vo.setTargetDate(LocalDate.now());
        vo.setClassName("主持B班");
        service.notifyMakeupCompleted(vo);

        ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
        verify(notificationService).sendOnce(eq(7L), captor.capture(), startsWith("MAKEUP_COMPLETED:9:"));
        Notification notification = captor.getValue();
        assertThat(notification.getType()).isEqualTo("MAKEUP_COMPLETED");
        assertThat(notification.getTitle()).isEqualTo("补课已完成");
        assertThat(notification.getContent()).contains("补课已完成").contains("主持B班");
        assertThat(notification.getRelatedId()).isEqualTo(9L);
    }
}
