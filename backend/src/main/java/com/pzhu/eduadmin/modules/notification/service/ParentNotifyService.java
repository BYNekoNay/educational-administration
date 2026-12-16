package com.pzhu.eduadmin.modules.notification.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.pzhu.eduadmin.common.EntityNameResolver;
import com.pzhu.eduadmin.modules.attendance.entity.Attendance;
import com.pzhu.eduadmin.modules.attendance.entity.LeaveRequest;
import com.pzhu.eduadmin.modules.enrollment.entity.Enrollment;
import com.pzhu.eduadmin.modules.finance.entity.LessonAccount;
import com.pzhu.eduadmin.modules.finance.entity.LessonFlow;
import com.pzhu.eduadmin.modules.finance.entity.PaymentRecord;
import com.pzhu.eduadmin.modules.finance.entity.RefundRecord;
import com.pzhu.eduadmin.modules.finance.mapper.LessonAccountMapper;
import com.pzhu.eduadmin.modules.course.mapper.ClassGroupMapper;
import com.pzhu.eduadmin.modules.course.mapper.ClassStudentMapper;
import com.pzhu.eduadmin.modules.exam.entity.ExamSignup;
import com.pzhu.eduadmin.modules.learning.entity.ClassMoment;
import com.pzhu.eduadmin.modules.learning.entity.Homework;
import com.pzhu.eduadmin.modules.learning.entity.HomeworkSubmission;
import com.pzhu.eduadmin.modules.learning.entity.StudentGrowthReport;
import com.pzhu.eduadmin.modules.lead.entity.TrialBooking;
import com.pzhu.eduadmin.modules.student.dto.MakeupVO;
import com.pzhu.eduadmin.modules.student.entity.StudentStatusLog;
import com.pzhu.eduadmin.modules.notification.entity.Notification;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;
import com.pzhu.eduadmin.modules.schedule.entity.Classroom;
import com.pzhu.eduadmin.modules.schedule.mapper.ScheduleLessonMapper;
import com.pzhu.eduadmin.modules.schedule.mapper.ClassroomMapper;
import com.pzhu.eduadmin.modules.student.entity.ParentStudent;
import com.pzhu.eduadmin.modules.student.mapper.ParentStudentMapper;
import com.pzhu.eduadmin.modules.system.service.SysConfigService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * 核心业务事件的家长站内通知聚合入口。
 *
 * <p>设计约定：</p>
 * <ul>
 *   <li><b>事务提交后触发</b>：四个业务动作（考勤扣课时、请假审批、报名审核、退费审核）
 *       的服务方法均为 {@code @Transactional}，本类的调用方是 Controller——服务方法返回时
 *       事务已提交，此处再发通知不会出现"通知先于落库"或"主业务回滚但通知已发出"的错序。</li>
 *   <li><b>异常隔离</b>：所有查询与发送均在 try/catch 内，通知失败只记 {@code log.warn}，
 *       绝不向上抛出，不影响已成功的主业务响应。</li>
 *   <li><b>避免重复发送</b>：逐家长走 {@link NotificationService#sendOnce}（依赖
 *       notification.dedupe_key 唯一键），同一事件（如并发/重放请求）对同一家长只投递一次。</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ParentNotifyService {

    private final NotificationService notificationService;
    private final ParentStudentMapper parentStudentMapper;
    private final ScheduleLessonMapper scheduleLessonMapper;
    private final ClassGroupMapper classGroupMapper;
    private final ClassStudentMapper classStudentMapper;
    private final LessonAccountMapper lessonAccountMapper;
    private final EntityNameResolver nameResolver;
    private final SysConfigService sysConfigService;
    /** A4：排课调整通知需要教室名（构造顺序追加在末尾，兼容既有手工构造的单测）。 */
    private final ClassroomMapper classroomMapper;

    /**
     * INC-116：排课变更需要把「约到这节课的试听家庭」也算进收件人。
     *
     * <p>试听预约通过 {@code trial_booking.schedule_id} 绑到具体课次上，但调课/取消/代课三类变更
     * 通知原来只发给班级在读学员的家长——试听家庭压根不在 {@code class_student} 里。
     * 结果课次被调走或取消后，正式学员收到了通知，专门跑来试听的家庭却按老时间到校，
     * 是转化率最高的一批客户最差的体验。</p>
     *
     * <p>可选注入：单测里不装配该 mapper 时自动退化为「仅班级家长」，不影响既有断言。</p>
     */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.pzhu.eduadmin.modules.lead.mapper.TrialBookingMapper trialBookingMapper;

    // ==================== 1. 考勤提交（扣课时） ====================

    /**
     * 教师提交考勤且实际扣减课时后，通知学员绑定的全部家长。
     * 内容：课程名、考勤状态、本次扣减课时、当前剩余课时。
     * 仅处理扣课时场景（status=1 到课 / 2 迟到）；请假/缺勤不扣课时，由请假审批通知覆盖。
     */
    public void notifyAttendance(Attendance attendance) {
        if (attendance == null || attendance.getStudentId() == null || attendance.getLessonId() == null) {
            return;
        }
        if (attendance.getStatus() == null
                || (attendance.getStatus() != 1 && attendance.getStatus() != 2)) {
            return;
        }
        try {
            List<ScheduleLesson> lessons = scheduleLessonMapper
                    .selectByIdsIncludeDeleted(Collections.singleton(attendance.getLessonId()));
            if (lessons.isEmpty()) {
                log.warn("考勤通知跳过：课次不存在 lessonId={}", attendance.getLessonId());
                return;
            }
            ScheduleLesson lesson = lessons.get(0);
            Long courseId = classGroupMapper.selectCourseIdByIdIncludeDeleted(lesson.getClassId());
            String courseName = courseId != null ? nameResolver.getCourseName(courseId) : "未知课程";
            String statusText = attendance.getStatus() == 1 ? "到课" : "迟到";
            BigDecimal deduct = attendance.getDeductLessons() != null
                    ? attendance.getDeductLessons() : BigDecimal.ZERO;
            String studentName = nameResolver.getStudentName(attendance.getStudentId());
            String remainingText = remainingLessonsText(attendance.getStudentId(), courseId);
            String content = "学员「" + studentName + "」在课程「" + courseName + "」的考勤已记录为「"
                    + statusText + "」，本次扣减 " + plain(deduct) + " 课时，"
                    + "剩余 " + remainingText + "。";
            // INC-104：去重键必须带上「本次扣减 + 当前余额 + 打卡时间」这类会变动的维度。
            // 原键只有 lessonId+studentId+status：同一次考勤被改判后又改回同一状态时，
            // 通知被 sendOnce 静默吞掉——家长看不到「已经又扣了一次」的最新余额，
            // 而扣减本身是真实发生的（回冲再扣）。
            notifyParents(boundParentIds(attendance.getStudentId()), "ATTENDANCE_NOTICE",
                    "考勤与课时提醒", content, attendance.getId(),
                    "ATTEND:" + attendance.getLessonId() + ":" + attendance.getStudentId()
                            + ":" + attendance.getStatus() + ":" + plain(deduct)
                            + ":" + remainingText + ":"
                            + (attendance.getCheckTime() != null ? attendance.getCheckTime() : "NA") + ":");
        } catch (Exception e) {
            log.warn("考勤站内通知发送失败, attendanceId={}, lessonId={}, studentId={}",
                    attendance.getId(), attendance.getLessonId(), attendance.getStudentId(), e);
        }
    }

    /**
     * INC-104：到课/迟到被改判为请假或缺勤、或课次回冲作废时，向家长发送「课时已返还」通知。
     *
     * <p>此前只有「扣课时」方向有通知，返还方向完全静默：家长看到扣了 2 课时，
     * 教师改判缺勤后课时退回，家长端却仍以为已经消耗，续费判断被系统性提前。</p>
     *
     * @param reasonText 返还原因文案（如「考勤改判为缺勤」「调课，原考勤作废」）
     */
    public void notifyAttendanceRefunded(Long studentId, Long lessonId, Long attendanceId,
                                         BigDecimal refundedLessons, String reasonText) {
        if (studentId == null || lessonId == null) {
            return;
        }
        if (refundedLessons == null || refundedLessons.compareTo(BigDecimal.ZERO) <= 0) {
            return; // 原本就没扣课时（如请假改缺勤），无返还事实
        }
        try {
            List<ScheduleLesson> lessons = scheduleLessonMapper
                    .selectByIdsIncludeDeleted(Collections.singleton(lessonId));
            if (lessons.isEmpty()) {
                return;
            }
            ScheduleLesson lesson = lessons.get(0);
            Long courseId = classGroupMapper.selectCourseIdByIdIncludeDeleted(lesson.getClassId());
            String courseName = courseId != null ? nameResolver.getCourseName(courseId) : "未知课程";
            String studentName = nameResolver.getStudentName(studentId);
            String remainingText = remainingLessonsText(studentId, courseId);
            String content = "学员「" + studentName + "」在课程「" + courseName + "」的考勤已变更（"
                    + (reasonText == null || reasonText.isBlank() ? "考勤改判" : reasonText) + "），"
                    + "本次返还 " + plain(refundedLessons) + " 课时，当前剩余 " + remainingText + "。";
            notifyParents(boundParentIds(studentId), "ATTENDANCE_NOTICE",
                    "课时已返还", content, attendanceId != null ? attendanceId : lessonId,
                    "ATTEND_REFUND:" + lessonId + ":" + studentId + ":" + plain(refundedLessons)
                            + ":" + remainingText + ":"
                            + java.time.LocalDateTime.now().withNano(0) + ":");
        } catch (Exception e) {
            log.warn("课时返还通知发送失败, studentId={}, lessonId={}", studentId, lessonId, e);
        }
    }

    // ==================== 2. 请假审批 ====================

    /** 请假审批（通过/驳回）后，通知提交请假的家长本人。内容：审批结果 + 审核备注。 */
    public void notifyLeaveAudit(LeaveRequest leaveRequest) {
        if (leaveRequest == null || leaveRequest.getId() == null) {
            return;
        }
        try {
            boolean approved = Integer.valueOf(2).equals(leaveRequest.getStatus());
            String result = approved ? "已通过" : "已驳回";
            String remark = leaveRequest.getAuditRemark();
            StringBuilder content = new StringBuilder("您提交的请假申请（请假日期 ")
                    .append(leaveRequest.getLessonDate()).append("）审核").append(result);
            if (remark != null && !remark.isBlank()) {
                content.append("，审批备注：").append(remark);
            }
            content.append("。");
            Notification n = new Notification();
            n.setType("LEAVE_AUDIT");
            n.setTitle("请假审批结果");
            n.setContent(content.toString());
            n.setRelatedId(leaveRequest.getId());
            sendToOneParentSafe(leaveRequest.getParentUserId(), n,
                    "LEAVE_AUDIT:" + leaveRequest.getId() + ":" + leaveRequest.getStatus());
        } catch (Exception e) {
            log.warn("请假审批通知发送失败, leaveId={}, status={}",
                    leaveRequest == null ? null : leaveRequest.getId(),
                    leaveRequest == null ? null : leaveRequest.getStatus(), e);
        }
    }

    // ==================== 3. 报名审核 ====================

    /**
     * 报名审核（通过/驳回）后通知对应家长。内容：课程名、审核结果、
     * 通过时提示 24 小时内缴费，驳回时附拒绝原因。
     * 收件人优先取 enrollment.parentUserId（发起报名的家长），为空时回退学员绑定的全部家长。
     */
    public void notifyEnrollmentAudit(Enrollment enrollment) {
        if (enrollment == null || enrollment.getId() == null) {
            return;
        }
        try {
            boolean approved = Integer.valueOf(2).equals(enrollment.getStatus());
            String courseName = nameResolver.getCourseName(enrollment.getCourseId());
            StringBuilder content = new StringBuilder("您报名的课程「").append(courseName)
                    .append("」审核").append(approved ? "已通过" : "未通过");
            if (approved) {
                int holdHours = sysConfigService.getInt("enrollment.hold_hours", 24);
                content.append("，请在 ").append(holdHours).append(" 小时内完成缴费以保留名额");
            } else if (enrollment.getAuditRemark() != null && !enrollment.getAuditRemark().isBlank()) {
                content.append("，原因：").append(enrollment.getAuditRemark());
            }
            content.append("。");
            List<Long> recipients = enrollment.getParentUserId() != null
                    ? List.of(enrollment.getParentUserId())
                    : boundParentIds(enrollment.getStudentId());
            notifyParents(recipients, "ENROLLMENT_AUDIT", "报名审核结果", content.toString(),
                    enrollment.getId(),
                    "ENROLL_AUDIT:" + enrollment.getId() + ":" + enrollment.getStatus() + ":");
        } catch (Exception e) {
            log.warn("报名审核通知发送失败, enrollmentId={}, status={}",
                    enrollment == null ? null : enrollment.getId(),
                    enrollment == null ? null : enrollment.getStatus(), e);
        }
    }

    /** 报名**留位（已审核待缴费）**超时自动失效：明确告知名额已释放，避免家长再次支付时才发现。 */
    public void notifyEnrollmentExpired(Enrollment enrollment) {
        if (enrollment == null || enrollment.getId() == null) {
            return;
        }
        try {
            String courseName = nameResolver.getCourseName(enrollment.getCourseId());
            List<Long> recipients = enrollment.getParentUserId() != null
                    ? List.of(enrollment.getParentUserId())
                    : boundParentIds(enrollment.getStudentId());
            notifyParents(recipients, "ENROLLMENT_EXPIRED", "报名名额已释放",
                    "您报名的课程「" + courseName + "」因超时未缴费，名额已自动释放。如仍需报名，请重新提交申请。",
                    enrollment.getId(), "ENROLL_EXPIRE:" + enrollment.getId() + ":");
        } catch (Exception e) {
            log.warn("报名过期通知发送失败, enrollmentId={}", enrollment.getId(), e);
        }
    }

    /**
     * INC-149：**待审核**报名超时被关闭的家长通知。
     *
     * <p>此前该场景复用 {@link #notifyEnrollmentExpired}，家长收到的文案是「因超时未缴费」，
     * 而他根本没被审核通过、也没有待支付的款项，只会让人误以为自己漏缴了费，
     * 甚至据此去投诉或重复走一遍报名。类型与去重键都独立，避免被未缴费通知吞并。</p>
     */
    public void notifyEnrollmentReviewClosed(Enrollment enrollment, int pendingDays) {
        if (enrollment == null || enrollment.getId() == null) {
            return;
        }
        try {
            String courseName = nameResolver.getCourseName(enrollment.getCourseId());
            List<Long> recipients = enrollment.getParentUserId() != null
                    ? List.of(enrollment.getParentUserId())
                    : boundParentIds(enrollment.getStudentId());
            notifyParents(recipients, "ENROLLMENT_REVIEW_CLOSED", "报名申请已关闭",
                    "您报名的课程「" + courseName + "」教务未在 " + Math.max(1, pendingDays)
                            + " 天内完成审核，本次报名申请已自动关闭，名额已释放。如仍需报名，请重新提交申请。",
                    enrollment.getId(), "ENROLL_REVIEW_CLOSED:" + enrollment.getId() + ":");
        } catch (Exception e) {
            log.warn("报名审核超时通知发送失败, enrollmentId={}", enrollment.getId(), e);
        }
    }

    // ==================== 3b. 报名通过并收款 ====================
    /**
     * 「通过并收款」完成后通知家长。
     *
     * <p>与 {@link #notifyEnrollmentAudit} 的"请在 24 小时内完成缴费"文案严格区分：
     * 本场景款项已入账，再发催缴文案会误导家长。dedupeKey 不含日期，
     * 同一报名只投递一次。</p>
     */
    public void notifyEnrollmentPaid(Enrollment enrollment, PaymentRecord payment) {
        if (enrollment == null || enrollment.getId() == null || payment == null) {
            return;
        }
        try {
            String courseName = nameResolver.getCourseName(enrollment.getCourseId());
            String lessonCount = payment.getLessonCount() != null
                    ? payment.getLessonCount().stripTrailingZeros().toPlainString() : "0";
            String amount = payment.getAmount() != null ? payment.getAmount().toPlainString() : "0";
            String content = "您报名的课程「" + courseName + "」已完成报名与缴费，共 "
                    + lessonCount + " 课时，实付 ¥" + amount + "。";
            List<Long> recipients = enrollment.getParentUserId() != null
                    ? List.of(enrollment.getParentUserId())
                    : boundParentIds(enrollment.getStudentId());
            notifyParents(recipients, "ENROLLMENT_PAID", "报名缴费完成", content,
                    enrollment.getId(), "ENROLL_PAID:" + enrollment.getId() + ":");
        } catch (Exception e) {
            log.warn("报名缴费完成通知发送失败, enrollmentId={}",
                    enrollment == null ? null : enrollment.getId(), e);
        }
    }

    // ==================== 4a. 作业批改 ====================

    /**
     * 教师批改作业后，通知学员绑定的全部家长。内容：得分/等级、教师评语。
     * relatedId = homework_submission.id；dedupeKey 保证同一批改记录只投递一次。
     */
    public void notifyHomeworkReviewed(HomeworkSubmission submission) {
        if (submission == null || submission.getId() == null || submission.getStudentId() == null) {
            return;
        }
        try {
            String studentName = nameResolver.getStudentName(submission.getStudentId());
            StringBuilder content = new StringBuilder("学员「").append(studentName)
                    .append("」的作业已批改");
            if (submission.getScore() != null && !submission.getScore().isBlank()) {
                content.append("，得分/等级：").append(submission.getScore());
            }
            if (submission.getTeacherComment() != null && !submission.getTeacherComment().isBlank()) {
                content.append("，教师评语：").append(submission.getTeacherComment());
            }
            content.append("。");
            notifyParents(boundParentIds(submission.getStudentId()), "HOMEWORK_REVIEWED",
                    "作业批改通知", content.toString(), submission.getId(),
                    "HOMEWORK_REVIEW:" + submission.getId() + ":");
        } catch (Exception e) {
            log.warn("作业批改通知发送失败, submissionId={}", submission == null ? null : submission.getId(), e);
        }
    }

    // ==================== 4a-2. 作业布置（V37 截止时间提醒） ====================

    /**
     * 作业创建/发布且设置了截止时间时，通知该课次所属班级在读学员的全部绑定家长。
     * dedupeKey 以作业 ID 幂等：同一作业的创建、后续编辑、客户端重试都只提醒一次。
     */
    public void notifyHomeworkAssigned(Homework homework) {
        if (homework == null || homework.getId() == null
                || homework.getLessonId() == null || homework.getDeadline() == null) {
            return;
        }
        try {
            ScheduleLesson lesson = scheduleLessonMapper.selectById(homework.getLessonId());
            if (lesson == null || lesson.getClassId() == null) {
                log.warn("作业提醒跳过：课次不存在或未关联班级 lessonId={}", homework.getLessonId());
                return;
            }
            String className = nameResolver.getClassName(lesson.getClassId());
            if (className == null || className.isBlank()) {
                className = "班级";
            }
            String deadlineText = homework.getDeadline()
                    .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));
            String content = "老师发布了「" + className + "」的新作业，截止时间 "
                    + deadlineText + "，请及时完成并提交。";
            notifyParents(boundParentIdsOfClass(lesson.getClassId()), "HOMEWORK_ASSIGNED",
                    "新作业提醒", content, homework.getId(),
                    "HOMEWORK_ASSIGN:" + homework.getId() + ":");
        } catch (Exception e) {
            log.warn("作业布置通知发送失败, homeworkId={}",
                    homework == null ? null : homework.getId(), e);
        }
    }

    // ==================== 4b. 考级发证 ====================

    /**
     * 考级发证后，通知学员绑定的全部家长。内容：考级项目名、证书编号。
     * relatedId = exam_signup.id；dedupeKey 保证同一报名的发证只投递一次（换证不重复打扰）。
     */
    public void notifyExamCertIssued(ExamSignup signup) {
        if (signup == null || signup.getId() == null || signup.getStudentId() == null) {
            return;
        }
        try {
            String studentName = nameResolver.getStudentName(signup.getStudentId());
            String examName = signup.getExamName() != null ? signup.getExamName() : "考级项目";
            // 项目名本身可能已含「考级」（如“钢琴考级”），避免拼成“钢琴考级考级证书”
            String certLabel = examName.contains("考级") ? "证书" : "考级证书";
            StringBuilder content = new StringBuilder("学员「").append(studentName)
                    .append("」的「").append(examName).append("」").append(certLabel).append("已颁发");
            if (signup.getScore() != null) {
                content.append("，成绩：").append(signup.getScore().stripTrailingZeros().toPlainString());
            }
            if (signup.getCertificateNo() != null && !signup.getCertificateNo().isBlank()) {
                content.append("，证书编号：").append(signup.getCertificateNo());
            }
            // INC-143：批量发证默认只生成证书编号、不带电子文件，而家长端下载接口按
            // 「certificateFileUrl 非空」判定，无文件时必然 404。文案必须与真实交付形态一致，
            // 否则家长收到「可下载」的通知点进去却是报错。
            boolean hasFile = signup.getCertificateFileUrl() != null
                    && !signup.getCertificateFileUrl().isBlank();
            if (hasFile) {
                content.append("，可在「考级与证书」中查看或下载电子证书。");
            } else {
                content.append("，证书编号已生成，电子文件待机构上传，"
                        + "上传后即可在「考级与证书」中查看下载。");
            }
            // INC-141：去重键必须带上发证批次（发证时间，缺省退回证书编号），
            // 原键只有 signupId，撤销后重新发证 / 换证补发都命中同一条 dedupe，
            // 家长永远只收到第一次的通知，第二次发证静默无感。
            notifyParents(boundParentIds(signup.getStudentId()), "EXAM_CERT",
                    "考级证书颁发通知", content.toString(), signup.getId(),
                    "EXAM_CERT:" + signup.getId() + ":" + certIssueStamp(signup) + ":");
        } catch (Exception e) {
            log.warn("考级发证通知发送失败, signupId={}", signup == null ? null : signup.getId(), e);
        }
    }

    /** INC-141：发证批次标识。 */
    private String certIssueStamp(ExamSignup signup) {
        if (signup.getCertificateIssuedAt() != null) {
            return signup.getCertificateIssuedAt().toString();
        }
        return signup.getCertificateNo() != null && !signup.getCertificateNo().isBlank()
                ? signup.getCertificateNo() : "NA";
    }

    /**
     * INC-140：撤销发证后通知家长。证书文件已被清空、家长端下载返回 410，
     * 必须让家长知道手上那张电子证书已不再有效，而不是自己发现下载不了。
     */
    public void notifyExamCertRevoked(ExamSignup signup, String reason) {
        if (signup == null || signup.getId() == null || signup.getStudentId() == null) {
            return;
        }
        try {
            String studentName = nameResolver.getStudentName(signup.getStudentId());
            String examName = signup.getExamName() != null ? signup.getExamName() : "考级项目";
            String content = "学员「" + studentName + "」的「" + examName + "」电子证书已被撤销"
                    + (signup.getCertificateNo() != null && !signup.getCertificateNo().isBlank()
                        ? "（编号 " + signup.getCertificateNo() + "）" : "")
                    + "，不再有效，" + (reason != null && !reason.isBlank() ? "原因：" + reason.trim() + "。" : "")
                    + "如有异议请联系教务。";
            notifyParents(boundParentIds(signup.getStudentId()), "EXAM_CERT",
                    "考级证书已撤销", content, signup.getId(),
                    "EXAM_CERT_REVOKE:" + signup.getId() + ":" + certIssueStamp(signup) + ":");
        } catch (Exception e) {
            log.warn("考级撤证通知发送失败, signupId={}", signup.getId(), e);
        }
    }

    // ==================== 4c. 一键续费成功 ====================

    /**
     * 家长一键续费成功后，通知学员绑定的全部家长。
     * 内容：课程、新增课时、当前剩余课时、实付金额、电子收据编号。
     * dedupeKey 以缴费记录 ID 幂等（同一笔续费只投递一次）。
     */
    public void notifyRenewalSuccess(PaymentRecord record, BigDecimal remainingAfter, String courseName) {
        if (record == null || record.getId() == null || record.getStudentId() == null) {
            return;
        }
        try {
            String studentName = nameResolver.getStudentName(record.getStudentId());
            StringBuilder content = new StringBuilder("学员「").append(studentName).append("」的「")
                    .append(courseName != null ? courseName : "课程").append("」续费成功：新增 ")
                    .append(plain(record.getLessonCount() != null ? record.getLessonCount() : BigDecimal.ZERO))
                    .append(" 课时");
            if (remainingAfter != null) {
                content.append("，当前剩余 ").append(plain(remainingAfter)).append(" 课时");
            }
            if (record.getAmount() != null) {
                content.append("，实付 ").append(record.getAmount().stripTrailingZeros().toPlainString()).append(" 元");
            }
            if (record.getReceiptNo() != null) {
                content.append("，电子收据编号 ").append(record.getReceiptNo());
            }
            content.append("。");
            notifyParents(boundParentIds(record.getStudentId()), "RENEWAL_SUCCESS",
                    "续费成功通知", content.toString(), record.getId(),
                    "RENEWAL:" + record.getId() + ":");
        } catch (Exception e) {
            log.warn("续费成功通知发送失败, paymentId={}", record == null ? null : record.getId(), e);
        }
    }

    // ==================== 4d. 学员异动 / 补课安排（V18） ====================

    /**
     * 学员异动（停课/复课/转班）后，通知学员绑定的全部家长。
     * dedupeKey 以异动日志 ID 幂等（同一异动只投递一次）。
     */
    public void notifyStudentLifecycle(StudentStatusLog statusLog) {
        if (statusLog == null || statusLog.getId() == null || statusLog.getStudentId() == null) {
            return;
        }
        try {
            String studentName = nameResolver.getStudentName(statusLog.getStudentId());
            StringBuilder content = new StringBuilder("学员「").append(studentName).append("」的学籍状态有更新：");
            switch (statusLog.getChangeType() == null ? 0 : statusLog.getChangeType()) {
                case 1 -> {
                    content.append("已于 ").append(statusLog.getSuspendStartDate()).append(" 起停课");
                    if (statusLog.getReason() != null && !statusLog.getReason().isBlank()) {
                        content.append("，原因：").append(statusLog.getReason());
                    }
                    content.append("。停课期间不计课时消耗，复课后课时有效期将自动顺延。");
                }
                case 2 -> {
                    content.append("已复课");
                    if (statusLog.getExtendedDays() != null && statusLog.getExtendedDays() > 0) {
                        content.append("，课时有效期已顺延 ").append(statusLog.getExtendedDays()).append(" 天");
                    }
                    if (statusLog.getReason() != null && !statusLog.getReason().isBlank()) {
                        content.append("，备注：").append(statusLog.getReason());
                    }
                }
                case 3 -> {
                    content.append("已由「").append(statusLog.getFromClassName() != null ? statusLog.getFromClassName() : "原班级")
                            .append("」转至「").append(statusLog.getToClassName() != null ? statusLog.getToClassName() : "新班级").append("」");
                    if (statusLog.getReason() != null && !statusLog.getReason().isBlank()) {
                        content.append("，原因：").append(statusLog.getReason());
                    }
                }
                default -> content.append("状态变更");
            }
            content.append("。");
            notifyParents(boundParentIds(statusLog.getStudentId()), "STUDENT_STATUS",
                    "学籍异动通知", content.toString(), statusLog.getId(),
                    "STUDENT_LC:" + statusLog.getId() + ":");
        } catch (Exception e) {
            log.warn("学员异动通知发送失败, statusLogId={}", statusLog == null ? null : statusLog.getId(), e);
        }
    }

    /**
     * 补课安排 / 取消后，通知学员绑定的全部家长。
     * dedupeKey 以补课记录 ID + 动作幂等（同一记录的同一动作只投递一次）。
     */
    public void notifyMakeup(MakeupVO vo, boolean cancelled) {
        if (vo == null || vo.getId() == null || vo.getStudentId() == null) {
            return;
        }
        try {
            String studentName = nameResolver.getStudentName(vo.getStudentId());
            StringBuilder content;
            String type;
            String actionKey;
            if (cancelled) {
                type = "MAKEUP_CANCELLED";
                actionKey = "C";
                content = new StringBuilder("学员「").append(studentName)
                        .append("」的补课预约已取消");
                if (vo.getTargetDate() != null) {
                    content.append("（原定 ").append(vo.getTargetDate())
                            .append(" ").append(vo.getStartTime() != null ? vo.getStartTime().toString() : "")
                            .append("）");
                }
                content.append("，可联系教务重新安排。");
            } else {
                type = "MAKEUP_ARRANGED";
                actionKey = "A";
                content = new StringBuilder("学员「").append(studentName).append("」的补课已安排：")
                        .append(vo.getTargetDate() != null ? vo.getTargetDate().toString() : "")
                        .append(" ")
                        .append(vo.getStartTime() != null ? vo.getStartTime().toString() : "")
                        .append("-").append(vo.getEndTime() != null ? vo.getEndTime().toString() : "");
                if (vo.getClassName() != null) {
                    content.append("，班级：").append(vo.getClassName());
                }
                if (vo.getTeacherName() != null) {
                    content.append("，教师：").append(vo.getTeacherName());
                }
                if (vo.getClassroomName() != null) {
                    content.append("，教室：").append(vo.getClassroomName());
                }
                content.append("。请准时到课。");
            }
            notifyParents(boundParentIds(vo.getStudentId()), type,
                    cancelled ? "补课取消通知" : "补课安排通知", content.toString(), vo.getId(),
                    "MAKEUP:" + vo.getId() + ":" + actionKey + ":");
        } catch (Exception e) {
            log.warn("补课通知发送失败, makeupId={}", vo == null ? null : vo.getId(), e);
        }
    }

    /**
     * 教师完成插班补课后通知家长。
     *
     * <p>与「补课已安排」文案严格区分；dedupeKey 含补课 ID，重复点击/并发重放只投递一次。</p>
     */
    public void notifyMakeupCompleted(MakeupVO vo) {
        if (vo == null || vo.getId() == null || vo.getStudentId() == null) {
            return;
        }
        try {
            String studentName = nameResolver.getStudentName(vo.getStudentId());
            String content = "学员「" + studentName + "」的补课已完成"
                    + (vo.getTargetDate() != null ? "（" + vo.getTargetDate() + "）" : "")
                    + (vo.getClassName() != null ? "，班级：" + vo.getClassName() : "")
                    + "。";
            notifyParents(boundParentIds(vo.getStudentId()), "MAKEUP_COMPLETED",
                    "补课已完成", content, vo.getId(), "MAKEUP_COMPLETED:" + vo.getId() + ":");
        } catch (Exception e) {
            log.warn("补课完成通知发送失败, makeupId={}", vo == null ? null : vo.getId(), e);
        }
    }

    // ==================== 4e. 试听预约（V19，通知提交预约的家长本人） ====================

    /**
     * 试听确认/取消通知：发给提交预约的家长本人（trial_booking.parent_user_id），
     * 管理端代约（parentUserId 为空）不通知。dedupeKey 以预约 ID + 动作幂等。
     */
    public void notifyTrialToUser(Long parentUserId, TrialBooking booking, String action) {
        if (parentUserId == null || booking == null || booking.getId() == null) {
            return;
        }
        try {
            boolean confirmed = "CONFIRMED".equals(action);
            StringBuilder content = new StringBuilder("学员「").append(booking.getStudentName()).append("」的试听预约");
            if (confirmed) {
                content.append("已确认");
                if (booking.getPreferredDate() != null) {
                    content.append("，期望日期 ").append(booking.getPreferredDate());
                }
                content.append("。教务将与您电话联系确认具体上课时间，请留意来电。");
            } else {
                content.append("已取消");
                if (booking.getPreferredDate() != null) {
                    content.append("（原定期望日期 ").append(booking.getPreferredDate()).append("）");
                }
                content.append("。如需试听可重新预约。");
            }
            Notification n = new Notification();
            n.setUserId(parentUserId);
            n.setType(confirmed ? "TRIAL_CONFIRMED" : "TRIAL_CANCELLED");
            n.setTitle(confirmed ? "试听预约已确认" : "试听预约已取消");
            n.setContent(content.toString());
            notificationService.sendOnce(parentUserId, n,
                    "TRIAL:" + booking.getId() + ":" + (confirmed ? "C" : "X") + ":" + parentUserId);
        } catch (Exception e) {
            log.warn("试听通知发送失败, trialId={}", booking == null ? null : booking.getId(), e);
        }
    }

    // ==================== 4f. 课堂瞬间（V21） ====================

    /**
     * 教师发布课堂瞬间后，通知该班级在读学员的全部绑定家长。
     * dedupeKey 以瞬间 ID 幂等：同一瞬间即使客户端重试/重复提交也只投递一次。
     */
    public void notifyClassMoment(ClassMoment moment) {
        if (moment == null || moment.getId() == null || moment.getClassId() == null) {
            return;
        }
        try {
            String className = moment.getClassName() != null && !moment.getClassName().isBlank()
                    ? moment.getClassName() : nameResolver.getClassName(moment.getClassId());
            List<Long> studentIds = classStudentMapper.selectList(
                            new LambdaQueryWrapper<com.pzhu.eduadmin.modules.course.entity.ClassStudent>()
                                    .eq(com.pzhu.eduadmin.modules.course.entity.ClassStudent::getClassId,
                                            moment.getClassId())
                                    .eq(com.pzhu.eduadmin.modules.course.entity.ClassStudent::getStatus, 1))
                    .stream()
                    .map(com.pzhu.eduadmin.modules.course.entity.ClassStudent::getStudentId)
                    .filter(java.util.Objects::nonNull)
                    .distinct()
                    .toList();
            List<Long> parentIds = studentIds.isEmpty() ? List.of()
                    : parentStudentMapper.selectList(new LambdaQueryWrapper<ParentStudent>()
                                    .in(ParentStudent::getStudentId, studentIds))
                            .stream()
                            .map(ParentStudent::getParentUserId)
                            .filter(java.util.Objects::nonNull)
                            .distinct()
                            .toList();
            String excerpt = moment.getContent() != null && moment.getContent().length() > 40
                    ? moment.getContent().substring(0, 40) + "…" : moment.getContent();
            String content = "老师发布了「" + className + "」的新课堂瞬间"
                    + (excerpt != null && !excerpt.isBlank() ? "：" + excerpt : "")
                    + "，可前往「课堂瞬间」查看。";
            notifyParents(parentIds, "CLASS_MOMENT", "新课堂瞬间", content,
                    moment.getId(), "CLASS_MOMENT:" + moment.getId() + ":");
        } catch (Exception e) {
            log.warn("课堂瞬间通知发送失败, momentId={}", moment == null ? null : moment.getId(), e);
        }
    }

    // ==================== 4g. 阶段成长报告发布（V21） ====================

    /**
     * 成长报告发布后通知绑定家长。
     * dedupeKey 含 reportId + version：重算后再次发布可再次提醒，同版本重复发布不重复打扰。
     */
    public void notifyGrowthReportPublished(StudentGrowthReport report) {
        if (report == null || report.getId() == null || report.getStudentId() == null) {
            return;
        }
        try {
            String studentName = nameResolver.getStudentName(report.getStudentId());
            String periodText;
            if (Integer.valueOf(2).equals(report.getPeriodType())) {
                periodText = report.getPeriodStart() + " 至 " + report.getPeriodEnd();
            } else if (report.getPeriodStart() != null) {
                periodText = report.getPeriodStart().getYear() + "年"
                        + report.getPeriodStart().getMonthValue() + "月";
            } else {
                periodText = "本周期";
            }
            String content = "学员「" + studentName + "」的 " + periodText
                    + " 阶段成长报告已发布，可在「成长报告」中查看出勤、课时、考级与作业统计及教师总评。";
            int version = report.getVersion() != null ? report.getVersion() : 1;
            notifyParents(boundParentIds(report.getStudentId()), "GROWTH_REPORT",
                    "成长报告已发布", content, report.getId(),
                    "GROWTH_REPORT:" + report.getId() + ":V" + version + ":");
        } catch (Exception e) {
            log.warn("成长报告发布通知发送失败, reportId={}", report == null ? null : report.getId(), e);
        }
    }

    /** 成长报告周期文案（月度/自定义区间）。 */
    private String growthPeriodText(StudentGrowthReport report) {
        if (Integer.valueOf(2).equals(report.getPeriodType())) {
            return report.getPeriodStart() + " 至 " + report.getPeriodEnd();
        }
        if (report.getPeriodStart() != null) {
            return report.getPeriodStart().getYear() + "年"
                    + report.getPeriodStart().getMonthValue() + "月";
        }
        return "本周期";
    }

    /**
     * INC-135：成长报告被撤回发布时通知家长。
     * 撤回必须是显式动作（见 GrowthReportServiceImpl#revokePublish），
     * 家长看到提示后知道报告暂时不可查，而不是页面静默变空。
     */
    public void notifyGrowthReportRevoked(StudentGrowthReport report, String reason) {
        if (report == null || report.getId() == null || report.getStudentId() == null) {
            return;
        }
        try {
            int version = report.getVersion() != null ? report.getVersion() : 1;
            String content = "学员「" + nameResolver.getStudentName(report.getStudentId()) + "」的 "
                    + growthPeriodText(report) + " 成长报告已被教务撤回，暂时无法查看"
                    + (reason != null && !reason.isBlank() ? "（原因：" + reason.trim() + "）" : "")
                    + "，修订后会重新发布。";
            notifyParents(boundParentIds(report.getStudentId()), "GROWTH_REPORT",
                    "成长报告已撤回", content, report.getId(),
                    "GROWTH_REPORT_REVOKE:" + report.getId() + ":V" + version + ":");
        } catch (Exception e) {
            log.warn("成长报告撤回通知发送失败, reportId={}", report.getId(), e);
        }
    }

    /**
     * INC-136：已发布报告的教师总评被修订后通知家长「内容已更新」。
     * dedupeKey 含 version，同版本重复保存不重复打扰。
     */
    public void notifyGrowthReportUpdated(StudentGrowthReport report) {
        if (report == null || report.getId() == null || report.getStudentId() == null) {
            return;
        }
        try {
            int version = report.getVersion() != null ? report.getVersion() : 1;
            String content = "学员「" + nameResolver.getStudentName(report.getStudentId()) + "」的 "
                    + growthPeriodText(report) + " 成长报告教师总评已更新，可重新查看。";
            notifyParents(boundParentIds(report.getStudentId()), "GROWTH_REPORT",
                    "成长报告已更新", content, report.getId(),
                    "GROWTH_REPORT_UPDATE:" + report.getId() + ":V" + version + ":");
        } catch (Exception e) {
            log.warn("成长报告更新通知发送失败, reportId={}", report.getId(), e);
        }
    }

    // ==================== 4h. 代课教师变更（V22） ====================

    /**
     * 代课安排（单节课指定代课教师 / 教师请假批量代课）后，通知受影响班级在读学员家长。
     * dedupeKey 以新课次 ID + 请假单 ID 幂等：同一次代课重放不重复打扰。
     */
    public void notifySubstitute(ScheduleLesson oldLesson, ScheduleLesson newLesson, Long leaveId) {
        if (oldLesson == null || newLesson == null || newLesson.getId() == null
                || newLesson.getClassId() == null) {
            return;
        }
        try {
            String className = nameResolver.getClassName(newLesson.getClassId());
            String oldTeacherName = nameResolver.getUserDisplayName(oldLesson.getTeacherId());
            String newTeacherName = nameResolver.getUserDisplayName(newLesson.getTeacherId());
            String time = newLesson.getLessonDate() + " "
                    + (newLesson.getStartTime() != null ? newLesson.getStartTime() : "")
                    + "-" + (newLesson.getEndTime() != null ? newLesson.getEndTime() : "");
            // A4：调课申请指定代课教师且携带期望时间时，新课次时间也会变化——
            // 原文案恒为「课程时间不变」会向家长传递错误信息，按是否改期分流。
            boolean timeChanged = !Objects.equals(oldLesson.getLessonDate(), newLesson.getLessonDate())
                    || !Objects.equals(oldLesson.getStartTime(), newLesson.getStartTime());
            String content;
            if (timeChanged) {
                String oldTime = oldLesson.getLessonDate() + " "
                        + (oldLesson.getStartTime() != null ? oldLesson.getStartTime() : "")
                        + "-" + (oldLesson.getEndTime() != null ? oldLesson.getEndTime() : "");
                content = "「" + className + "」" + oldTime + " 的课程已调整为 " + time
                        + "，教师由「" + oldTeacherName + "」变更为「" + newTeacherName
                        + "」，请提醒孩子按时到课。";
            } else {
                content = "「" + className + "」" + time + " 的课程教师由「" + oldTeacherName
                        + "」变更为「" + newTeacherName + "」，课程时间不变，请提醒孩子按时到课。";
            }
            // INC-116：原课次上约了试听的家庭同样要收到教师/时间变更
            Set<Long> recipients = new LinkedHashSet<>(boundParentIdsOfClass(newLesson.getClassId()));
            recipients.addAll(trialParentIdsOfLesson(oldLesson.getId()));
            recipients.addAll(trialParentIdsOfLesson(newLesson.getId()));
            notifyParents(new ArrayList<>(recipients), "LESSON_SUBSTITUTE",
                    "课程教师变更通知", content, newLesson.getId(),
                    "SUBSTITUTE:" + newLesson.getId() + ":L" + (leaveId != null ? leaveId : 0) + ":");
        } catch (Exception e) {
            log.warn("代课教师变更通知发送失败, lessonId={}",
                    newLesson == null ? null : newLesson.getId(), e);
        }
    }

    // ==================== 4. 退费审核 ====================

    /** 退费审核（通过/驳回）后，通知学员绑定的全部家长。内容：退费金额、审核结果、审核备注。 */
    public void notifyRefundAudit(RefundRecord refundRecord) {
        if (refundRecord == null || refundRecord.getId() == null || refundRecord.getStudentId() == null) {
            return;
        }
        try {
            boolean approved = Integer.valueOf(2).equals(refundRecord.getStatus());
            String result = approved ? "已通过" : "已驳回";
            String amount = refundRecord.getAmount() != null
                    ? plain(refundRecord.getAmount()) + " 元" : "0 元";
            StringBuilder content = new StringBuilder("学员的退费申请审核").append(result)
                    .append("，金额：").append(amount);
            if (refundRecord.getAuditRemark() != null && !refundRecord.getAuditRemark().isBlank()) {
                content.append("，审核备注：").append(refundRecord.getAuditRemark());
            }
            content.append("。");
            notifyParents(boundParentIds(refundRecord.getStudentId()), "REFUND_AUDIT",
                    "退费审核结果", content.toString(), refundRecord.getId(),
                    "REFUND_AUDIT:" + refundRecord.getId() + ":" + refundRecord.getStatus() + ":");
        } catch (Exception e) {
            log.warn("退费审核通知发送失败, refundId={}, status={}",
                    refundRecord == null ? null : refundRecord.getId(),
                    refundRecord == null ? null : refundRecord.getStatus(), e);
        }
    }

    // ==================== 4i. 排课变更（A4 / INC-18：增改删与批量排课） ====================

    /** 排课新增后，通知班级在读学员的全部绑定家长。dedupeKey 以课次 ID 幂等。 */
    public void notifyLessonCreated(ScheduleLesson lesson) {
        if (lesson == null || lesson.getId() == null) {
            return;
        }
        try {
            StringBuilder content = new StringBuilder("「").append(safeClassName(lesson.getClassId()))
                    .append("」").append(timeText(lesson)).append(" 新增课次");
            if (lesson.getTeacherId() != null) {
                content.append("，授课教师：").append(nameResolver.getUserDisplayName(lesson.getTeacherId()));
            }
            content.append("，请提醒孩子按时到课。");
            notifyParents(boundParentIdsOfClass(lesson.getClassId()), "LESSON_CREATED",
                    "新课次安排", content.toString(), lesson.getId(),
                    "LESSON_CREATE:" + lesson.getId() + ":");
        } catch (Exception e) {
            log.warn("排课新增家长通知发送失败, lessonId={}",
                    lesson == null ? null : lesson.getId(), e);
        }
    }

    /**
     * 排课要素调整（日期/时间/教室/教师/班级任一变化）后，通知新旧班级全部家长。
     * 内容逐项列出「原值 → 新值」；无要素变化（如仅状态编辑）不发送。
     * dedupeKey 含调整后的全部要素：同状态重试不重复投递，再次编辑会生成新通知。
     */
    public void notifyLessonUpdated(ScheduleLesson before, ScheduleLesson after) {
        if (after == null || after.getId() == null || before == null) {
            return;
        }
        try {
            List<String> changes = new ArrayList<>();
            if (!Objects.equals(before.getLessonDate(), after.getLessonDate())) {
                changes.add("日期 " + before.getLessonDate() + " → " + after.getLessonDate());
            }
            if (!Objects.equals(before.getStartTime(), after.getStartTime())
                    || !Objects.equals(before.getEndTime(), after.getEndTime())) {
                changes.add("时间 " + before.getStartTime() + "-" + before.getEndTime()
                        + " → " + after.getStartTime() + "-" + after.getEndTime());
            }
            if (!Objects.equals(before.getClassroomId(), after.getClassroomId())) {
                changes.add("教室 " + classroomText(before.getClassroomId())
                        + " → " + classroomText(after.getClassroomId()));
            }
            if (!Objects.equals(before.getTeacherId(), after.getTeacherId())) {
                changes.add("教师 " + userText(before.getTeacherId())
                        + " → " + userText(after.getTeacherId()));
            }
            if (!Objects.equals(before.getClassId(), after.getClassId())) {
                changes.add("班级 " + safeClassName(before.getClassId())
                        + " → " + safeClassName(after.getClassId()));
            }
            if (changes.isEmpty()) {
                return;
            }
            String content = "「" + safeClassName(after.getClassId()) + "」" + timeText(after)
                    + " 的课次已调整：" + String.join("；", changes) + "。请留意最新安排。";
            // 换班级场景：新旧班级家长都要收到
            Set<Long> recipients = new LinkedHashSet<>();
            recipients.addAll(boundParentIdsOfClass(before.getClassId()));
            recipients.addAll(boundParentIdsOfClass(after.getClassId()));
            // INC-116：约到原课次的试听家庭同样受本次调整影响，必须一并通知
            recipients.addAll(trialParentIdsOfLesson(before.getId()));
            notifyParents(new ArrayList<>(recipients), "SCHEDULE_CHANGE", "课程调整通知",
                    content, after.getId(),
                    // INC-103：去重键必须覆盖 changes 里判定过的每一个要素。
                    // 原键缺 endTime：把 90 分钟课改成 60 分钟（只动结束时间）时，
                    // changes 判定为「时间变更」要通知，但键与上一次完全相同 → 通知被 sendOnce 吞掉。
                    "LESSON_UPDATE:" + after.getId() + ":" + after.getLessonDate() + ":"
                            + after.getStartTime() + ":" + after.getEndTime() + ":"
                            + after.getTeacherId() + ":"
                            + after.getClassroomId() + ":" + after.getClassId() + ":");
        } catch (Exception e) {
            log.warn("排课调整家长通知发送失败, lessonId={}",
                    after == null ? null : after.getId(), e);
        }
    }

    /** 课次取消（删除）后，通知班级在读学员的全部绑定家长。dedupeKey 以课次 ID 幂等。 */
    public void notifyLessonCancelled(ScheduleLesson lesson) {
        if (lesson == null || lesson.getId() == null) {
            return;
        }
        try {
            String content = "「" + safeClassName(lesson.getClassId()) + "」" + timeText(lesson)
                    + " 的课次已取消，请留意后续安排。";
            // INC-116：被取消课次上的试听家庭也要收到，否则仍会按原时间到校
            Set<Long> recipients = new LinkedHashSet<>(boundParentIdsOfClass(lesson.getClassId()));
            recipients.addAll(trialParentIdsOfLesson(lesson.getId()));
            notifyParents(new ArrayList<>(recipients), "LESSON_CANCELLED",
                    "课次取消通知", content, lesson.getId(),
                    "LESSON_CANCEL:" + lesson.getId() + ":");
        } catch (Exception e) {
            log.warn("课次取消家长通知发送失败, lessonId={}",
                    lesson == null ? null : lesson.getId(), e);
        }
    }

    /**
     * 批量排课完成后，按班级各发一条汇总通知——逐条通知会把家长消息刷屏；
     * dedupeKey 含班级+区间+条数，同批次重试只投递一次。
     */
    public void notifyLessonsBatchCreated(Long classId, java.time.LocalDate from,
                                          java.time.LocalDate to, int count) {
        if (classId == null || from == null || to == null || count <= 0) {
            return;
        }
        try {
            String content = "「" + safeClassName(classId) + "」" + from + " 至 " + to
                    + " 共 " + count + " 节新课次已排入课表，可在「课表」中查看。";
            notifyParents(boundParentIdsOfClass(classId), "LESSON_BATCH",
                    "批量排课通知", content, null,
                    "LESSON_BATCH:" + classId + ":" + from + ":" + to + ":" + count + ":");
        } catch (Exception e) {
            log.warn("批量排课家长通知发送失败, classId={}", classId, e);
        }
    }

    // ==================== 4j. 退班 / 成绩 / 财务结果（A4） ====================

    /**
     * 退班办理完成后，通知学员绑定的全部家长。
     * 内容 = 学员名 + 退班处理结果明细（含生成的退费单数等）；退班每学员仅一次，dedupeKey 以学员 ID 幂等。
     */
    public void notifyStudentWithdrawn(Long studentId, String detail) {
        if (studentId == null) {
            return;
        }
        try {
            String studentName = nameResolver.getStudentName(studentId);
            StringBuilder content = new StringBuilder("学员「").append(studentName).append("」的退班已处理");
            if (detail != null && !detail.isBlank()) {
                content.append("：").append(detail);
            }
            content.append("。");
            notifyParents(boundParentIds(studentId), "STUDENT_WITHDRAW",
                    "退班办理通知", content.toString(), studentId,
                    "WITHDRAW:" + studentId + ":");
        } catch (Exception e) {
            log.warn("退班家长通知发送失败, studentId={}", studentId, e);
        }
    }

    /**
     * 考级成绩录入后，通知学员绑定的全部家长。
     * dedupeKey 含成绩值：同分重试不重复投递，改分后会再次提醒。
     */
    public void notifyExamScore(ExamSignup signup) {
        if (signup == null || signup.getId() == null || signup.getStudentId() == null
                || signup.getScore() == null) {
            return;
        }
        try {
            String studentName = nameResolver.getStudentName(signup.getStudentId());
            String examName = signup.getExamName() != null ? signup.getExamName() : "考级项目";
            String content = "学员「" + studentName + "」的「" + examName + "」成绩已录入："
                    + signup.getScore().stripTrailingZeros().toPlainString()
                    + "，可在「考级与证书」中查看。";
            notifyParents(boundParentIds(signup.getStudentId()), "EXAM_SCORE",
                    "考级成绩录入通知", content, signup.getId(),
                    "EXAM_SCORE:" + signup.getId() + ":" + signup.getScore() + ":");
        } catch (Exception e) {
            log.warn("考级成绩家长通知发送失败, signupId={}",
                    signup == null ? null : signup.getId(), e);
        }
    }

    /** 财务登记缴费（含续费登记）后，通知学员绑定的全部家长。dedupeKey 以缴费记录 ID 幂等。 */
    public void notifyPaymentRecorded(PaymentRecord record) {
        if (record == null || record.getId() == null || record.getStudentId() == null) {
            return;
        }
        try {
            String studentName = nameResolver.getStudentName(record.getStudentId());
            String courseName = record.getCourseId() != null
                    ? nameResolver.getCourseName(record.getCourseId()) : "课程";
            StringBuilder content = new StringBuilder("学员「").append(studentName).append("」的「")
                    .append(courseName).append("」缴费已登记：实付 ¥")
                    .append(record.getAmount() != null ? record.getAmount().stripTrailingZeros().toPlainString() : "0")
                    .append("，新增 ")
                    .append(record.getLessonCount() != null
                            ? record.getLessonCount().stripTrailingZeros().toPlainString() : "0")
                    .append(" 课时");
            if (record.getReceiptNo() != null && !record.getReceiptNo().isBlank()) {
                content.append("，电子收据编号 ").append(record.getReceiptNo());
            }
            content.append("。");
            notifyParents(boundParentIds(record.getStudentId()), "PAYMENT_RECORDED",
                    "缴费登记通知", content.toString(), record.getId(),
                    "PAYMENT_RECORDED:" + record.getId() + ":");
        } catch (Exception e) {
            log.warn("缴费登记家长通知发送失败, paymentId={}",
                    record == null ? null : record.getId(), e);
        }
    }

    /** 缴费作废/冲正后，通知学员绑定的全部家长（款项与课时均已回冲）。dedupeKey 以缴费记录 ID 幂等。 */
    public void notifyPaymentVoided(PaymentRecord record) {
        if (record == null || record.getId() == null || record.getStudentId() == null) {
            return;
        }
        try {
            String studentName = nameResolver.getStudentName(record.getStudentId());
            String courseName = record.getCourseId() != null
                    ? nameResolver.getCourseName(record.getCourseId()) : "课程";
            StringBuilder content = new StringBuilder("学员「").append(studentName).append("」的「")
                    .append(courseName).append("」缴费单（¥")
                    .append(record.getAmount() != null ? record.getAmount().stripTrailingZeros().toPlainString() : "0")
                    .append("）已作废");
            if (record.getVoidReason() != null && !record.getVoidReason().isBlank()) {
                content.append("，原因：").append(record.getVoidReason());
            }
            content.append("，对应课时已回冲。");
            notifyParents(boundParentIds(record.getStudentId()), "PAYMENT_VOIDED",
                    "缴费作废通知", content.toString(), record.getId(),
                    "PAYMENT_VOIDED:" + record.getId() + ":");
        } catch (Exception e) {
            log.warn("缴费作废家长通知发送失败, paymentId={}",
                    record == null ? null : record.getId(), e);
        }
    }

    /** 财务人工调整课时后，通知学员绑定的全部家长（含调整前后余额与原因）。dedupeKey 以流水 ID 幂等。 */
    public void notifyLessonAccountAdjusted(LessonFlow flow) {
        if (flow == null || flow.getId() == null) {
            return;
        }
        try {
            Long studentId = flow.getStudentId();
            LessonAccount account = flow.getAccountId() != null
                    ? lessonAccountMapper.selectById(flow.getAccountId()) : null;
            if (studentId == null && account != null) {
                studentId = account.getStudentId();
            }
            if (studentId == null) {
                log.warn("课时调整通知跳过：无法确定学员 flowId={}", flow.getId());
                return;
            }
            String studentName = nameResolver.getStudentName(studentId);
            String courseName = account != null && account.getCourseId() != null
                    ? nameResolver.getCourseName(account.getCourseId()) : "课程";
            StringBuilder content = new StringBuilder("学员「").append(studentName).append("」的「")
                    .append(courseName).append("」课时账户已由财务调整：");
            if (flow.getChangeAmount() != null) {
                content.append(flow.getChangeAmount().compareTo(BigDecimal.ZERO) >= 0 ? "+" : "")
                        .append(plain(flow.getChangeAmount())).append(" 课时");
            }
            if (flow.getBeforeBalance() != null && flow.getAfterBalance() != null) {
                content.append("，余额 ").append(plain(flow.getBeforeBalance()))
                        .append(" → ").append(plain(flow.getAfterBalance())).append(" 课时");
            }
            if (flow.getRemark() != null && !flow.getRemark().isBlank()) {
                content.append("（原因：").append(flow.getRemark()).append("）");
            }
            content.append("。");
            notifyParents(boundParentIds(studentId), "LESSON_ADJUSTED",
                    "课时调整通知", content.toString(), flow.getId(),
                    "LESSON_ADJ:" + flow.getId() + ":");
        } catch (Exception e) {
            log.warn("课时调整家长通知发送失败, flowId={}",
                    flow == null ? null : flow.getId(), e);
        }
    }

    // ==================== 内部工具 ====================

    /** 班级显示名（班级缺失/未命名时降级为「班级」，不让通知失败）。 */
    private String safeClassName(Long classId) {
        String name = classId != null ? nameResolver.getClassName(classId) : null;
        return (name == null || name.isBlank()) ? "班级" : name;
    }

    /** 课次时间文案：日期 + 起止时刻（缺失字段降级展示，不抛异常）。 */
    private String timeText(ScheduleLesson lesson) {
        return (lesson.getLessonDate() != null ? lesson.getLessonDate().toString() : "?")
                + " " + (lesson.getStartTime() != null ? lesson.getStartTime() : "?")
                + "-" + (lesson.getEndTime() != null ? lesson.getEndTime() : "?");
    }

    /** 教室显示名（查询失败/已删除降级为 id 文案）。 */
    private String classroomText(Long classroomId) {
        if (classroomId == null) {
            return "未知";
        }
        try {
            Classroom classroom = classroomMapper.selectById(classroomId);
            return classroom != null && classroom.getName() != null
                    ? classroom.getName() : ("教室" + classroomId);
        } catch (Exception e) {
            return "教室" + classroomId;
        }
    }

    /** 用户显示名（用户缺失降级为「未知」）。 */
    private String userText(Long userId) {
        if (userId == null) {
            return "未知";
        }
        String name = nameResolver.getUserDisplayName(userId);
        return (name == null || name.isBlank()) ? "未知" : name;
    }

    /** 班级在读学员绑定的全部家长 userId（去重）。 */
    private List<Long> boundParentIdsOfClass(Long classId) {
        if (classId == null) {
            return Collections.emptyList();
        }
        List<Long> studentIds = classStudentMapper.selectList(
                        new LambdaQueryWrapper<com.pzhu.eduadmin.modules.course.entity.ClassStudent>()
                                .eq(com.pzhu.eduadmin.modules.course.entity.ClassStudent::getClassId, classId)
                                .eq(com.pzhu.eduadmin.modules.course.entity.ClassStudent::getStatus, 1))
                .stream()
                .map(com.pzhu.eduadmin.modules.course.entity.ClassStudent::getStudentId)
                .filter(java.util.Objects::nonNull)
                .distinct()
                .toList();
        if (studentIds.isEmpty()) {
            return Collections.emptyList();
        }
        return parentStudentMapper.selectList(new LambdaQueryWrapper<ParentStudent>()
                        .in(ParentStudent::getStudentId, studentIds))
                .stream()
                .map(ParentStudent::getParentUserId)
                .filter(java.util.Objects::nonNull)
                .distinct()
                .toList();
    }

    /**
     * INC-116：约到指定课次的试听家庭 userId（去重）。
     *
     * <p>只取「待确认(0)/已确认(1)」的预约——已取消、已爽约、已到场的家庭不需要再被告知课次变动。</p>
     */
    private List<Long> trialParentIdsOfLesson(Long lessonId) {
        if (lessonId == null || trialBookingMapper == null) {
            return Collections.emptyList();
        }
        try {
            return trialBookingMapper.selectList(
                            new LambdaQueryWrapper<com.pzhu.eduadmin.modules.lead.entity.TrialBooking>()
                                    .eq(com.pzhu.eduadmin.modules.lead.entity.TrialBooking::getScheduleId, lessonId)
                                    .in(com.pzhu.eduadmin.modules.lead.entity.TrialBooking::getStatus,
                                            List.of(0, 1)))
                    .stream()
                    .map(com.pzhu.eduadmin.modules.lead.entity.TrialBooking::getParentUserId)
                    .filter(java.util.Objects::nonNull)
                    .distinct()
                    .toList();
        } catch (Exception e) {
            log.warn("试听得听家庭查询失败, lessonId={}", lessonId, e);
            return Collections.emptyList();
        }
    }

    /** 学员绑定的全部家长 userId（去重）。 */
    private List<Long> boundParentIds(Long studentId) {
        if (studentId == null) {
            return Collections.emptyList();
        }
        return parentStudentMapper.selectList(new LambdaQueryWrapper<ParentStudent>()
                        .eq(ParentStudent::getStudentId, studentId))
                .stream()
                .map(ParentStudent::getParentUserId)
                .filter(java.util.Objects::nonNull)
                .distinct()
                .toList();
    }

    /**
     * 线索转正/报名创建后通知家长（复用现有家长通知通道）。
     * 不要求审核结果，仅告知报名已创建、等待教务审核。
     */
    public void notifyEnrollmentCreated(Enrollment enrollment) {
        if (enrollment == null || enrollment.getStudentId() == null) return;
        try {
            String courseName = enrollment.getCourseId() != null
                    ? nameResolver.getCourseName(enrollment.getCourseId()) : "课程";
            String content = courseName + " 报名已创建，等待教务审核。";
            notifyParents(boundParentIds(enrollment.getStudentId()), "ENROLLMENT",
                    "报名已创建", content, enrollment.getId(),
                    "ENROLLMENT_CREATED:" + enrollment.getId() + ":");
        } catch (Exception e) {
            log.warn("报名创建家长通知失败: enrollmentId={}", enrollment.getId(), e);
        }
    }

    /**
     * INC-96：班级变更任课教师的对外通知。
     * 此前改派只写操作日志，原教师不知道自己课被移走、新教师不知道要接手、家长更无从得知，
     * 而课表页与移动端课表都已变成新教师，形成「系统改了但没人知道」的断链。
     * 教师侧各发一条、家长侧按班发一条汇总（不是每节课一条，避免刷屏）。
     */
    public void notifyClassTeacherChanged(Long classId, Long oldTeacherId, Long newTeacherId,
                                          int changedLessonCount) {
        if (classId == null) {
            return;
        }
        String className = safeClassName(classId);
        String dayKey = java.time.LocalDate.now().toString();
        try {
            if (oldTeacherId != null && !oldTeacherId.equals(newTeacherId)) {
                Notification n = new Notification();
                n.setType("TEACHER_CHANGED");
                n.setTitle("任课教师变更");
                n.setContent("「" + className + "」的任课教师已变更为 " + userText(newTeacherId)
                        + (changedLessonCount > 0 ? "，你名下 " + changedLessonCount + " 节未上课次已一并改派" : "")
                        + "。如有疑问请联系教务。");
                n.setRelatedId(classId);
                notificationService.sendOnce(oldTeacherId, n,
                        "CLASS_TEACHER:" + classId + ":" + dayKey + ":" + oldTeacherId + ":FROM");
            }
            if (newTeacherId != null) {
                Notification n = new Notification();
                n.setType("TEACHER_CHANGED");
                n.setTitle("新增任课安排");
                n.setContent("你已接任「" + className + "」"
                        + (changedLessonCount > 0 ? "，共 " + changedLessonCount + " 节未上课次" : "")
                        + "，请在课表中确认上课时间。");
                n.setRelatedId(classId);
                notificationService.sendOnce(newTeacherId, n,
                        "CLASS_TEACHER:" + classId + ":" + dayKey + ":" + newTeacherId + ":TO");
            }
        } catch (Exception e) {
            log.warn("教师改派通知发送失败: classId={}", classId, e);
        }
        try {
            String content = "「" + className + "」的任课老师已调整为 " + userText(newTeacherId)
                    + (changedLessonCount > 0 ? "，后续 " + changedLessonCount + " 节课均由新老师授课" : "")
                    + "，上课时间不变。";
            notifyParents(boundParentIdsOfClass(classId), "SCHEDULE_CHANGE", "任课教师变更",
                    content, classId, "CLASS_TEACHER_PARENT:" + classId + ":" + dayKey + ":");
        } catch (Exception e) {
            log.warn("教师改派家长通知发送失败: classId={}", classId, e);
        }
    }

    /**
     * INC-81：班级停用（同时取消其未上课程）后通知教师与班级家长。
     * 此前停用只改一个状态位，家长端的课表里课次照样存在，上课前一天还会照常收到上课提醒。
     */
    public void notifyClassDisabled(Long classId, int cancelledLessonCount) {
        if (classId == null) {
            return;
        }
        String className = safeClassName(classId);
        String dayKey = java.time.LocalDate.now().toString();
        try {
            com.pzhu.eduadmin.modules.course.entity.ClassGroup clazz = classGroupMapper.selectById(classId);
            Long teacherId = clazz != null ? clazz.getTeacherId() : null;
            String content = "「" + className + "」已停用"
                    + (cancelledLessonCount > 0 ? "，其 " + cancelledLessonCount + " 节未上课程已一并取消" : "")
                    + "。该班级后续不再排课，剩余课时可在「我的课时」中查看。";
            if (teacherId != null) {
                Notification n = new Notification();
                n.setType("CLASS_DISABLED");
                n.setTitle("班级已停用");
                n.setContent(content);
                n.setRelatedId(classId);
                notificationService.sendOnce(teacherId, n, "CLASS_DISABLED:" + classId + ":" + dayKey + ":TEACHER");
            }
            notifyParents(boundParentIdsOfClass(classId), "CLASS_DISABLED", "班级已停用",
                    content, classId, "CLASS_DISABLED:" + classId + ":" + dayKey + ":P:");
        } catch (Exception e) {
            log.warn("班级停用通知发送失败: classId={}", classId, e);
        }
    }

    /** 逐家长发送（sendOnce 幂等 + 单家长异常隔离），dedupeKey 追加家长 id 保证全局唯一。 */
    private void notifyParents(List<Long> parentUserIds, String type, String title,
                               String content, Long relatedId, String dedupePrefix) {
        if (parentUserIds == null || parentUserIds.isEmpty()) {
            return;
        }
        for (Long parentId : parentUserIds) {
            try {
                Notification n = new Notification();
                n.setType(type);
                n.setTitle(title);
                n.setContent(content);
                n.setRelatedId(relatedId);
                notificationService.sendOnce(parentId, n, dedupePrefix + parentId);
            } catch (Exception e) {
                log.warn("家长站内通知发送失败: parentUserId={}, type={}, relatedId={}",
                        parentId, type, relatedId, e);
            }
        }
    }

    /** 单收件人便捷封装（请假审批场景，收件人即提交请假的家长本人）。 */
    private void sendToOneParentSafe(Long parentUserId, Notification n, String dedupeKey) {
        if (parentUserId == null) {
            log.warn("请假审批通知跳过：请假记录未关联家长 userId, relatedId={}", n.getRelatedId());
            return;
        }
        try {
            notificationService.sendOnce(parentUserId, n, dedupeKey);
        } catch (Exception e) {
            log.warn("家长站内通知发送失败: parentUserId={}, type={}, relatedId={}",
                    parentUserId, n.getType(), n.getRelatedId(), e);
        }
    }

    /** 剩余课时文本：账户缺失/余额为空时降级为「未知」，不让通知失败。 */
    private String remainingLessonsText(Long studentId, Long courseId) {
        if (studentId == null || courseId == null) {
            return "未知";
        }
        LessonAccount account = lessonAccountMapper.selectOne(
                new LambdaQueryWrapper<LessonAccount>()
                        .eq(LessonAccount::getStudentId, studentId)
                        .eq(LessonAccount::getCourseId, courseId));
        if (account == null || account.getRemainingLessons() == null) {
            return "未知";
        }
        return plain(account.getRemainingLessons()) + " 课时";
    }

    /** 去掉多余的小数零（1.00 → 1，0.50 → 0.5），BigDecimal 直接 toString 会带拖尾零。 */
    private String plain(BigDecimal value) {
        return value.stripTrailingZeros().toPlainString();
    }
}
