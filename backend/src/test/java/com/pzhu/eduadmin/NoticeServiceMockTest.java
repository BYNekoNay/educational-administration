package com.pzhu.eduadmin;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.pzhu.eduadmin.common.QueryHelper;
import com.pzhu.eduadmin.modules.notice.entity.Notice;
import com.pzhu.eduadmin.modules.notice.mapper.NoticeMapper;
import com.pzhu.eduadmin.modules.notice.service.NoticeServiceImpl;
import com.pzhu.eduadmin.common.EntityNameResolver;
import com.pzhu.eduadmin.modules.statistics.service.OperationLogService;
import com.pzhu.eduadmin.security.CurrentUserHolder;
import com.pzhu.eduadmin.security.LoginUser;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("公告服务 Mock 单元测试")
class NoticeServiceMockTest {

    @Mock private NoticeMapper noticeMapper;
    @Mock private OperationLogService operationLogService;
    @Mock private EntityNameResolver nameResolver;

    @InjectMocks
    private NoticeServiceImpl noticeService;

    private MockedStatic<QueryHelper> queryHelperMock;

    @BeforeAll
    static void initLambdaCache() {
        MybatisConfiguration configuration = new MybatisConfiguration();
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(configuration, "");
        TableInfoHelper.initTableInfo(assistant, Notice.class);
    }

    @BeforeEach
    void setUp() {
        CurrentUserHolder.set(new LoginUser(1L, "admin", "SUPER_ADMIN"));
        queryHelperMock = mockStatic(QueryHelper.class);
    }

    @AfterEach
    void tearDown() {
        CurrentUserHolder.clear();
        if (queryHelperMock != null) queryHelperMock.close();
    }

    @Test
    @DisplayName("分页查询无关键词")
    void page_NoKeyword() {
        Notice notice = new Notice();
        notice.setId(1L);
        notice.setTitle("测试公告");
        Page<Notice> mockPage = new Page<>(1, 10);
        mockPage.setRecords(List.of(notice));
        when(noticeMapper.selectPage(any(Page.class), any(LambdaQueryWrapper.class)))
                .thenReturn(mockPage);

        Page<Notice> result = noticeService.page(1, 10, null, null, null);

        assertThat(result.getRecords()).hasSize(1);
        assertThat(result.getRecords().get(0).getTitle()).isEqualTo("测试公告");
    }

    @Test
    @DisplayName("按关键词搜索公告")
    void page_WithKeyword() {
        Notice notice = new Notice();
        notice.setId(1L);
        notice.setTitle("重要通知");
        Page<Notice> mockPage = new Page<>(1, 10);
        mockPage.setRecords(List.of(notice));
        when(noticeMapper.selectPage(any(Page.class), any(LambdaQueryWrapper.class)))
                .thenReturn(mockPage);

        Page<Notice> result = noticeService.page(1, 10, "重要", null, null);

        assertThat(result.getRecords()).hasSize(1);
    }

    @Test
    @DisplayName("按 ID 查询公告")
    void getById_Found() {
        Notice notice = new Notice();
        notice.setId(1L);
        notice.setTitle("测试公告");
        when(noticeMapper.selectById(1L)).thenReturn(notice);

        Notice result = noticeService.getById(1L);

        assertThat(result.getTitle()).isEqualTo("测试公告");
    }

    @Test
    @DisplayName("创建公告并写操作日志")
    void create_Success() {
        doAnswer(inv -> { inv.getArgument(0, Notice.class).setId(100L); return 1; })
                .when(noticeMapper).insert(any(Notice.class));

        Notice notice = new Notice();
        notice.setTitle("新公告");
        notice.setContent("内容");

        Notice result = noticeService.create(notice);

        assertThat(result.getId()).isEqualTo(100L);
        verify(operationLogService).log(anyString(), anyString());
    }

    @Test
    @DisplayName("更新公告并记录日志 — 返回更新后的数据")
    void update_Success() {
        when(noticeMapper.updateById(any(Notice.class))).thenReturn(1);
        Notice updated = new Notice();
        updated.setId(50L);
        updated.setTitle("更新后的标题");
        when(noticeMapper.selectById(50L)).thenReturn(updated);

        Notice notice = new Notice();
        notice.setId(50L);
        notice.setTitle("新标题");

        Notice result = noticeService.update(notice);

        assertThat(result.getTitle()).isEqualTo("更新后的标题");
        verify(operationLogService).log(anyString(), anyString());
    }

    @Test
    @DisplayName("删除公告成功返回 true 并写日志")
    void delete_Success() {
        when(noticeMapper.deleteById(100L)).thenReturn(1);


        boolean result = noticeService.delete(100L);

        assertThat(result).isTrue();
        verify(operationLogService).log(anyString(), anyString());
    }

    @Test
    @DisplayName("删除不存在的公告返回 false，不写日志")
    void delete_NotFound() {
        when(noticeMapper.deleteById(999L)).thenReturn(0);

        boolean result = noticeService.delete(999L);

        assertThat(result).isFalse();
        verify(operationLogService, never()).log(anyString(), anyString());
    }

    /**
     * INC-153：定时发布公告此前只有 create/update 两个投递入口，两者对「发布时间在未来」都直接 return，
     * 结果是到点后公告列表里看得见、通知中心一条都没有。这里验证兜底扫描会投递，且去重键稳定可幂等。
     */
    @Test
    @DisplayName("INC-153：到点公告由兜底任务投递，同一版本重复扫描不重复投递（进程内去重键稳定）")
    void dispatchDueScheduledNotices_deliversWithStableDedupeKey() {
        com.pzhu.eduadmin.modules.notification.service.NotificationService notificationService =
                mock(com.pzhu.eduadmin.modules.notification.service.NotificationService.class);
        when(notificationService.sendOnce(any(), any(), anyString())).thenReturn(true);
        org.springframework.test.util.ReflectionTestUtils.setField(noticeService, "notificationService", notificationService);
        org.springframework.test.util.ReflectionTestUtils.setField(noticeService, "userMapper",
                mock(com.pzhu.eduadmin.modules.user.mapper.UserMapper.class));

        Notice due = new Notice();
        due.setId(88L);
        due.setTitle("期末停课");
        due.setContent("12 月 30 日全天停课");
        due.setReceiverId(7L); // 指定接收人，避开按角色批量取数
        due.setPublishTime(java.time.LocalDateTime.now().minusMinutes(1));
        due.setUpdateTime(java.time.LocalDateTime.now().minusMinutes(1));
        when(noticeMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of(due));

        noticeService.dispatchDueScheduledNotices();
        noticeService.dispatchDueScheduledNotices();

        org.mockito.ArgumentCaptor<String> keys = org.mockito.ArgumentCaptor.forClass(String.class);
        // 同一版本（noticeId + updateTime）进程内已记录，第二次扫描直接跳过，不再逐人查去重表
        verify(notificationService, times(1)).sendOnce(eq(7L), any(), keys.capture());
        assertThat(keys.getAllValues()).containsOnly("NOTICE:88:"
                + due.getUpdateTime().truncatedTo(java.time.temporal.ChronoUnit.SECONDS).toString().replace(':', '-') + ":7");
    }

    @Test
    @DisplayName("V53：立即发布回查 DB 秒级时间，定时回扫同版本不会再推送第二次")
    void create_immediateDispatch_usesDbTruncatedVersion_noDuplicate() {
        com.pzhu.eduadmin.modules.notification.service.NotificationService notificationService =
                mock(com.pzhu.eduadmin.modules.notification.service.NotificationService.class);
        when(notificationService.sendOnce(any(), any(), anyString())).thenReturn(true);
        org.springframework.test.util.ReflectionTestUtils.setField(noticeService, "notificationService", notificationService);
        org.springframework.test.util.ReflectionTestUtils.setField(noticeService, "userMapper",
                mock(com.pzhu.eduadmin.modules.user.mapper.UserMapper.class));

        java.time.LocalDateTime now = java.time.LocalDateTime.now();
        java.time.LocalDateTime dbSecond = now.truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        when(noticeMapper.insert(any(Notice.class))).thenAnswer(inv -> {
            Notice n = inv.getArgument(0, Notice.class);
            n.setId(101L);
            n.setUpdateTime(now); // 模拟 MetaHandler 填入带纳秒时间
            return 1;
        });
        Notice dbNotice = new Notice();
        dbNotice.setId(101L);
        dbNotice.setTitle("立即发布");
        dbNotice.setContent("立即发布正文");
        dbNotice.setReceiverId(7L);
        dbNotice.setPublishTime(now.minusSeconds(1));
        dbNotice.setUpdateTime(dbSecond); // 模拟 MySQL DATETIME 落库后截断到秒
        when(noticeMapper.selectById(101L)).thenReturn(dbNotice);
        when(noticeMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of(dbNotice));

        Notice req = new Notice();
        req.setTitle("立即发布");
        req.setContent("立即发布正文");
        req.setReceiverId(7L);
        req.setPublishTime(now.minusSeconds(1));
        noticeService.create(req);
        noticeService.dispatchDueScheduledNotices();

        org.mockito.ArgumentCaptor<String> keys = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(notificationService, times(1)).sendOnce(eq(7L), any(), keys.capture());
        assertThat(keys.getValue()).contains(dbSecond.toString().replace(':', '-'));
    }

    @Test
    @DisplayName("INC-153：未到点的公告创建时不投递")
    void create_futurePublishTime_doesNotDispatchYet() {
        com.pzhu.eduadmin.modules.notification.service.NotificationService notificationService =
                mock(com.pzhu.eduadmin.modules.notification.service.NotificationService.class);
        org.springframework.test.util.ReflectionTestUtils.setField(noticeService, "notificationService", notificationService);
        org.springframework.test.util.ReflectionTestUtils.setField(noticeService, "userMapper",
                mock(com.pzhu.eduadmin.modules.user.mapper.UserMapper.class));
        when(noticeMapper.insert(any(Notice.class))).thenAnswer(inv -> {
            inv.getArgument(0, Notice.class).setId(90L);
            return 1;
        });

        Notice notice = new Notice();
        notice.setTitle("元旦停课");
        notice.setContent("元旦停课一天");
        notice.setPublishTime(java.time.LocalDateTime.now().plusDays(2));

        noticeService.create(notice);

        verify(notificationService, never()).sendOnce(any(), any(), anyString());
    }
}
