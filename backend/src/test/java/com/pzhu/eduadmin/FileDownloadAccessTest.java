package com.pzhu.eduadmin;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.pzhu.eduadmin.modules.course.entity.ClassStudent;
import com.pzhu.eduadmin.modules.course.mapper.ClassGroupMapper;
import com.pzhu.eduadmin.modules.course.mapper.ClassStudentMapper;
import com.pzhu.eduadmin.modules.exam.mapper.ExamSignupMapper;
import com.pzhu.eduadmin.modules.file.controller.FileController;
import com.pzhu.eduadmin.modules.file.entity.FileAsset;
import com.pzhu.eduadmin.modules.file.mapper.FileAssetMapper;
import com.pzhu.eduadmin.modules.file.service.FileAssetService;
import com.pzhu.eduadmin.modules.file.service.FileStorageService;
import com.pzhu.eduadmin.modules.learning.entity.Homework;
import com.pzhu.eduadmin.modules.learning.entity.HomeworkSubmission;
import com.pzhu.eduadmin.modules.learning.mapper.HomeworkMapper;
import com.pzhu.eduadmin.modules.learning.mapper.HomeworkSubmissionMapper;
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
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.nio.file.Path;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 受保护文件下载（E2）HTTP 层测试：
 * 越权必须返回真实 HTTP 403（不是 HTTP 200 + body code=403），归属家长/教师正常 200。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("受保护文件下载 HTTP 状态")
class FileDownloadAccessTest {

    private static final Long TEACHER_ID = 2L;
    private static final Long PARENT_ID = 7L;
    private static final Long STUDENT_ID = 5L;

    @TempDir
    Path tempDir;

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

    private MockMvc mockMvc;
    private String storedName;

    @BeforeAll
    static void initLambdaCache() {
        MybatisConfiguration cfg = new MybatisConfiguration();
        MapperBuilderAssistant asst = new MapperBuilderAssistant(cfg, "");
        TableInfoHelper.initTableInfo(asst, FileAsset.class);
        TableInfoHelper.initTableInfo(asst, ParentStudent.class);
        TableInfoHelper.initTableInfo(asst, ClassStudent.class);
    }

    @BeforeEach
    void setUp() throws Exception {
        FileStorageService storage = new FileStorageService(tempDir.toString());
        String url = storage.store(new MockMultipartFile("file", "hw.png", "image/png",
                new byte[]{(byte) 0x89, 'P', 'N', 'G', 0x0d, 0x0a, 0x1a, 0x0a, 0, 0, 0, 0}));
        storedName = url.substring(url.lastIndexOf('/') + 1);
        FileAssetService assetService = new FileAssetService(fileAssetMapper, homeworkSubmissionMapper,
                homeworkMapper, classMomentMapper, examSignupMapper, classStudentMapper,
                classGroupMapper, parentStudentMapper, scheduleLessonMapper, userMapper);
        mockMvc = MockMvcBuilders
                .standaloneSetup(new FileController(storage, assetService))
                .build();
    }

    @AfterEach
    void tearDown() {
        CurrentUserHolder.clear();
    }

    private void loginAs(Long userId, String roleCode) {
        CurrentUserHolder.set(new LoginUser(userId, "user-" + userId, roleCode));
    }

    private FileAsset asset(Long ownerId, String bizType, Long bizId) {
        FileAsset asset = new FileAsset();
        asset.setId(1L);
        asset.setStoredName(storedName);
        asset.setOwnerUserId(ownerId);
        asset.setBizType(bizType);
        asset.setBizId(bizId);
        return asset;
    }

    @Test
    @DisplayName("他人文件 — 真实 HTTP 403")
    void otherUserForbidden() throws Exception {
        when(fileAssetMapper.selectOne(any())).thenReturn(asset(8L, null, null));
        loginAs(PARENT_ID, "PARENT");

        mockMvc.perform(get("/api/files/" + storedName))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith("application/json"))
                .andExpect(jsonPath("$.code").value(403));
    }

    @Test
    @DisplayName("绑定家长可读子女提交附件 — HTTP 200")
    void boundParentAllowed() throws Exception {
        when(fileAssetMapper.selectOne(any()))
                .thenReturn(asset(8L, FileAssetService.BIZ_HOMEWORK, 100L));
        HomeworkSubmission submission = new HomeworkSubmission();
        submission.setId(100L);
        submission.setHomeworkId(10L);
        submission.setStudentId(STUDENT_ID);
        when(homeworkSubmissionMapper.selectById(100L)).thenReturn(submission);
        when(parentStudentMapper.selectCount(any())).thenReturn(1L);
        loginAs(PARENT_ID, "PARENT");

        mockMvc.perform(get("/api/files/" + storedName))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("非绑定家长读他人子女提交附件 — 真实 HTTP 403")
    void unboundParentForbidden() throws Exception {
        // 上传人是第三方（9），当前家长（8）既非 owner 也未绑定该学员
        when(fileAssetMapper.selectOne(any()))
                .thenReturn(asset(9L, FileAssetService.BIZ_HOMEWORK, 100L));
        HomeworkSubmission submission = new HomeworkSubmission();
        submission.setId(100L);
        submission.setHomeworkId(10L);
        submission.setStudentId(STUDENT_ID);
        when(homeworkSubmissionMapper.selectById(100L)).thenReturn(submission);
        when(parentStudentMapper.selectCount(any())).thenReturn(0L);
        loginAs(8L, "PARENT");

        mockMvc.perform(get("/api/files/" + storedName))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("任课教师可读作业提交附件 — HTTP 200")
    void homeworkOwnerTeacherAllowed() throws Exception {
        when(fileAssetMapper.selectOne(any()))
                .thenReturn(asset(8L, FileAssetService.BIZ_HOMEWORK, 100L));
        HomeworkSubmission submission = new HomeworkSubmission();
        submission.setId(100L);
        submission.setHomeworkId(10L);
        submission.setStudentId(STUDENT_ID);
        when(homeworkSubmissionMapper.selectById(100L)).thenReturn(submission);
        Homework homework = new Homework();
        homework.setId(10L);
        homework.setTeacherId(TEACHER_ID);
        when(homeworkMapper.selectById(10L)).thenReturn(homework);
        loginAs(TEACHER_ID, "TEACHER");

        mockMvc.perform(get("/api/files/" + storedName))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("非任课教师 — 真实 HTTP 403")
    void otherTeacherForbidden() throws Exception {
        when(fileAssetMapper.selectOne(any()))
                .thenReturn(asset(8L, FileAssetService.BIZ_HOMEWORK, 100L));
        HomeworkSubmission submission = new HomeworkSubmission();
        submission.setId(100L);
        submission.setHomeworkId(10L);
        submission.setStudentId(STUDENT_ID);
        when(homeworkSubmissionMapper.selectById(100L)).thenReturn(submission);
        Homework homework = new Homework();
        homework.setId(10L);
        homework.setTeacherId(TEACHER_ID);
        when(homeworkMapper.selectById(10L)).thenReturn(homework);
        loginAs(3L, "TEACHER");

        mockMvc.perform(get("/api/files/" + storedName))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("历史无归属文件 — 非管理员真实 HTTP 403，管理员 200")
    void historyFileAdminOnly() throws Exception {
        when(fileAssetMapper.selectOne(any())).thenReturn(null);

        loginAs(PARENT_ID, "PARENT");
        mockMvc.perform(get("/api/files/" + storedName))
                .andExpect(status().isForbidden());

        loginAs(9L, "EDU_ADMIN");
        mockMvc.perform(get("/api/files/" + storedName))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("课堂瞬间图片 — 同班家长 200，非同班家长真实 HTTP 403")
    void classMomentImageAccess() throws Exception {
        Long momentId = 300L;
        Long classId = 400L;
        when(fileAssetMapper.selectOne(any()))
                .thenReturn(asset(9L, FileAssetService.BIZ_CLASS_MOMENT, momentId));
        com.pzhu.eduadmin.modules.learning.entity.ClassMoment moment =
                new com.pzhu.eduadmin.modules.learning.entity.ClassMoment();
        moment.setId(momentId);
        moment.setClassId(classId);
        moment.setTeacherId(TEACHER_ID);
        moment.setStatus(1);
        when(classMomentMapper.selectById(momentId)).thenReturn(moment);
        when(classStudentMapper.selectCount(any())).thenReturn(1L, 0L);
        ParentStudent binding = new ParentStudent();
        binding.setParentUserId(PARENT_ID);
        binding.setStudentId(STUDENT_ID);
        when(parentStudentMapper.selectList(any())).thenReturn(java.util.List.of(binding), java.util.List.of());

        loginAs(PARENT_ID, "PARENT");
        mockMvc.perform(get("/api/files/" + storedName))
                .andExpect(status().isOk());

        loginAs(8L, "PARENT");
        mockMvc.perform(get("/api/files/" + storedName))
                .andExpect(status().isForbidden());
    }
}
