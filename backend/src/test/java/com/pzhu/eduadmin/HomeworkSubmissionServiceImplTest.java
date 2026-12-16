package com.pzhu.eduadmin;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.modules.course.entity.ClassStudent;
import com.pzhu.eduadmin.modules.course.mapper.ClassStudentMapper;
import com.pzhu.eduadmin.modules.learning.dto.HomeworkReviewRequest;
import com.pzhu.eduadmin.modules.learning.dto.HomeworkSubmitRequest;
import com.pzhu.eduadmin.modules.learning.entity.Homework;
import com.pzhu.eduadmin.modules.learning.entity.HomeworkSubmission;
import com.pzhu.eduadmin.modules.learning.mapper.HomeworkMapper;
import com.pzhu.eduadmin.modules.learning.mapper.HomeworkSubmissionMapper;
import com.pzhu.eduadmin.modules.learning.service.HomeworkSubmissionServiceImpl;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;
import com.pzhu.eduadmin.modules.schedule.mapper.ScheduleLessonMapper;
import com.pzhu.eduadmin.modules.student.entity.ParentStudent;
import com.pzhu.eduadmin.modules.student.mapper.ParentStudentMapper;
import com.pzhu.eduadmin.modules.student.mapper.StudentMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 作业提交与批改服务单元测试（1B）。
 * 覆盖：家长绑定/班级归属/已批改不可改、教师归属、CAS 防重复批改、附件序列化、名册合并。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("作业提交与批改服务")
class HomeworkSubmissionServiceImplTest {

    @Mock private HomeworkSubmissionMapper submissionMapper;
    @Mock private HomeworkMapper homeworkMapper;
    @Mock private ScheduleLessonMapper scheduleLessonMapper;
    @Mock private ClassStudentMapper classStudentMapper;
    @Mock private ParentStudentMapper parentStudentMapper;
    @Mock private StudentMapper studentMapper;
    @Mock private com.pzhu.eduadmin.modules.file.service.FileAssetService fileAssetService;

    private HomeworkSubmissionServiceImpl service;

    @BeforeAll
    static void initLambdaCache() {
        MybatisConfiguration cfg = new MybatisConfiguration();
        MapperBuilderAssistant asst = new MapperBuilderAssistant(cfg, "");
        TableInfoHelper.initTableInfo(asst, Homework.class);
        TableInfoHelper.initTableInfo(asst, HomeworkSubmission.class);
        TableInfoHelper.initTableInfo(asst, ClassStudent.class);
        TableInfoHelper.initTableInfo(asst, ScheduleLesson.class);
        TableInfoHelper.initTableInfo(asst, ParentStudent.class);
    }

    @BeforeEach
    void setUp() {
        service = new HomeworkSubmissionServiceImpl(submissionMapper, homeworkMapper,
                scheduleLessonMapper, classStudentMapper, parentStudentMapper,
                studentMapper, new ObjectMapper(), fileAssetService);
        com.pzhu.eduadmin.security.CurrentUserHolder.set(
                new com.pzhu.eduadmin.security.LoginUser(7L, "parent1", "PARENT"));
        // 默认附件可读且无既有归属；越权用例单独覆盖
        lenient().when(fileAssetService.canRead(any(String.class), any())).thenReturn(true);
        lenient().when(fileAssetService.findByStoredName(any(String.class))).thenReturn(null);

        Homework homework = new Homework();
        homework.setId(1L);
        homework.setLessonId(11L);
        homework.setTeacherId(4L);
        lenient().when(homeworkMapper.selectById(1L)).thenReturn(homework);

        ScheduleLesson lesson = new ScheduleLesson();
        lesson.setId(11L);
        lesson.setClassId(100L);
        lenient().when(scheduleLessonMapper.selectById(11L)).thenReturn(lesson);
    }

    private HomeworkSubmitRequest submitRequest(Long studentId, String content, List<String> urls) {
        HomeworkSubmitRequest r = new HomeworkSubmitRequest();
        r.setStudentId(studentId);
        r.setContent(content);
        r.setAttachmentUrls(urls);
        return r;
    }

    // ==================== 提交 ====================

    @Test
    @DisplayName("首次提交：插入待批改记录（status=1、submittedAt、parentUserId）")
    void submit_newInsertsPending() {
        when(parentStudentMapper.selectCount(any())).thenReturn(1L);
        when(classStudentMapper.selectCount(any())).thenReturn(1L);
        when(submissionMapper.selectOne(any())).thenReturn(null);

        HomeworkSubmission result = service.submit(1L, 7L,
                submitRequest(5L, "  完成练习  ", null));

        verify(submissionMapper).insert(any(HomeworkSubmission.class));
        assertThat(result.getStatus()).isEqualTo(1);
        assertThat(result.getContent()).isEqualTo("完成练习");
        assertThat(result.getParentUserId()).isEqualTo(7L);
        assertThat(result.getSubmittedAt()).isNotNull();
    }

    @Test
    @DisplayName("未绑定家长提交：403")
    void submit_bindingFail() {
        when(parentStudentMapper.selectCount(any())).thenReturn(0L);

        assertThatThrownBy(() -> service.submit(1L, 99L, submitRequest(5L, "内容", null)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("绑定关系");
    }

    @Test
    @DisplayName("学员不在作业班级：403")
    void submit_notInClass() {
        when(parentStudentMapper.selectCount(any())).thenReturn(1L);
        when(classStudentMapper.selectCount(any())).thenReturn(0L);

        assertThatThrownBy(() -> service.submit(1L, 7L, submitRequest(5L, "内容", null)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("不在该作业对应的班级中");
    }

    @Test
    @DisplayName("已批改作业不允许再次修改：409")
    void submit_gradedImmutable() {
        when(parentStudentMapper.selectCount(any())).thenReturn(1L);
        when(classStudentMapper.selectCount(any())).thenReturn(1L);
        HomeworkSubmission graded = new HomeworkSubmission();
        graded.setStatus(2);
        when(submissionMapper.selectOne(any())).thenReturn(graded);

        assertThatThrownBy(() -> service.submit(1L, 7L, submitRequest(5L, "内容", null)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("已批改");
    }

    @Test
    @DisplayName("待批改状态下再次提交：覆盖更新（CAS 锁 status=1）")
    void submit_resubmitOverwritesPending() {
        when(parentStudentMapper.selectCount(any())).thenReturn(1L);
        when(classStudentMapper.selectCount(any())).thenReturn(1L);
        HomeworkSubmission pending = new HomeworkSubmission();
        pending.setId(9L);
        pending.setStatus(1);
        when(submissionMapper.selectOne(any())).thenReturn(pending);
        when(submissionMapper.update(any(), any())).thenReturn(1);
        when(submissionMapper.selectOne(any())).thenReturn(pending);

        HomeworkSubmission result = service.submit(1L, 7L,
                submitRequest(5L, "修改后的内容", null));

        // 覆盖更新带 status=1 前置条件（防与批改并发）
        org.mockito.ArgumentCaptor<com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper>
                captor = org.mockito.ArgumentCaptor.forClass(
                        com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper.class);
        verify(submissionMapper).update(eq(null), captor.capture());
        assertThat(result).isNotNull();
    }

    @Test
    @DisplayName("附件序列化：过滤非 /api/files/ 前缀，仅保留合法上传路径")
    void submit_filtersInvalidAttachmentUrls() {
        when(parentStudentMapper.selectCount(any())).thenReturn(1L);
        when(classStudentMapper.selectCount(any())).thenReturn(1L);
        when(submissionMapper.selectOne(any())).thenReturn(null);

        service.submit(1L, 7L, submitRequest(5L, null,
                List.of("/api/files/a1b2c3d4e5f60718293a4b5c6d7e8f01.jpg", "http://evil.com/x.jpg")));

        org.mockito.ArgumentCaptor<HomeworkSubmission> captor =
                org.mockito.ArgumentCaptor.forClass(HomeworkSubmission.class);
        verify(submissionMapper).insert(captor.capture());
        assertThat(captor.getValue().getAttachmentUrls())
                .isEqualTo("[\"/api/files/a1b2c3d4e5f60718293a4b5c6d7e8f01.jpg\"]");
    }

    @Test
    @DisplayName("附件不可读（他人上传）— 提交 403，不落库")
    void submit_unreadableAttachmentRejected() {
        when(parentStudentMapper.selectCount(any())).thenReturn(1L);
        when(classStudentMapper.selectCount(any())).thenReturn(1L);
        when(submissionMapper.selectOne(any())).thenReturn(null);
        when(fileAssetService.canRead(eq("a1b2c3d4e5f60718293a4b5c6d7e8f01.jpg"), any())).thenReturn(false);

        assertThatThrownBy(() -> service.submit(1L, 7L, submitRequest(5L, null,
                List.of("/api/files/a1b2c3d4e5f60718293a4b5c6d7e8f01.jpg"))))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getCode()).isEqualTo(403));
        verify(submissionMapper, never()).insert(any(HomeworkSubmission.class));
    }

    @Test
    @DisplayName("附件已归属其他业务（他人提交/证书等）— 403")
    void submit_attachmentOwnedByOtherBizRejected() {
        when(parentStudentMapper.selectCount(any())).thenReturn(1L);
        when(classStudentMapper.selectCount(any())).thenReturn(1L);
        when(submissionMapper.selectOne(any())).thenReturn(null);
        com.pzhu.eduadmin.modules.file.entity.FileAsset bound =
                new com.pzhu.eduadmin.modules.file.entity.FileAsset();
        bound.setStoredName("a1b2c3d4e5f60718293a4b5c6d7e8f01.jpg");
        bound.setBizType(com.pzhu.eduadmin.modules.file.service.FileAssetService.BIZ_HOMEWORK);
        bound.setBizId(999L);
        when(fileAssetService.findByStoredName("a1b2c3d4e5f60718293a4b5c6d7e8f01.jpg")).thenReturn(bound);

        assertThatThrownBy(() -> service.submit(1L, 7L, submitRequest(5L, null,
                List.of("/api/files/a1b2c3d4e5f60718293a4b5c6d7e8f01.jpg"))))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getCode()).isEqualTo(403));
        verify(submissionMapper, never()).insert(any(HomeworkSubmission.class));
    }

    @Test
    @DisplayName("待批改重复提交沿用本次提交自己的历史附件 — 允许")
    void submit_resubmitOwnAttachmentAllowed() {
        when(parentStudentMapper.selectCount(any())).thenReturn(1L);
        when(classStudentMapper.selectCount(any())).thenReturn(1L);
        HomeworkSubmission pending = new HomeworkSubmission();
        pending.setId(9L);
        pending.setStatus(1);
        when(submissionMapper.selectOne(any())).thenReturn(pending);
        when(submissionMapper.update(any(), any())).thenReturn(1);
        com.pzhu.eduadmin.modules.file.entity.FileAsset own =
                new com.pzhu.eduadmin.modules.file.entity.FileAsset();
        own.setStoredName("a1b2c3d4e5f60718293a4b5c6d7e8f01.jpg");
        own.setBizType(com.pzhu.eduadmin.modules.file.service.FileAssetService.BIZ_HOMEWORK);
        own.setBizId(9L);
        when(fileAssetService.findByStoredName("a1b2c3d4e5f60718293a4b5c6d7e8f01.jpg")).thenReturn(own);

        HomeworkSubmission result = service.submit(1L, 7L, submitRequest(5L, "重交",
                List.of("/api/files/a1b2c3d4e5f60718293a4b5c6d7e8f01.jpg")));

        assertThat(result).isNotNull();
        verify(submissionMapper).update(eq(null), any());
    }

    @org.junit.jupiter.api.AfterEach
    void tearDown() {
        com.pzhu.eduadmin.security.CurrentUserHolder.clear();
    }

    @Test
    @DisplayName("内容与附件全空：400")
    void submit_requiresContentOrAttachment() {
        when(parentStudentMapper.selectCount(any())).thenReturn(1L);
        when(classStudentMapper.selectCount(any())).thenReturn(1L);

        assertThatThrownBy(() -> service.submit(1L, 7L, submitRequest(5L, "  ", List.of(" "))))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("至少填写一项");
    }

    // ==================== 批改 ====================

    @Test
    @DisplayName("教师批改非本人布置的作业：403（teacherRole=true）")
    void review_teacherNotOwner() {
        assertThatThrownBy(() -> service.review(1L, 5L, 999L, true,
                reviewRequest("A", "好")))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("只能批改自己布置的作业");
    }

    @Test
    @DisplayName("管理角色批改不受布置教师限制（teacherRole=false）")
    void review_adminAllowed() {
        when(classStudentMapper.selectCount(any())).thenReturn(1L);
        HomeworkSubmission pending = new HomeworkSubmission();
        pending.setId(9L);
        pending.setStatus(1);
        when(submissionMapper.selectOne(any())).thenReturn(pending);
        when(submissionMapper.update(any(), any())).thenReturn(1);

        HomeworkSubmission result = service.review(1L, 5L, 2L, false, reviewRequest("A", "好"));

        assertThat(result.getStatus()).isEqualTo(2);
        assertThat(result.getScore()).isEqualTo("A");
    }

    @Test
    @DisplayName("学员未提交作业不可批改：409")
    void review_notSubmitted() {
        when(classStudentMapper.selectCount(any())).thenReturn(1L);
        when(submissionMapper.selectOne(any())).thenReturn(null);

        assertThatThrownBy(() -> service.review(1L, 5L, 4L, true, reviewRequest("A", "好")))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("尚未提交作业");
    }

    @Test
    @DisplayName("已批改不可重复批改：409")
    void review_alreadyReviewed() {
        when(classStudentMapper.selectCount(any())).thenReturn(1L);
        HomeworkSubmission graded = new HomeworkSubmission();
        graded.setStatus(2);
        when(submissionMapper.selectOne(any())).thenReturn(graded);

        assertThatThrownBy(() -> service.review(1L, 5L, 4L, true, reviewRequest("A", "好")))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("不可重复批改");
    }

    @Test
    @DisplayName("批改成功：CAS 更新 1→2，评分与评语 trim 后落库")
    void review_success() {
        when(classStudentMapper.selectCount(any())).thenReturn(1L);
        HomeworkSubmission pending = new HomeworkSubmission();
        pending.setId(9L);
        pending.setStatus(1);
        when(submissionMapper.selectOne(any())).thenReturn(pending);
        when(submissionMapper.update(any(), any())).thenReturn(1);

        HomeworkSubmission result = service.review(1L, 5L, 4L, true, reviewRequest(" A ", " 好 "));

        assertThat(result.getStatus()).isEqualTo(2);
        assertThat(result.getScore()).isEqualTo("A");
        assertThat(result.getTeacherComment()).isEqualTo("好");
        assertThat(result.getReviewerTeacherId()).isEqualTo(4L);
        assertThat(result.getReviewedAt()).isNotNull();
        verify(submissionMapper).update(any(), any());
    }

    @Test
    @DisplayName("评分与评语全空：400")
    void review_requiresScoreOrComment() {
        when(classStudentMapper.selectCount(any())).thenReturn(1L);

        assertThatThrownBy(() -> service.review(1L, 5L, 4L, true, reviewRequest(" ", null)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("至少填写一项");
        verify(submissionMapper, never()).update(any(), any());
    }

    // ==================== 名册合并 ====================

    @Test
    @DisplayName("教师名册：班级全体学员 + 提交状态合并，未提交为 0")
    void listSubmissions_mergesRoster() {
        ClassStudent cs1 = new ClassStudent();
        cs1.setStudentId(5L);
        ClassStudent cs2 = new ClassStudent();
        cs2.setStudentId(6L);
        when(classStudentMapper.selectList(any())).thenReturn(List.of(cs1, cs2));
        Map<String, Object> nameRow = new HashMap<>();
        nameRow.put("id", 5L);
        nameRow.put("name", "张小明");
        Map<String, Object> nameRow2 = new HashMap<>();
        nameRow2.put("id", 6L);
        nameRow2.put("name", "李小红");
        when(studentMapper.selectNamesByIdsIncludeDeleted(any()))
                .thenReturn(List.of(nameRow, nameRow2));
        HomeworkSubmission submitted = new HomeworkSubmission();
        submitted.setStudentId(5L);
        submitted.setId(9L);
        submitted.setStatus(1);
        submitted.setContent("作业内容");
        when(submissionMapper.selectList(any())).thenReturn(List.of(submitted));

        List<Map<String, Object>> rows = service.listSubmissionsForTeacher(1L);

        assertThat(rows).hasSize(2);
        assertThat(rows.get(0)).containsEntry("studentId", 5L)
                .containsEntry("status", 1).containsEntry("content", "作业内容");
        assertThat(rows.get(1)).containsEntry("studentId", 6L).containsEntry("status", 0);
    }

    private HomeworkReviewRequest reviewRequest(String score, String comment) {
        HomeworkReviewRequest r = new HomeworkReviewRequest();
        r.setScore(score);
        r.setTeacherComment(comment);
        return r;
    }
}
