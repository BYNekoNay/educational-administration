package com.pzhu.eduadmin;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.pzhu.eduadmin.common.EntityNameResolver;
import com.pzhu.eduadmin.modules.enrollment.mapper.EnrollmentMapper;
import com.pzhu.eduadmin.modules.lead.entity.LeadInfo;
import com.pzhu.eduadmin.modules.lead.mapper.LeadFollowUpMapper;
import com.pzhu.eduadmin.modules.lead.mapper.LeadInfoMapper;
import com.pzhu.eduadmin.modules.lead.service.LeadServiceImpl;
import com.pzhu.eduadmin.modules.student.mapper.StudentMapper;
import com.pzhu.eduadmin.modules.user.mapper.UserMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * V26：潜客到期回访筛选。
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("潜客到期回访筛选")
class LeadFollowUpDueTest {

    @Mock private LeadInfoMapper leadInfoMapper;
    @Mock private LeadFollowUpMapper leadFollowUpMapper;
    @Mock private StudentMapper studentMapper;
    @Mock private EnrollmentMapper enrollmentMapper;
    @Mock private EntityNameResolver nameResolver;
    @Mock private UserMapper userMapper;

    @InjectMocks private LeadServiceImpl leadService;

    @BeforeAll
    static void initLambdaCache() {
        MybatisConfiguration cfg = new MybatisConfiguration();
        MapperBuilderAssistant asst = new MapperBuilderAssistant(cfg, "");
        TableInfoHelper.initTableInfo(asst, LeadInfo.class);
    }

    @Test
    @DisplayName("followUpDue=true 按状态与下次回访时间过滤")
    @SuppressWarnings("unchecked")
    void pageLeads_followUpDue() {
        LeadInfo lead = new LeadInfo();
        lead.setId(1L);
        lead.setStudentName("林小满");
        Page<LeadInfo> page = new Page<>(1, 10);
        page.setRecords(List.of(lead));
        when(leadInfoMapper.selectPage(any(Page.class), any(LambdaQueryWrapper.class))).thenReturn(page);

        Page<LeadInfo> result = leadService.pageLeads(1, 10, null, null, null, null, true);

        assertThat(result.getRecords()).hasSize(1);
        org.mockito.ArgumentCaptor<LambdaQueryWrapper<LeadInfo>> captor =
                org.mockito.ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        org.mockito.Mockito.verify(leadInfoMapper).selectPage(any(Page.class), captor.capture());
        String sql = captor.getValue().getSqlSegment();
        assertThat(sql).contains("next_follow_up_at");
        assertThat(sql).contains("status");
    }
}
