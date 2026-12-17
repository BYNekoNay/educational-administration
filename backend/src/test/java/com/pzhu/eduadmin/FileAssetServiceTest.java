package com.pzhu.eduadmin;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.pzhu.eduadmin.modules.course.entity.ClassGroup;
import com.pzhu.eduadmin.modules.course.entity.ClassStudent;
import com.pzhu.eduadmin.modules.course.mapper.ClassGroupMapper;
import com.pzhu.eduadmin.modules.course.mapper.ClassStudentMapper;
import com.pzhu.eduadmin.modules.exam.entity.ExamSignup;
import com.pzhu.eduadmin.modules.exam.mapper.ExamSignupMapper;
import com.pzhu.eduadmin.modules.file.entity.FileAsset;
import com.pzhu.eduadmin.modules.file.mapper.FileAssetMapper;
import com.pzhu.eduadmin.modules.file.service.FileAssetService;
import com.pzhu.eduadmin.modules.learning.entity.ClassMoment;
import com.pzhu.eduadmin.modules.learning.entity.Homework;
import com.pzhu.eduadmin.modules.learning.entity.HomeworkSubmission;
import com.pzhu.eduadmin.modules.learning.mapper.HomeworkMapper;
import com.pzhu.eduadmin.modules.learning.mapper.HomeworkSubmissionMapper;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;
import com.pzhu.eduadmin.modules.schedule.mapper.ScheduleLessonMapper;
import com.pzhu.eduadmin.modules.student.entity.ParentStudent;
import com.pzhu.eduadmin.modules.student.mapper.ParentStudentMapper;
import com.pzhu.eduadmin.security.LoginUser;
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

import static org.assertj.core.api.Assertions.assertThat;
import java.util.List;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 文件归属与读取鉴权（E2）单元测试。
 * 覆盖：管理员/上传人放行、他人拒绝、教师作业归属、家长-子女绑定、
 * 历史无归属文件仅管理端可读、绑定回填不覆盖已有业务归属。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("文件归属防越权")
class FileAssetServiceTest {

    private static final Long TEACHER_ID = 2L;
    private static final Long PARENT_ID = 7L;
    private static final Long STUDENT_ID = 5L;

    @Mock private FileAssetMapper fileAssetMapper;
    @Mock private HomeworkSubmissionMapper homeworkSubmissionMapper;
    @Mock private HomeworkMapper homeworkMapper;
    @Mock private com.pzhu.eduadmin.modules.learning.mapper.ClassMomentMapper classMomentMapper;
    @Mock private ExamSignupMapper examSignupMapper;
    @Mock private ClassStudentMapper classStudentMapper;
    @Mock private ClassGroupMapper classGroupMapper;
    @Mock private ParentStudentMapper parentStudentMapper;
    @Mock private ScheduleLessonMapper scheduleLessonMapper;
    @Mock private com.pzhu.eduadmin.modules.user.mapper.UserMapper userMapper;

    private FileAssetService service;

    @BeforeAll
    static void initLambdaCache() {
        MybatisConfiguration cfg = new MybatisConfiguration();
        MapperBuilderAssistant asst = new MapperBuilderAssistant(cfg, "");
        TableInfoHelper.initTableInfo(asst, FileAsset.class);
        TableInfoHelper.initTableInfo(asst, ParentStudent.class);
        TableInfoHelper.initTableInfo(asst, ClassStudent.class);
    }

    @BeforeEach
    void setUp() {
        service = new FileAssetService(fileAssetMapper, homeworkSubmissionMapper, homeworkMapper,
                classMomentMapper, examSignupMapper, classStudentMapper, classGroupMapper,
                parentStudentMapper, scheduleLessonMapper, userMapper);
    }

    private LoginUser user(Long id, String roleCode) {
        return new LoginUser(id, "user-" + id, roleCode);
    }

    private FileAsset asset(Long ownerId, String bizType, Long bizId) {
        FileAsset asset = new FileAsset();
        asset.setId(1L);
        asset.setStoredName("0123456789abcdef0123456789abcdef.png");
        asset.setOwnerUserId(ownerId);
        asset.setBizType(bizType);
        asset.setBizId(bizId);
        return asset;
    }

    private HomeworkSubmission submission(Long homeworkId, Long studentId) {
        HomeworkSubmission submission = new HomeworkSubmission();
        submission.setId(100L);
        submission.setHomeworkId(homeworkId);
        submission.setStudentId(studentId);
        return submission;
    }

    @Test
    @DisplayName("管理员放行未登记归属的历史文件")
    void canRead_HistoryFile_AdminAllowed() {
        when(fileAssetMapper.selectOne(any())).thenReturn(null);

        assertThat(service.canRead("history.png", user(9L, "SUPER_ADMIN"))).isTrue();
        assertThat(service.canRead("history.png", user(9L, "EDU_ADMIN"))).isTrue();
    }

    @Test
    @DisplayName("历史文件对非管理员拒绝")
    void canRead_HistoryFile_NonAdminDenied() {
        when(fileAssetMapper.selectOne(any())).thenReturn(null);

        assertThat(service.canRead("history.png", user(PARENT_ID, "PARENT"))).isFalse();
        assertThat(service.canRead("history.png", user(TEACHER_ID, "TEACHER"))).isFalse();
        assertThat(service.canRead("history.png", user(4L, "FINANCE"))).isFalse();
    }

    @Test
    @DisplayName("上传人本人放行，其他家长拒绝")
    void canRead_OwnerAllowed_StrangerDenied() {
        when(fileAssetMapper.selectOne(any())).thenReturn(asset(PARENT_ID, null, null));

        assertThat(service.canRead("f.png", user(PARENT_ID, "PARENT"))).isTrue();
        assertThat(service.canRead("f.png", user(8L, "PARENT"))).isFalse();
    }

    @Test
    @DisplayName("教师仅可读自己布置作业的提交附件")
    void canRead_TeacherHomeworkSubmission() {
        when(fileAssetMapper.selectOne(any()))
                .thenReturn(asset(PARENT_ID, FileAssetService.BIZ_HOMEWORK, 100L));
        when(homeworkSubmissionMapper.selectById(100L)).thenReturn(submission(10L, STUDENT_ID));
        Homework homework = new Homework();
        homework.setId(10L);
        homework.setTeacherId(TEACHER_ID);
        when(homeworkMapper.selectById(10L)).thenReturn(homework);

        assertThat(service.canRead("f.png", user(TEACHER_ID, "TEACHER"))).isTrue();
        assertThat(service.canRead("f.png", user(3L, "TEACHER"))).isFalse();
    }

    @Test
    @DisplayName("家长仅可读绑定子女的作业提交附件")
    void canRead_ParentHomeworkSubmission() {
        when(fileAssetMapper.selectOne(any()))
                .thenReturn(asset(TEACHER_ID, FileAssetService.BIZ_HOMEWORK, 100L));
        when(homeworkSubmissionMapper.selectById(100L)).thenReturn(submission(10L, STUDENT_ID));
        when(parentStudentMapper.selectCount(any())).thenReturn(1L, 0L);

        assertThat(service.canRead("f.png", user(PARENT_ID, "PARENT"))).isTrue();
        assertThat(service.canRead("f.png", user(8L, "PARENT"))).isFalse();
    }

    @Test
    @DisplayName("家长仅可读绑定子女的考级证书")
    void canRead_ParentCertificate() {
        when(fileAssetMapper.selectOne(any()))
                .thenReturn(asset(9L, FileAssetService.BIZ_CERTIFICATE, 200L));
        ExamSignup signup = new ExamSignup();
        signup.setId(200L);
        signup.setStudentId(STUDENT_ID);
        when(examSignupMapper.selectById(200L)).thenReturn(signup);
        when(parentStudentMapper.selectCount(any())).thenReturn(1L, 0L);

        assertThat(service.canRead("cert.png", user(PARENT_ID, "PARENT"))).isTrue();
        assertThat(service.canRead("cert.png", user(8L, "PARENT"))).isFalse();
    }

    @Test
    @DisplayName("课堂瞬间：任课教师/同班家长可读，非任课教师/非同班家长拒绝")
    void canRead_ClassMomentBranch() {
        Long momentId = 300L;
        Long classId = 400L;
        when(fileAssetMapper.selectOne(any()))
                .thenReturn(asset(9L, FileAssetService.BIZ_CLASS_MOMENT, momentId));
        ClassMoment moment = new ClassMoment();
        moment.setId(momentId);
        moment.setClassId(classId);
        moment.setTeacherId(TEACHER_ID);
        moment.setStatus(1);
        when(classMomentMapper.selectById(momentId)).thenReturn(moment);
        ClassGroup group = new ClassGroup();
        group.setId(classId);
        group.setTeacherId(TEACHER_ID);
        when(classGroupMapper.selectById(classId)).thenReturn(group);
        when(classStudentMapper.selectCount(any())).thenReturn(1L, 0L);
        ParentStudent binding = new ParentStudent();
        binding.setParentUserId(PARENT_ID);
        binding.setStudentId(STUDENT_ID);
        when(parentStudentMapper.selectList(any())).thenReturn(List.of(binding), List.of());

        assertThat(service.canRead("moment.png", user(TEACHER_ID, "TEACHER"))).isTrue();
        assertThat(service.canRead("moment.png", user(3L, "TEACHER"))).isFalse();
        assertThat(service.canRead("moment.png", user(PARENT_ID, "PARENT"))).isTrue();
        assertThat(service.canRead("moment.png", user(8L, "PARENT"))).isFalse();
    }

    @Test
    @DisplayName("课堂瞬间被隐藏后：家长拒绝，发布教师仍可读")
    void canRead_ClassMomentHidden() {
        Long momentId = 301L;
        when(fileAssetMapper.selectOne(any()))
                .thenReturn(asset(9L, FileAssetService.BIZ_CLASS_MOMENT, momentId));
        ClassMoment hidden = new ClassMoment();
        hidden.setId(momentId);
        hidden.setClassId(400L);
        hidden.setTeacherId(TEACHER_ID);
        hidden.setStatus(2);
        when(classMomentMapper.selectById(momentId)).thenReturn(hidden);
        when(classStudentMapper.selectCount(any())).thenReturn(1L);

        assertThat(service.canRead("moment.png", user(PARENT_ID, "PARENT"))).isFalse();
        assertThat(service.canRead("moment.png", user(TEACHER_ID, "TEACHER"))).isTrue();
    }

    @Test
    @DisplayName("作业布置附件：同班在读学员家长可读，非本班家长拒绝")
    void canRead_HomeworkAssignAttachment() {
        when(fileAssetMapper.selectOne(any()))
                .thenReturn(asset(TEACHER_ID, FileAssetService.BIZ_HOMEWORK_ASSIGN, 10L));
        Homework homework = new Homework();
        homework.setId(10L);
        homework.setLessonId(11L);
        homework.setTeacherId(TEACHER_ID);
        when(homeworkMapper.selectById(10L)).thenReturn(homework);
        ScheduleLesson lesson = new ScheduleLesson();
        lesson.setId(11L);
        lesson.setClassId(100L);
        when(scheduleLessonMapper.selectById(11L)).thenReturn(lesson);
        when(classStudentMapper.selectCount(any())).thenReturn(1L, 0L);
        ParentStudent binding = new ParentStudent();
        binding.setParentUserId(PARENT_ID);
        binding.setStudentId(STUDENT_ID);
        when(parentStudentMapper.selectList(any())).thenReturn(List.of(binding), List.of());

        assertThat(service.canRead("hw.png", user(PARENT_ID, "PARENT"))).isTrue();
        assertThat(service.canRead("hw.png", user(8L, "PARENT"))).isFalse();
    }

    @Test
    @DisplayName("绑定回填：无业务归属时写入 biz_type/biz_id")
    void bind_FillsWhenBizTypeNull() {
        when(fileAssetMapper.selectOne(any())).thenReturn(asset(PARENT_ID, null, null));

        service.bind("/api/files/0123456789abcdef0123456789abcdef.png",
                FileAssetService.BIZ_HOMEWORK, 100L);

        verify(fileAssetMapper).update(any(), any());
    }

    @Test
    @DisplayName("V50：解绑软删时同步刷新 update_time，保证释放保留期计算正确")
    void unbind_SetsIsDeletedAndUpdateTime() {
        FileAsset bound = asset(PARENT_ID, FileAssetService.BIZ_HOMEWORK, 100L);
        when(fileAssetMapper.selectOne(any())).thenReturn(bound);

        service.unbind("/api/files/0123456789abcdef0123456789abcdef.png",
                FileAssetService.BIZ_HOMEWORK, 100L);

        org.mockito.ArgumentCaptor<com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<FileAsset>> cap =
                org.mockito.ArgumentCaptor.forClass(com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper.class);
        verify(fileAssetMapper).update(any(), cap.capture());
        assertThat(cap.getValue().getSqlSet()).contains("is_deleted").contains("update_time");
    }

    @Test
    @DisplayName("绑定回填：已有业务归属时不覆盖")
    void bind_DoesNotOverrideExistingBiz() {
        when(fileAssetMapper.selectOne(any()))
                .thenReturn(asset(PARENT_ID, FileAssetService.BIZ_CERTIFICATE, 200L));

        service.bind("/api/files/0123456789abcdef0123456789abcdef.png",
                FileAssetService.BIZ_HOMEWORK, 100L);

        verify(fileAssetMapper, never()).update(any(), any());
    }
}
