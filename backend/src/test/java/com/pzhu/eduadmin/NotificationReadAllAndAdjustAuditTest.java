package com.pzhu.eduadmin;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.pzhu.eduadmin.modules.notification.entity.Notification;
import com.pzhu.eduadmin.modules.notification.mapper.NotificationMapper;
import com.pzhu.eduadmin.modules.notification.service.NotificationServiceImpl;
import com.pzhu.eduadmin.modules.schedule.controller.ScheduleController;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleAdjustRequest;
import com.pzhu.eduadmin.modules.schedule.service.ScheduleImportService;
import com.pzhu.eduadmin.modules.schedule.service.ScheduleService;
import com.pzhu.eduadmin.modules.user.mapper.UserMapper;
import com.pzhu.eduadmin.modules.user.service.UserService;
import com.pzhu.eduadmin.observability.BusinessMetrics;
import com.pzhu.eduadmin.security.CurrentUserHolder;
import com.pzhu.eduadmin.security.LoginUser;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * V25：一键全部已读 + 调课审批通知拆分为 ADJUST_AUDIT。
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("通知全部已读与调课审批类型")
class NotificationReadAllAndAdjustAuditTest {

    @Mock private NotificationMapper notificationMapper;
    @Mock private BusinessMetrics businessMetrics;
    @Mock private com.pzhu.eduadmin.modules.notification.channel.NotificationChannelDispatcher channelDispatcher;

    @Mock private ScheduleService scheduleService;
    @Mock private ScheduleImportService scheduleImportService;
    @Mock private UserMapper userMapper;
    @Mock private UserService userService;
    @Mock private com.pzhu.eduadmin.modules.notification.service.NotificationService notificationService;

    @BeforeAll
    static void initLambdaCache() {
        MybatisConfiguration cfg = new MybatisConfiguration();
        MapperBuilderAssistant asst = new MapperBuilderAssistant(cfg, "");
        TableInfoHelper.initTableInfo(asst, Notification.class);
    }

    @AfterEach
    void tearDown() {
        CurrentUserHolder.clear();
    }

    @Test
    @DisplayName("全部已读：按当前用户和 is_read=0 批量更新")
    @SuppressWarnings("unchecked")
    void markAllRead_updatesOwnUnread() {
        when(notificationMapper.update(any(), any(LambdaUpdateWrapper.class))).thenReturn(3);
        NotificationServiceImpl service = new NotificationServiceImpl(
                notificationMapper, businessMetrics, channelDispatcher);

        int updated = service.markAllRead(7L);

        assertThat(updated).isEqualTo(3);
        ArgumentCaptor<LambdaUpdateWrapper<Notification>> captor =
                ArgumentCaptor.forClass(LambdaUpdateWrapper.class);
        verify(notificationMapper).update(any(), captor.capture());
        LambdaUpdateWrapper<Notification> wrapper = captor.getValue();
        assertThat(wrapper.getSqlSegment()).contains("user_id").contains("is_read");
        assertThat(wrapper.getParamNameValuePairs().values()).contains(7L, 0);
    }

    @Test
    @DisplayName("调课审批通知 type=ADJUST_AUDIT，relatedId=申请ID")
    void auditAdjustRequest_usesAdjustAuditType() {
        CurrentUserHolder.set(new LoginUser(1L, "admin", "SUPER_ADMIN"));
        ScheduleAdjustRequest request = new ScheduleAdjustRequest();
        request.setId(5L);
        request.setApplicantId(9L);
        when(scheduleService.auditAdjustRequest(1L, 2, 1L, "ok")).thenReturn(request);

        ScheduleController controller = new ScheduleController(
                scheduleService, scheduleImportService, null, userMapper, userService, notificationService);
        controller.auditAdjustRequest(1L, 2, "ok");

        ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
        verify(notificationService).send(eq(9L), captor.capture());
        Notification notification = captor.getValue();
        assertThat(notification.getType()).isEqualTo("ADJUST_AUDIT");
        assertThat(notification.getRelatedId()).isEqualTo(5L);
    }
}
