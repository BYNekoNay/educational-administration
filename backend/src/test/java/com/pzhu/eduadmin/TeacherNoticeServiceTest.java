package com.pzhu.eduadmin;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.pzhu.eduadmin.modules.notice.entity.Notice;
import com.pzhu.eduadmin.modules.notice.mapper.NoticeMapper;
import com.pzhu.eduadmin.modules.notice.service.NoticeServiceImpl;
import com.pzhu.eduadmin.modules.statistics.service.OperationLogService;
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
import static org.mockito.Mockito.when;

/**
 * V25：教师公告只返回 ALL/TEACHER、已到发布时间、定向本人或全体。
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("教师公告可见范围")
class TeacherNoticeServiceTest {

    @Mock private NoticeMapper noticeMapper;
    @Mock private OperationLogService operationLogService;

    @BeforeAll
    static void initLambdaCache() {
        MybatisConfiguration cfg = new MybatisConfiguration();
        MapperBuilderAssistant asst = new MapperBuilderAssistant(cfg, "");
        TableInfoHelper.initTableInfo(asst, Notice.class);
    }

    @Test
    @DisplayName("教师公告查询：receiver_type IN (ALL,TEACHER) + 发布时间 + 定向本人")
    @SuppressWarnings("unchecked")
    void pageForTeacher_filters() {
        Notice notice = new Notice();
        notice.setId(1L);
        notice.setTitle("教师教研通知");
        Page<Notice> page = new Page<>(1, 10);
        page.setRecords(List.of(notice));
        when(noticeMapper.selectPage(any(Page.class), any(LambdaQueryWrapper.class))).thenReturn(page);

        NoticeServiceImpl service = new NoticeServiceImpl(noticeMapper, operationLogService);
        Page<Notice> result = service.pageForTeacher(7L, 1, 10);

        assertThat(result.getRecords()).hasSize(1);
        ArgumentCaptor<LambdaQueryWrapper<Notice>> captor = ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        org.mockito.Mockito.verify(noticeMapper).selectPage(any(Page.class), captor.capture());
        LambdaQueryWrapper<Notice> wrapper = captor.getValue();
        String sql = wrapper.getSqlSegment();
        assertThat(sql).contains("receiver_type");
        assertThat(sql).contains("publish_time");
        assertThat(wrapper.getParamNameValuePairs().values()).contains("ALL", "TEACHER", 7L);
    }
}
