package com.pzhu.eduadmin;

import com.pzhu.eduadmin.common.dto.BatchResult;
import com.pzhu.eduadmin.modules.learning.controller.GrowthReportController;
import com.pzhu.eduadmin.modules.learning.dto.GrowthReportBatchGenerateRequest;
import com.pzhu.eduadmin.modules.learning.entity.StudentGrowthReport;
import com.pzhu.eduadmin.modules.learning.service.GrowthReportService;
import com.pzhu.eduadmin.modules.learning.service.LearningService;
import com.pzhu.eduadmin.modules.notification.service.ParentNotifyService;
import com.pzhu.eduadmin.modules.student.mapper.ParentStudentMapper;
import com.pzhu.eduadmin.security.CurrentUserHolder;
import com.pzhu.eduadmin.security.LoginUser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("V51：成长报告批量生成先校验教师归属再查报告状态")
class GrowthReportControllerOrderTest {

    @Mock private GrowthReportService growthReportService;
    @Mock private LearningService learningService;
    @Mock private ParentNotifyService parentNotifyService;
    @Mock private ParentStudentMapper parentStudentMapper;

    @AfterEach
    void tearDown() {
        CurrentUserHolder.clear();
    }

    @Test
    @DisplayName("批量扫描 published 前先调用 verifyTeacherStudentAccess")
    void batchGenerate_ChecksAccessBeforeFindReport() {
        CurrentUserHolder.set(new LoginUser(7L, "teacher", "TEACHER"));
        GrowthReportBatchGenerateRequest request = new GrowthReportBatchGenerateRequest();
        request.setStudentIds(List.of(5L));
        request.setPeriodStart(LocalDate.now().minusMonths(1));
        request.setPeriodEnd(LocalDate.now());
        when(growthReportService.findReport(eq(5L), eq(1), any())).thenReturn(null);
        StudentGrowthReport report = new StudentGrowthReport();
        report.setId(1L);
        when(growthReportService.generate(any(), eq(7L))).thenReturn(report);

        GrowthReportController controller = new GrowthReportController(
                growthReportService, learningService, parentNotifyService, parentStudentMapper);
        BatchResult result = controller.batchGenerate(request).getData();

        InOrder order = inOrder(learningService, growthReportService);
        order.verify(learningService).verifyTeacherStudentAccess(7L, 5L);
        order.verify(growthReportService).findReport(eq(5L), eq(1), any());
        assertThat(result.getSuccessCount()).isEqualTo(1);
    }
}