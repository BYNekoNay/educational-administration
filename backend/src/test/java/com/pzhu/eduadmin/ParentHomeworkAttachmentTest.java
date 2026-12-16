package com.pzhu.eduadmin;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.modules.course.mapper.ClassStudentMapper;
import com.pzhu.eduadmin.modules.file.service.FileStorageService;
import com.pzhu.eduadmin.modules.learning.controller.LearningController;
import com.pzhu.eduadmin.modules.learning.entity.HomeworkSubmission;
import com.pzhu.eduadmin.modules.learning.mapper.HomeworkSubmissionMapper;
import com.pzhu.eduadmin.modules.learning.service.HomeworkSubmissionService;
import com.pzhu.eduadmin.modules.learning.service.LearningService;
import com.pzhu.eduadmin.modules.notification.service.ParentNotifyService;
import com.pzhu.eduadmin.modules.schedule.mapper.ScheduleLessonMapper;
import com.pzhu.eduadmin.modules.student.entity.ParentStudent;
import com.pzhu.eduadmin.modules.student.mapper.ParentStudentMapper;
import com.pzhu.eduadmin.security.CurrentUserHolder;
import com.pzhu.eduadmin.security.LoginUser;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.ResponseEntity;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 家长作业附件专用端点测试：
 * 家长-学员绑定、提交归属、下标范围与文件名解析必须逐项校验，越权返回 403。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("家长作业附件专用端点")
class ParentHomeworkAttachmentTest {

    private static final Long PARENT_ID = 7L;
    private static final Long STUDENT_ID = 5L;
    private static final String STORED_NAME = "0123456789abcdef0123456789abcdef.png";

    @TempDir Path tempDir;

    @Mock private LearningService learningService;
    @Mock private HomeworkSubmissionService homeworkSubmissionService;
    @Mock private ParentNotifyService parentNotifyService;
    @Mock private ParentStudentMapper parentStudentMapper;
    @Mock private ScheduleLessonMapper scheduleLessonMapper;
    @Mock private ClassStudentMapper classStudentMapper;
    @Mock private HomeworkSubmissionMapper homeworkSubmissionMapper;
    @Mock private FileStorageService fileStorageService;
    @Mock private com.pzhu.eduadmin.modules.file.service.FileAssetService fileAssetService;

    private LearningController controller;

    @BeforeAll
    static void initLambdaCache() {
        MybatisConfiguration cfg = new MybatisConfiguration();
        MapperBuilderAssistant asst = new MapperBuilderAssistant(cfg, "");
        TableInfoHelper.initTableInfo(asst, ParentStudent.class);
    }

    @BeforeEach
    void setUp() {
        controller = new LearningController(learningService, homeworkSubmissionService,
                parentNotifyService, parentStudentMapper, scheduleLessonMapper, classStudentMapper,
                homeworkSubmissionMapper, fileStorageService, fileAssetService, new ObjectMapper());
        CurrentUserHolder.set(new LoginUser(PARENT_ID, "parent1", "PARENT"));
        // 默认放行附件读权限；越权用例单独覆盖为 false
        org.mockito.Mockito.lenient().when(fileAssetService.canRead(
                org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.any())).thenReturn(true);
    }

    @AfterEach
    void tearDown() {
        CurrentUserHolder.clear();
    }

    private HomeworkSubmission submission(Long studentId, String attachmentUrls) {
        HomeworkSubmission submission = new HomeworkSubmission();
        submission.setId(100L);
        submission.setHomeworkId(10L);
        submission.setStudentId(studentId);
        submission.setAttachmentUrls(attachmentUrls);
        return submission;
    }

    private int codeOf(Throwable e) {
        return ((BusinessException) e).getCode();
    }

    @Test
    @DisplayName("非绑定家长 — 403")
    void notBoundParentRejected() {
        when(parentStudentMapper.selectCount(any())).thenReturn(0L);

        assertThatThrownBy(() -> controller.childHomeworkAttachment(STUDENT_ID, 100L, 0))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(codeOf(e)).isEqualTo(403));
    }

    @Test
    @DisplayName("提交不属于该学员 — 403")
    void submissionOfAnotherStudentRejected() {
        when(parentStudentMapper.selectCount(any())).thenReturn(1L);
        when(homeworkSubmissionMapper.selectById(100L))
                .thenReturn(submission(6L, "[\"/api/files/" + STORED_NAME + "\"]"));

        assertThatThrownBy(() -> controller.childHomeworkAttachment(STUDENT_ID, 100L, 0))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(codeOf(e)).isEqualTo(403));
    }

    @Test
    @DisplayName("附件下标越界 — 400")
    void indexOutOfRangeRejected() {
        when(parentStudentMapper.selectCount(any())).thenReturn(1L);
        when(homeworkSubmissionMapper.selectById(100L))
                .thenReturn(submission(STUDENT_ID, "[\"/api/files/" + STORED_NAME + "\"]"));

        assertThatThrownBy(() -> controller.childHomeworkAttachment(STUDENT_ID, 100L, 5))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(codeOf(e)).isEqualTo(400));
    }

    @Test
    @DisplayName("提交无附件 — 400")
    void emptyAttachmentsRejected() {
        when(parentStudentMapper.selectCount(any())).thenReturn(1L);
        when(homeworkSubmissionMapper.selectById(100L)).thenReturn(submission(STUDENT_ID, null));

        assertThatThrownBy(() -> controller.childHomeworkAttachment(STUDENT_ID, 100L, 0))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(codeOf(e)).isEqualTo(400));
    }

    @Test
    @DisplayName("绑定家长读取合法附件 — 200 且文件名进入白名单校验")
    void validAttachmentServedInline() throws Exception {
        when(parentStudentMapper.selectCount(any())).thenReturn(1L);
        when(homeworkSubmissionMapper.selectById(100L))
                .thenReturn(submission(STUDENT_ID, "[\"/api/files/" + STORED_NAME + "\"]"));
        Path file = Files.write(tempDir.resolve(STORED_NAME), new byte[]{1, 2, 3});
        when(fileStorageService.resolveForRead(STORED_NAME)).thenReturn(file);

        ResponseEntity<org.springframework.core.io.Resource> response =
                controller.childHomeworkAttachment(STUDENT_ID, 100L, 0);

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody()).isNotNull();
        verify(fileStorageService).resolveForRead(STORED_NAME);
    }

    @Test
    @DisplayName("跨家庭附件下载：文件归属他人不可读 — 403 且不触达磁盘读取")
    void crossFamilyAttachmentRejectedWith403() {
        when(parentStudentMapper.selectCount(any())).thenReturn(1L);
        when(homeworkSubmissionMapper.selectById(100L))
                .thenReturn(submission(STUDENT_ID, "[\"/api/files/" + STORED_NAME + "\"]"));
        when(fileAssetService.canRead(org.mockito.ArgumentMatchers.eq(STORED_NAME), any())).thenReturn(false);

        assertThatThrownBy(() -> controller.childHomeworkAttachment(STUDENT_ID, 100L, 0))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(codeOf(e)).isEqualTo(403));

        verify(fileStorageService, org.mockito.Mockito.never()).resolveForRead(STORED_NAME);
    }
}
