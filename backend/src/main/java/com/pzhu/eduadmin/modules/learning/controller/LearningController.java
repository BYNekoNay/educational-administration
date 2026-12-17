package com.pzhu.eduadmin.modules.learning.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.common.PageQuery;
import com.pzhu.eduadmin.common.PageResult;
import com.pzhu.eduadmin.common.Result;
import com.pzhu.eduadmin.modules.course.entity.ClassStudent;
import com.pzhu.eduadmin.modules.course.mapper.ClassStudentMapper;
import com.pzhu.eduadmin.modules.learning.dto.HomeworkReviewRequest;
import com.pzhu.eduadmin.modules.learning.dto.HomeworkSubmitRequest;
import com.pzhu.eduadmin.modules.learning.entity.Homework;
import com.pzhu.eduadmin.modules.learning.entity.HomeworkSubmission;
import com.pzhu.eduadmin.modules.learning.entity.LearningRecord;
import com.pzhu.eduadmin.modules.learning.mapper.HomeworkSubmissionMapper;
import com.pzhu.eduadmin.modules.learning.service.HomeworkSubmissionService;
import com.pzhu.eduadmin.modules.learning.service.LearningService;
import com.pzhu.eduadmin.modules.file.service.FileAssetService;
import com.pzhu.eduadmin.modules.file.service.FileStorageService;
import com.pzhu.eduadmin.modules.notification.service.ParentNotifyService;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;
import com.pzhu.eduadmin.modules.schedule.mapper.ScheduleLessonMapper;
import com.pzhu.eduadmin.modules.student.entity.ParentStudent;
import com.pzhu.eduadmin.modules.student.mapper.ParentStudentMapper;
import com.pzhu.eduadmin.security.CurrentUserHolder;
import com.pzhu.eduadmin.security.LoginUser;
import com.pzhu.eduadmin.security.RequireRole;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class LearningController {

    private final LearningService learningService;
    private final HomeworkSubmissionService homeworkSubmissionService;
    private final ParentNotifyService parentNotifyService;
    private final ParentStudentMapper parentStudentMapper;
    private final ScheduleLessonMapper scheduleLessonMapper;
    private final ClassStudentMapper classStudentMapper;
    private final HomeworkSubmissionMapper homeworkSubmissionMapper;
    private final FileStorageService fileStorageService;
    private final FileAssetService fileAssetService;
    private final ObjectMapper objectMapper;

    // ---- 教务端 ----

    @GetMapping("/edu/homeworks")
    @RequireRole({"SUPER_ADMIN", "EDU_ADMIN"})
    public Result<PageResult<Homework>> listHomeworks(PageQuery query) {
        return Result.success(PageResult.of(learningService.pageHomeworks((int) query.getPageNum(), (int) query.getPageSize())));
    }

    @PostMapping("/edu/homeworks")
    @RequireRole({"SUPER_ADMIN", "EDU_ADMIN", "TEACHER"})
    public Result<Homework> createHomework(@Valid @RequestBody Homework homework) {
        // Mass assignment protection: strip server-controlled fields
        homework.setId(null);
        homework.setCreateTime(null);
        homework.setUpdateTime(null);
        LoginUser currentUser = CurrentUserHolder.get();
        if ("TEACHER".equals(currentUser.getRoleCode())) {
            checkTeacherLessonAccess(homework.getLessonId());
            homework.setTeacherId(currentUser.getUserId());
        } else if (homework.getTeacherId() == null) {
            homework.setTeacherId(currentUser.getUserId());
        }
        Homework saved = learningService.createHomework(homework);
        // 创建/发布即提醒：deadline 非空时通知该班级绑定学员家长（sendOnce 幂等，失败不影响主流程）
        parentNotifyService.notifyHomeworkAssigned(saved);
        return Result.success(saved);
    }

    @PutMapping("/edu/homeworks/{id}")
    @RequireRole({"SUPER_ADMIN", "EDU_ADMIN", "TEACHER"})
    public Result<Homework> updateHomework(@PathVariable Long id, @Valid @RequestBody Homework homework) {
        Homework existing = learningService.getHomeworkById(id);
        if (existing == null) {
            throw new BusinessException(404, "作业不存在");
        }
        LoginUser currentUser = CurrentUserHolder.get();
        if ("TEACHER".equals(currentUser.getRoleCode())
                && !currentUser.getUserId().equals(existing.getTeacherId())) {
            throw new BusinessException(403, "只能修改自己布置的作业");
        }
        homework.setId(id);
        // Mass assignment protection: 作业归属与课次创建后不可变更
        homework.setLessonId(null);
        homework.setTeacherId(null);
        homework.setCreateTime(null);
        homework.setUpdateTime(null);
        Homework saved = learningService.updateHomework(homework);
        parentNotifyService.notifyHomeworkAssigned(saved);
        return Result.success(saved);
    }

    @GetMapping("/edu/learning-records")
    @RequireRole({"SUPER_ADMIN", "EDU_ADMIN"})
    public Result<PageResult<LearningRecord>> listLearningRecords(PageQuery query) {
        return Result.success(PageResult.of(learningService.pageLearningRecords((int) query.getPageNum(), (int) query.getPageSize())));
    }

    // ---- 教师端 ----

    @GetMapping("/teacher/students/{studentId}/archive")
    @RequireRole({"TEACHER", "SUPER_ADMIN", "EDU_ADMIN"})
    public Result<Map<String, Object>> studentArchive(@PathVariable Long studentId) {
        // 教师角色校验学员归属，防止任意教师查看任意学员档案
        com.pzhu.eduadmin.security.LoginUser loginUser = CurrentUserHolder.get();
        if ("TEACHER".equals(loginUser.getRoleCode())) {
            learningService.verifyTeacherStudentAccess(loginUser.getUserId(), studentId);
        }
        return Result.success(learningService.getStudentArchive(studentId));
    }

    // ---- 家长端 ----

    @GetMapping("/teacher/homeworks/{lessonId}")
    @RequireRole({"TEACHER", "SUPER_ADMIN", "EDU_ADMIN"})
    public Result<List<Homework>> lessonHomeworks(@PathVariable Long lessonId) {
        // 教师角色校验课次归属
        checkTeacherLessonAccess(lessonId);
        return Result.success(learningService.getHomeworksByLessonId(lessonId));
    }

    @PostMapping({"/teacher/lessons/{lessonId}/homeworks", "/teacher/lessons/{lessonId}/homework"})
    @RequireRole({"TEACHER", "SUPER_ADMIN", "EDU_ADMIN"})
    public Result<Homework> createLessonHomework(@PathVariable Long lessonId,
                                                  @Valid @RequestBody Homework homework) {
        // 教师角色校验课次归属
        checkTeacherLessonAccess(lessonId);
        // Mass assignment protection: 剥离服务端控制字段（与 createHomework 一致）
        homework.setId(null);
        homework.setCreateTime(null);
        homework.setUpdateTime(null);
        homework.setLessonId(lessonId);
        homework.setTeacherId(CurrentUserHolder.get().getUserId());
        Homework saved = learningService.createHomework(homework);
        parentNotifyService.notifyHomeworkAssigned(saved);
        return Result.success(saved);
    }

    @GetMapping("/teacher/lessons/{lessonId}/learning-records")
    @RequireRole({"TEACHER", "SUPER_ADMIN", "EDU_ADMIN"})
    public Result<List<LearningRecord>> lessonLearningRecords(@PathVariable Long lessonId) {
        // 教师角色校验课次归属
        checkTeacherLessonAccess(lessonId);
        return Result.success(learningService.getRecordsByLessonId(lessonId));
    }

    @PostMapping("/teacher/lessons/{lessonId}/learning-records")
    @RequireRole({"TEACHER", "SUPER_ADMIN", "EDU_ADMIN"})
    public Result<List<LearningRecord>> batchCreateRecords(@PathVariable Long lessonId,
                                                            @Valid @RequestBody List<LearningRecord> records) {
        // 请求体可能为 null（客户端发送 JSON null），先判空防止 size() NPE
        if (records == null || records.isEmpty()) {
            throw new BusinessException(400, "学情记录列表不能为空");
        }
        // Issue 3: 批量大小限制
        if (records.size() > 100) {
            throw new BusinessException(400, "单次批量学情记录不能超过100条");
        }
        // 教师角色校验课次归属，防止向非自己授课的课次写入记录
        LoginUser loginUser = CurrentUserHolder.get();
        ScheduleLesson lesson = scheduleLessonMapper.selectById(lessonId);
        if (lesson == null) {
            throw new BusinessException(404, "课次不存在");
        }
        if ("TEACHER".equals(loginUser.getRoleCode())) {
            if (!loginUser.getUserId().equals(lesson.getTeacherId())) {
                throw new BusinessException(403, "无权操作非自己授课的课次");
            }
        }
        // Issue 2: 校验学员是否在该课次所属班级中（class_student status=1）
        // classId 为 null 时无法校验学员归属，直接拒绝，防止绕过行级隔离向任意学员写记录
        if (lesson.getClassId() == null) {
            throw new BusinessException(400, "该课次未关联班级，无法校验学员归属，不能创建学情记录");
        }
        for (LearningRecord r : records) {
            // 列表里混入 null 元素会让后续 r.getStudentId() 直接 NPE（500），先显式拒绝
            if (r == null) {
                throw new BusinessException(400, "学情记录列表中存在空元素");
            }
            if (r.getStudentId() == null) {
                throw new BusinessException(400, "学情记录中学员ID不能为空");
            }
            Long enrollmentCount = classStudentMapper.selectCount(
                    new LambdaQueryWrapper<ClassStudent>()
                            .eq(ClassStudent::getStudentId, r.getStudentId())
                            .eq(ClassStudent::getClassId, lesson.getClassId())
                            .eq(ClassStudent::getStatus, 1));
            if (enrollmentCount == 0) {
                throw new BusinessException(400, "学员(ID:" + r.getStudentId() + ")未在该课次所属班级中，无法创建学情记录");
            }
        }
        for (LearningRecord r : records) {
            // Mass assignment protection: 剥离服务端控制字段（与 createLessonHomework 一致），
            // 否则教师可伪造 createTime/updateTime 或注入主键
            r.setId(null);
            r.setCreateTime(null);
            r.setUpdateTime(null);
            r.setLessonId(lessonId);
        }
        return Result.success(learningService.batchCreateRecords(records));
    }

    // ---- 家长端 ----

    @GetMapping("/parent/students/{studentId}/archive")
    @RequireRole("PARENT")
    public Result<Map<String, Object>> parentStudentArchive(@PathVariable Long studentId) {
        Long parentUserId = CurrentUserHolder.get().getUserId();
        checkParentBinding(parentUserId, studentId);
        return Result.success(learningService.getStudentArchive(studentId));
    }

    @GetMapping("/parent/learning-records")
    @Deprecated
    @RequireRole("PARENT")
    public Result<List<LearningRecord>> myChildRecords(@RequestParam Long lessonId,
                                                        @RequestParam(defaultValue = "0") Long studentId) {
        return childLearningRecords(lessonId, studentId);
    }

    @GetMapping("/parent/students/{studentId}/learning-records")
    @RequireRole("PARENT")
    public Result<List<LearningRecord>> childLearningRecords(
            @RequestParam(required = false) Long lessonId,
            @PathVariable Long studentId) {
        Long parentUserId = CurrentUserHolder.get().getUserId();
        if (studentId == 0) {
            ParentStudent binding = parentStudentMapper.selectOne(
                    new LambdaQueryWrapper<ParentStudent>().eq(ParentStudent::getParentUserId, parentUserId)
                            .orderByAsc(ParentStudent::getId).last("LIMIT 1"));
            if (binding == null) {
                throw new BusinessException(403, "暂无绑定的学员，请联系教务绑定");
            }
            studentId = binding.getStudentId();
        } else {
            checkParentBinding(parentUserId, studentId);
        }
        if (lessonId != null) {
            checkLessonBelongsToStudent(lessonId, studentId);
            return Result.success(learningService.getRecordsByLessonIdAndStudentId(lessonId, studentId));
        }
        return Result.success(learningService.getRecordsByStudentId(studentId));
    }

    @GetMapping("/parent/homeworks")
    @Deprecated
    @RequireRole("PARENT")
    public Result<List<Homework>> myChildHomeworks(@RequestParam Long lessonId) {
        Long parentUserId = CurrentUserHolder.get().getUserId();
        ParentStudent binding = parentStudentMapper.selectOne(
                new LambdaQueryWrapper<ParentStudent>().eq(ParentStudent::getParentUserId, parentUserId)
                        .orderByAsc(ParentStudent::getId).last("LIMIT 1"));
        if (binding == null) {
            throw new BusinessException(403, "暂无绑定的学员，请联系教务绑定");
        }
        checkLessonBelongsToStudent(lessonId, binding.getStudentId());
        return Result.success(learningService.getHomeworksByLessonId(lessonId));
    }

    @GetMapping("/parent/students/{studentId}/homeworks")
    @RequireRole("PARENT")
    public Result<PageResult<Homework>> childHomeworks(@RequestParam(required = false) Long lessonId,
                                                       @PathVariable Long studentId,
                                                       PageQuery query) {
        Long parentUserId = CurrentUserHolder.get().getUserId();
        checkParentBinding(parentUserId, studentId);
        if (lessonId != null) {
            checkLessonBelongsToStudent(lessonId, studentId);
        }
        com.baomidou.mybatisplus.extension.plugins.pagination.Page<Homework> page =
                learningService.pageForParentStudent(studentId, lessonId,
                        (int) query.getPageNum(), (int) query.getPageSize());
        // 填充该学员的提交状态/内容/附件与批改结果（0未提交/1待批改/2已批改），作业双向闭环展示
        homeworkSubmissionService.fillSubmissionInfo(page.getRecords(), studentId);
        return Result.success(PageResult.of(page));
    }

    /**
     * 家长提交/修改作业（POST /api/parent/homeworks/{id}/submit）。
     * 请求体：{ studentId, content?, attachmentUrls? }
     * 校验：家长-学员绑定、学员在作业对应班级、已批改不可再改；
     * 无记录→插入待批改，待批改→覆盖更新。
     */
    @PostMapping("/parent/homeworks/{id}/submit")
    @RequireRole("PARENT")
    public Result<com.pzhu.eduadmin.modules.learning.entity.HomeworkSubmission> submitHomework(
            @PathVariable Long id, @Valid @RequestBody HomeworkSubmitRequest request) {
        Long parentUserId = CurrentUserHolder.get().getUserId();
        return Result.success(homeworkSubmissionService.submit(id, parentUserId, request));
    }

    @GetMapping("/parent/students/{studentId}/homework-submissions/{submissionId}/attachments/{index}")
    @RequireRole("PARENT")
    public ResponseEntity<Resource> childHomeworkAttachment(@PathVariable Long studentId,
                                                            @PathVariable Long submissionId,
                                                            @PathVariable Integer index) throws IOException {
        Long parentUserId = CurrentUserHolder.get().getUserId();
        checkParentBinding(parentUserId, studentId);
        HomeworkSubmission submission = homeworkSubmissionMapper.selectById(submissionId);
        if (submission == null || !studentId.equals(submission.getStudentId())) {
            throw new BusinessException(403, "该作业提交不属于该学员");
        }
        List<String> urls = parseAttachments(submission.getAttachmentUrls());
        if (index == null || index < 0 || index >= urls.size()) {
            throw new BusinessException(400, "附件下标越界");
        }
        String storedName = FileAssetService.storedNameOf(urls.get(index));
        if (storedName == null) {
            throw new BusinessException(400, "附件路径非法");
        }
        // 附件归属鉴权（IDOR）：即使属于当前学员的提交，也必须确认当前登录人对该文件有读权限
        // （例如提交记录里被塞入了其他家庭上传的文件地址时，这里直接 403，不泄露文件内容）
        if (!fileAssetService.canRead(storedName, CurrentUserHolder.get())) {
            throw new BusinessException(403, "无权访问该附件");
        }
        // resolveForRead 内部会做 32 位 hex 文件名白名单 + 路径逃逸校验
        Path path = fileStorageService.resolveForRead(storedName);
        String contentType = Files.probeContentType(path);
        MediaType mediaType = contentType == null ? MediaType.APPLICATION_OCTET_STREAM : MediaType.parseMediaType(contentType);
        return ResponseEntity.ok()
                .contentType(mediaType)
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline")
                .header("X-Content-Type-Options", "nosniff")
                .body(new FileSystemResource(path));
    }

    private List<String> parseAttachments(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            List<String> urls = objectMapper.readValue(json, new TypeReference<List<String>>() { });
            return urls == null ? List.of() : urls;
        } catch (Exception e) {
            return List.of();
        }
    }

    /**
     * 教师查询某作业全班提交情况（GET /api/teacher/homeworks/{id}/submissions）。
     * 返回班级全部在班学员名单 + 各自提交状态（0未提交/1待批改/2已批改）、内容、附件与批改记录。
     * TEACHER 角色校验作业归属（须为布置教师本人）。
     */
    @GetMapping("/teacher/homeworks/{id}/submissions")
    @RequireRole({"TEACHER", "SUPER_ADMIN", "EDU_ADMIN"})
    public Result<List<Map<String, Object>>> homeworkSubmissions(@PathVariable Long id) {
        checkTeacherHomeworkOwnership(id);
        return Result.success(homeworkSubmissionService.listSubmissionsForTeacher(id));
    }

    /**
     * 教师批改作业（POST /api/teacher/homeworks/{id}/submissions/{studentId}/review）。
     * 请求体：{ score?, teacherComment? }（至少一项）。
     * 更新提交记录为已批改（CAS 防重复批改），随后通知学员绑定家长（异常隔离）。
     */
    @PostMapping("/teacher/homeworks/{id}/submissions/{studentId}/review")
    @RequireRole({"TEACHER", "SUPER_ADMIN", "EDU_ADMIN"})
    public Result<com.pzhu.eduadmin.modules.learning.entity.HomeworkSubmission> reviewHomework(
            @PathVariable Long id, @PathVariable Long studentId,
            @Valid @RequestBody HomeworkReviewRequest request) {
        LoginUser loginUser = CurrentUserHolder.get();
        boolean teacherRole = "TEACHER".equals(loginUser.getRoleCode());
        checkTeacherHomeworkOwnership(id);
        com.pzhu.eduadmin.modules.learning.entity.HomeworkSubmission reviewed =
                homeworkSubmissionService.review(id, studentId, loginUser.getUserId(), teacherRole, request);
        // review 为 @Transactional，返回即 commit；通知失败仅记日志
        parentNotifyService.notifyHomeworkReviewed(reviewed);
        return Result.success(reviewed);
    }

    /**
     * TEACHER 角色校验作业归属：作业存在且为本教师布置（管理角色放行）。
     */
    private void checkTeacherHomeworkOwnership(Long homeworkId) {
        LoginUser loginUser = CurrentUserHolder.get();
        if ("TEACHER".equals(loginUser.getRoleCode())) {
            Homework homework = learningService.getHomeworkById(homeworkId);
            if (homework == null) {
                throw new BusinessException(404, "作业不存在");
            }
            if (!loginUser.getUserId().equals(homework.getTeacherId())) {
                throw new BusinessException(403, "只能查看/批改自己布置的作业");
            }
        }
    }

    /**
     * 校验家长是否与学员存在绑定关系（行级数据隔离）
     */
    private void checkParentBinding(Long parentUserId, Long studentId) {
        Long count = parentStudentMapper.selectCount(
                new LambdaQueryWrapper<ParentStudent>()
                        .eq(ParentStudent::getParentUserId, parentUserId)
                        .eq(ParentStudent::getStudentId, studentId));
        if (count == 0) {
            throw new BusinessException(403, "无权访问该学员数据");
        }
    }

    /**
     * 校验课程节次是否属于学员所在班级，防止家长越权查看非本班作业/学习记录
     */
    private void checkLessonBelongsToStudent(Long lessonId, Long studentId) {
        ScheduleLesson lesson = scheduleLessonMapper.selectById(lessonId);
        if (lesson == null || lesson.getClassId() == null) {
            throw new BusinessException(404, "课程节次不存在");
        }
        Long enrollmentCount = classStudentMapper.selectCount(
                new LambdaQueryWrapper<ClassStudent>()
                        .eq(ClassStudent::getStudentId, studentId)
                        .eq(ClassStudent::getClassId, lesson.getClassId())
                        .eq(ClassStudent::getStatus, 1));
        if (enrollmentCount == 0) {
            throw new BusinessException(403, "无权查看该课程节次的数据，学员未 enrolled 该班级");
        }
    }

    /**
     * 教师角色校验课次归属，防止越权访问非自己授课的课次数据
     */
    private void checkTeacherLessonAccess(Long lessonId) {
        LoginUser loginUser = CurrentUserHolder.get();
        if ("TEACHER".equals(loginUser.getRoleCode())) {
            ScheduleLesson lesson = scheduleLessonMapper.selectById(lessonId);
            if (lesson == null) {
                throw new BusinessException(404, "课次不存在");
            }
            if (!loginUser.getUserId().equals(lesson.getTeacherId())) {
                throw new BusinessException(403, "无权操作非自己授课的课次");
            }
        }
    }
}
