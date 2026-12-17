package com.pzhu.eduadmin.integration;

import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.modules.attendance.entity.Attendance;
import com.pzhu.eduadmin.modules.attendance.mapper.AttendanceMapper;
import com.pzhu.eduadmin.modules.course.entity.ClassGroup;
import com.pzhu.eduadmin.modules.course.entity.ClassStudent;
import com.pzhu.eduadmin.modules.course.entity.Course;
import com.pzhu.eduadmin.modules.course.service.CourseService;
import com.pzhu.eduadmin.modules.enrollment.dto.ContractSignRequest;
import com.pzhu.eduadmin.modules.enrollment.entity.Enrollment;
import com.pzhu.eduadmin.modules.enrollment.entity.EnrollmentContract;
import com.pzhu.eduadmin.modules.enrollment.mapper.EnrollmentContractMapper;
import com.pzhu.eduadmin.modules.enrollment.service.EnrollmentContractService;
import com.pzhu.eduadmin.modules.evaluation.dto.EvaluableLessonVO;
import com.pzhu.eduadmin.modules.evaluation.dto.EvaluationCreateRequest;
import com.pzhu.eduadmin.modules.evaluation.dto.ScheduleShareCreateRequest;
import com.pzhu.eduadmin.modules.evaluation.dto.TeacherEvaluationSummaryVO;
import com.pzhu.eduadmin.modules.evaluation.entity.LessonEvaluation;
import com.pzhu.eduadmin.modules.evaluation.entity.ScheduleShare;
import com.pzhu.eduadmin.modules.evaluation.mapper.ScheduleShareMapper;
import com.pzhu.eduadmin.modules.evaluation.service.LessonEvaluationService;
import com.pzhu.eduadmin.modules.evaluation.service.ScheduleShareService;
import com.pzhu.eduadmin.modules.schedule.dto.ScheduleTemplateGenerateRequest;
import com.pzhu.eduadmin.modules.schedule.dto.ScheduleTemplateRequest;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleTemplate;
import com.pzhu.eduadmin.modules.schedule.service.ScheduleTemplateService;
import com.pzhu.eduadmin.modules.student.entity.ParentStudent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("集成测试：合同签署/班型容量/排课模板/评价/课表分享")
class NewFeaturesIntegrationTest extends IntegrationTestSupport {

    @Autowired
    private EnrollmentContractService contractService;
    @Autowired
    private EnrollmentContractMapper contractMapper;
    @Autowired
    private CourseService courseService;
    @Autowired
    private ScheduleTemplateService scheduleTemplateService;
    @Autowired
    private LessonEvaluationService evaluationService;
    @Autowired
    private ScheduleShareService scheduleShareService;
    @Autowired
    private ScheduleShareMapper scheduleShareMapper;
    @Autowired
    private AttendanceMapper attendanceMapper;
    @Autowired
    private com.pzhu.eduadmin.modules.evaluation.mapper.LessonEvaluationMapper evaluationMapper;

    // ==================== 1. 电子合同签署 + PDF ====================

    @Test
    @DisplayName("家长签署合同：记录签署人/时间/IP，版本号不采信上报，生成归档 PDF，重复签署幂等")
    void signContract_generatesPdfAndIsIdempotent() throws Exception {
        Long parentUserId = givenParentUser("sign-parent");
        Long studentId = givenStudent("合同学员", "13800001111");
        bind(parentUserId, studentId);
        Course course = givenCourse("钢琴一对一", 10, "1500.00");
        ClassGroup group = givenClassGroup(course.getId(), 1);
        Enrollment enrollment = newEnrollment(studentId, course.getId(), group.getId());
        enrollmentMapper.insert(enrollment);

        EnrollmentContract contract = new EnrollmentContract();
        contract.setEnrollmentId(enrollment.getId());
        contract.setStudentId(studentId);
        contract.setFileName("报名合同.pdf");
        contract.setFileUrl("/api/files/legacy-contract.pdf");
        contract.setStatus(1);
        contract.setContractVersion("v1.0");
        contractMapper.insert(contract);

        ContractSignRequest request = new ContractSignRequest();
        request.setSignerName("张家长");
        request.setContractVersion("v2.0");
        EnrollmentContract signed = contractService.sign(
                contract.getId(), request, parentUserId, "203.0.113.9", "JUnit-Agent");

        assertThat(signed.getStatus()).isEqualTo(2);
        assertThat(signed.getSignerId()).isEqualTo(parentUserId);
        assertThat(signed.getSignerName()).isEqualTo("张家长");
        assertThat(signed.getSignIp()).isEqualTo("203.0.113.9");
        // INC-110 口径变更：版本号不再采信家长上报。
        // 原实现直接把 request.contractVersion 落库，家长（或被劫持的移动端）可以传任意字符串，
        // 事后无法证明他签的是哪一版模板，合同证据链形同虚设。
        // 现在版本只取「教务创建合同时写入的版本」，缺失才回落到系统参数 contract.version。
        // 本用例故意上报 v2.0（合同实际是 v1.0），断言落库仍为 v1.0 —— 即上报被忽略。
        assertThat(signed.getContractVersion()).isEqualTo("v1.0");
        assertThat(signed.getSignedTime()).isNotNull();
        assertThat(signed.getSignedPdfUrl()).startsWith("/api/files/").endsWith(".pdf");

        String storedName = signed.getSignedPdfUrl().substring("/api/files/".length());
        Path pdf = Path.of("target/test-uploads", storedName);
        assertThat(Files.exists(pdf)).isTrue();
        assertThat(Files.size(pdf)).isGreaterThan(1000);

        // 幂等：重复签署返回同一归档地址，不改变签署信息
        EnrollmentContract again = contractService.sign(
                contract.getId(), request, parentUserId, "203.0.113.9", "JUnit-Agent");
        assertThat(again.getSignedPdfUrl()).isEqualTo(signed.getSignedPdfUrl());
        assertThat(again.getSignedTime().withNano(0))
                .isEqualTo(signed.getSignedTime().withNano(0));
    }

    @Test
    @DisplayName("非绑定家长不能签署合同")
    void signContract_rejectsUnboundParent() {
        Long parentUserId = givenParentUser("other-parent");
        Long studentId = givenStudent("合同学员2", "13800002222");
        Course course = givenCourse("古筝", 8, "1200.00");
        ClassGroup group = givenClassGroup(course.getId(), 8);
        Enrollment enrollment = newEnrollment(studentId, course.getId(), group.getId());
        enrollmentMapper.insert(enrollment);
        EnrollmentContract contract = new EnrollmentContract();
        contract.setEnrollmentId(enrollment.getId());
        contract.setStudentId(studentId);
        contract.setFileUrl("/api/files/x.pdf");
        contract.setFileName("合同.pdf");
        contract.setStatus(1);
        contractMapper.insert(contract);

        assertThatThrownBy(() -> contractService.sign(
                contract.getId(), new ContractSignRequest(), parentUserId, "127.0.0.1", "JUnit"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("无权签署");
    }

    // ==================== 2. 班型容量 ====================

    @Test
    @DisplayName("1对1班型容量固定为1：第2名学员入班与转入均被拦截")
    void oneToOneClass_rejectsSecondStudentOnAddAndTransfer() {
        Course course = givenCourse("一对一课程", 10, "2000.00");
        ClassGroup oneToOne = new ClassGroup();
        oneToOne.setCourseId(course.getId());
        oneToOne.setClassName("1对1班");
        oneToOne.setTeacherId(TEACHER_ID);
        oneToOne.setClassType(1);
        oneToOne.setMaxStudentCount(15);
        oneToOne.setStartDate(LocalDate.now());
        oneToOne.setStatus(1);
        ClassGroup created = courseService.createClassGroup(oneToOne);
        assertThat(created.getMaxStudentCount()).isEqualTo(1);

        Long first = givenStudent("1对1学员A");
        Long second = givenStudent("1对1学员B");
        Enrollment firstEnrollment = newEnrollment(first, course.getId(), created.getId());
        firstEnrollment.setStatus(3);
        enrollmentMapper.insert(firstEnrollment);
        Enrollment secondEnrollment = newEnrollment(second, course.getId(), created.getId());
        secondEnrollment.setStatus(3);
        enrollmentMapper.insert(secondEnrollment);
        ClassStudent okRow = new ClassStudent();
        okRow.setClassId(created.getId());
        okRow.setStudentId(first);
        okRow.setStatus(1);
        courseService.addStudentToClass(okRow);

        ClassStudent secondRow = new ClassStudent();
        secondRow.setClassId(created.getId());
        secondRow.setStudentId(second);
        secondRow.setStatus(1);
        assertThatThrownBy(() -> courseService.addStudentToClass(secondRow))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("1对1");

        // 转班：另一名学员从别的班转入已满的1对1班，同样被拦截
        ClassGroup source = givenClassGroup(course.getId(), 10);
        givenClassStudent(source.getId(), second, 1);
        assertThatThrownBy(() -> studentService.transferStudent(second, created.getId(), source.getId()))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("1对1");
    }

    @Test
    @DisplayName("已有2名在班学员的班级改为1对1班型被拒绝")
    void changeToOneToOne_rejectedWhenMoreThanOneActiveStudent() {
        Course course = givenCourse("一对一改造", 10, "1000.00");
        ClassGroup group = givenClassGroup(course.getId(), 10);
        givenClassStudent(group.getId(), givenStudent("学员A"), 1);
        givenClassStudent(group.getId(), givenStudent("学员B"), 1);

        ClassGroup patch = new ClassGroup();
        patch.setId(group.getId());
        patch.setClassType(1);
        assertThatThrownBy(() -> courseService.updateClassGroup(patch))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("1对1");
    }

    // ==================== 3. 排课模板 ====================

    @Test
    @DisplayName("模板按周批量生成课次，重复生成给出具体冲突原因")
    void scheduleTemplate_generatesLessonsAndReportsConflicts() {
        Long teacherId = createTeacher("template-teacher");
        Course course = givenCourse("小组课", 20, "3000.00");
        ClassGroup group = givenClassGroup(course.getId(), 6);
        group.setTeacherId(teacherId);
        classGroupMapper.updateById(group);
        Long classroomId = createClassroom();

        // 选一个未来日期，按其星期配置固定节次
        LocalDate date = LocalDate.now().plusDays(1);
        ScheduleTemplateRequest request = new ScheduleTemplateRequest();
        request.setTemplateName("周三晚固定课");
        request.setClassId(group.getId());
        ScheduleTemplateRequest.Item item = new ScheduleTemplateRequest.Item();
        item.setWeekday(date.getDayOfWeek().getValue());
        item.setStartTime(LocalTime.of(18, 0));
        item.setEndTime(LocalTime.of(19, 0));
        item.setTeacherId(teacherId);
        item.setClassroomId(classroomId);
        ScheduleTemplate template = scheduleTemplateService.create(requestWith(request, item));

        ScheduleTemplateGenerateRequest generate = new ScheduleTemplateGenerateRequest();
        generate.setStartDate(date);
        generate.setEndDate(date);
        ScheduleTemplateGenerateRequest.GenerateResult first = scheduleTemplateService.generate(template.getId(), generate);
        assertThat(first.getCreated()).as(first.getConflicts().toString()).isEqualTo(1);
        assertThat(first.getSkipped()).isZero();

        ScheduleTemplateGenerateRequest.GenerateResult second = scheduleTemplateService.generate(template.getId(), generate);
        assertThat(second.getCreated()).isZero();
        assertThat(second.getSkipped()).isEqualTo(1);
        assertThat(second.getConflicts()).hasSize(1);
        assertThat(second.getConflicts().get(0).getReason()).contains("排课冲突");
        assertThat(second.getConflicts().get(0).getDate()).isEqualTo(date);

        // 停用后禁止生成
        scheduleTemplateService.setStatus(template.getId(), 0);
        assertThatThrownBy(() -> scheduleTemplateService.generate(template.getId(), generate))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("停用");
    }

    @Test
    @DisplayName("V51：排课模板连堂数超出 1-8 被拒绝")
    void scheduleTemplateRejectsInvalidPeriodCount() {
        Long teacherId = createTeacher("template-period-teacher");
        Course course = givenCourse("小组课2", 20, "3000.00");
        ClassGroup group = givenClassGroup(course.getId(), 6);
        group.setTeacherId(teacherId);
        classGroupMapper.updateById(group);
        Long classroomId = createClassroom();

        ScheduleTemplateRequest request = new ScheduleTemplateRequest();
        request.setTemplateName("非法连堂模板");
        request.setClassId(group.getId());
        ScheduleTemplateRequest.Item item = new ScheduleTemplateRequest.Item();
        item.setWeekday(1);
        item.setStartTime(LocalTime.of(18, 0));
        item.setEndTime(LocalTime.of(19, 0));
        item.setTeacherId(teacherId);
        item.setClassroomId(classroomId);
        item.setPeriodCount(0);

        assertThatThrownBy(() -> scheduleTemplateService.create(requestWith(request, item)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("连堂数仅支持 1-8");
        item.setPeriodCount(9);
        assertThatThrownBy(() -> scheduleTemplateService.create(requestWith(request, item)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("连堂数仅支持 1-8");
    }

    private ScheduleTemplateRequest requestWith(ScheduleTemplateRequest base, ScheduleTemplateRequest.Item item) {
        base.setItems(List.of(item));
        return base;
    }

    // ==================== 4. 家长评价 ====================

    @Test
    @DisplayName("家长评价已结课课次：落库、重复拦截、管理端回复、教师汇总")
    void evaluation_createReplyAndTeacherSummary() {
        Long parentUserId = givenParentUser("eval-parent");
        Long studentId = givenStudent("评价学员");
        bind(parentUserId, studentId);
        Long teacherId = createTeacher("eval-teacher");
        Course course = givenCourse("声乐课", 12, "2400.00");
        ClassGroup group = givenClassGroup(course.getId(), 6);
        group.setTeacherId(teacherId);
        classGroupMapper.updateById(group);
        givenClassStudent(group.getId(), studentId, 1);
        ClassStudent membership = classStudentsOf(group.getId(), studentId).get(0);
        membership.setJoinTime(LocalDateTime.now().minusDays(10));
        classStudentMapper.updateById(membership);

        ScheduleLesson lesson = new ScheduleLesson();
        lesson.setClassId(group.getId());
        lesson.setTeacherId(teacherId);
        lesson.setClassroomId(1L);
        lesson.setLessonDate(LocalDate.now().minusDays(1));
        lesson.setStartTime(LocalTime.of(10, 0));
        lesson.setEndTime(LocalTime.of(11, 0));
        lesson.setStatus(2);
        scheduleLessonMapper.insert(lesson);

        // 新口径：仅实际到课（到课/迟到）可评价，家长评价前需有对应考勤记录
        Attendance attendance = new Attendance();
        attendance.setLessonId(lesson.getId());
        attendance.setStudentId(studentId);
        attendance.setStatus(1);
        attendance.setDeductLessons(java.math.BigDecimal.ONE);
        attendance.setRequiredLessons(java.math.BigDecimal.ONE);
        attendance.setArrearLessons(java.math.BigDecimal.ZERO);
        attendance.setCheckTime(LocalDateTime.now());
        attendanceMapper.insert(attendance);

        // V50：缺勤/未点名的已结课课次不能出现在可评价列表（与 create 考勤守卫同口径）
        ScheduleLesson absentLesson = new ScheduleLesson();
        absentLesson.setClassId(group.getId());
        absentLesson.setTeacherId(teacherId);
        absentLesson.setClassroomId(1L);
        absentLesson.setLessonDate(LocalDate.now().minusDays(2));
        absentLesson.setStartTime(LocalTime.of(10, 0));
        absentLesson.setEndTime(LocalTime.of(11, 0));
        absentLesson.setStatus(2);
        scheduleLessonMapper.insert(absentLesson);
        Attendance absentAttendance = new Attendance();
        absentAttendance.setLessonId(absentLesson.getId());
        absentAttendance.setStudentId(studentId);
        absentAttendance.setStatus(3);
        absentAttendance.setDeductLessons(java.math.BigDecimal.ZERO);
        absentAttendance.setRequiredLessons(java.math.BigDecimal.ONE);
        absentAttendance.setArrearLessons(java.math.BigDecimal.ZERO);
        attendanceMapper.insert(absentAttendance);

        ScheduleLesson uncheckedLesson = new ScheduleLesson();
        uncheckedLesson.setClassId(group.getId());
        uncheckedLesson.setTeacherId(teacherId);
        uncheckedLesson.setClassroomId(1L);
        uncheckedLesson.setLessonDate(LocalDate.now().minusDays(3));
        uncheckedLesson.setStartTime(LocalTime.of(10, 0));
        uncheckedLesson.setEndTime(LocalTime.of(11, 0));
        uncheckedLesson.setStatus(2);
        scheduleLessonMapper.insert(uncheckedLesson);

        // 可评价列表只返回实际到课（到课/迟到）的课次
        List<EvaluableLessonVO> evaluable = evaluationService.evaluableLessons(parentUserId, studentId);
        assertThat(evaluable).anyMatch(v -> v.getLessonId().equals(lesson.getId()));
        assertThat(evaluable).noneMatch(v -> v.getLessonId().equals(absentLesson.getId()));
        assertThat(evaluable).noneMatch(v -> v.getLessonId().equals(uncheckedLesson.getId()));

        EvaluationCreateRequest request = new EvaluationCreateRequest();
        request.setEvaluationType(1);
        request.setStudentId(studentId);
        request.setLessonId(lesson.getId());
        request.setRating(5);
        request.setContent("老师很有耐心，孩子很喜欢");
        LessonEvaluation evaluation = evaluationService.create(parentUserId, request);
        assertThat(evaluation.getId()).isNotNull();
        assertThat(evaluation.getCourseId()).isEqualTo(course.getId());
        assertThat(evaluation.getTeacherId()).isEqualTo(teacherId);
        assertThat(evaluation.getStatus()).isEqualTo(1);

        // 重复评价被拦截
        assertThatThrownBy(() -> evaluationService.create(parentUserId, request))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("已评价");

        // 管理员隐藏后，家长 updateMine 应被 409 拦截
        LessonEvaluation hidden = new LessonEvaluation();
        hidden.setId(evaluation.getId());
        hidden.setStatus(0);
        evaluationMapper.updateById(hidden);
        assertThatThrownBy(() -> evaluationService.updateMine(parentUserId, evaluation.getId(), request))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("隐藏");
        // 恢复展示状态，继续验证管理端回复
        LessonEvaluation restore = new LessonEvaluation();
        restore.setId(evaluation.getId());
        restore.setStatus(1);
        evaluationMapper.updateById(restore);
        evaluation.setStatus(1);
        // 管理端回复
        loginAs("EDU_ADMIN");
        LessonEvaluation replied = evaluationService.reply(evaluation.getId(), "感谢反馈，我们会继续努力", AUDITOR_ID);
        assertThat(replied.getReply()).contains("感谢反馈");
        assertThat(replied.getReplyTime()).isNotNull();

        // 教师端汇总
        TeacherEvaluationSummaryVO summary = evaluationService.teacherSummary(teacherId);
        assertThat(summary.getTotal()).isEqualTo(1);
        assertThat(summary.getAverageRating()).isEqualTo(5.0);
        assertThat(summary.getDistribution().get(5)).isEqualTo(1);
        assertThat(summary.getLatest()).hasSize(1);
    }

    // ==================== 5. 课表分享 ====================

    @Test
    @DisplayName("分享链接脱敏访问、可失效；过期链接拒绝访问")
    void scheduleShare_masksPiiAndCanBeRevoked() {
        Long parentUserId = givenParentUser("share-parent");
        Long studentId = givenStudent("张三丰", "13812345678");
        bind(parentUserId, studentId);

        ScheduleShareCreateRequest request = new ScheduleShareCreateRequest();
        request.setStudentId(studentId);
        request.setExpireHours(2);
        ScheduleShare share = scheduleShareService.create(parentUserId, request);
        assertThat(share.getToken()).hasSize(64);
        assertThat(share.getExpireTime()).isAfter(LocalDateTime.now());

        var view = scheduleShareService.publicView(share.getToken(), "198.51.100.7");
        assertThat(view.getStudentName()).isEqualTo("张*丰");
        assertThat(view.getContactPhone()).isEqualTo("138****5678");
        assertThat(view.getExpireTime()).isNotNull();

        // 访问次数累加
        ScheduleShare refreshed = scheduleShareMapper.selectById(share.getId());
        assertThat(refreshed.getViewCount()).isEqualTo(1);

        // 家长主动失效
        scheduleShareService.revoke(parentUserId, share.getId());
        assertThatThrownBy(() -> scheduleShareService.publicView(share.getToken(), "198.51.100.7"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("已失效");

        // 过期链接
        ScheduleShareCreateRequest expiredReq = new ScheduleShareCreateRequest();
        expiredReq.setStudentId(studentId);
        expiredReq.setExpireHours(1);
        ScheduleShare expired = scheduleShareService.create(parentUserId, expiredReq);
        expired.setExpireTime(LocalDateTime.now().minusMinutes(1));
        scheduleShareMapper.updateById(expired);
        assertThatThrownBy(() -> scheduleShareService.publicView(expired.getToken(), "198.51.100.8"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("已失效");
    }

    // ==================== 辅助 ====================

    private void bind(Long parentUserId, Long studentId) {
        ParentStudent binding = new ParentStudent();
        binding.setParentUserId(parentUserId);
        binding.setStudentId(studentId);
        binding.setRelation("家长");
        parentStudentMapper.insert(binding);
    }

    private Long createTeacher(String username) {
        com.pzhu.eduadmin.modules.user.entity.User user = new com.pzhu.eduadmin.modules.user.entity.User();
        user.setUsername(username);
        user.setPassword("test-placeholder");
        user.setRealName("评价教师");
        user.setRoleCode("TEACHER");
        user.setStatus(1);
        userMapper.insert(user);
        return user.getId();
    }

    private Long createClassroom() {
        jdbcTemplate.update("INSERT INTO classroom (name, capacity, status) VALUES ('集成测试教室', 30, 1)");
        return jdbcTemplate.queryForObject("SELECT MAX(id) FROM classroom", Long.class);
    }
}
