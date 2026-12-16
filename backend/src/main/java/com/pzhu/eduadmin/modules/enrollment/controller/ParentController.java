package com.pzhu.eduadmin.modules.enrollment.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.pzhu.eduadmin.common.PageQuery;
import com.pzhu.eduadmin.common.PageResult;
import com.pzhu.eduadmin.common.Result;
import com.pzhu.eduadmin.modules.course.entity.Course;
import com.pzhu.eduadmin.modules.course.mapper.CourseMapper;
import com.pzhu.eduadmin.modules.enrollment.dto.ContractSignRequest;
import com.pzhu.eduadmin.modules.enrollment.dto.ParentClassVO;
import com.pzhu.eduadmin.modules.enrollment.dto.ParentEnrollmentSnapshotVO;
import com.pzhu.eduadmin.modules.enrollment.entity.Enrollment;
import com.pzhu.eduadmin.modules.enrollment.entity.EnrollmentContract;
import com.pzhu.eduadmin.modules.enrollment.mapper.EnrollmentMapper;
import com.pzhu.eduadmin.modules.enrollment.service.EnrollmentContractService;
import com.pzhu.eduadmin.modules.enrollment.service.EnrollmentService;
import com.pzhu.eduadmin.modules.finance.entity.PaymentRecord;
import com.pzhu.eduadmin.modules.finance.service.FinanceService;
import com.pzhu.eduadmin.modules.finance.service.PricingService;
import com.pzhu.eduadmin.modules.notice.entity.Notice;
import com.pzhu.eduadmin.modules.notice.mapper.NoticeMapper;
import com.pzhu.eduadmin.modules.student.dto.ParentSelfBindRequest;
import com.pzhu.eduadmin.modules.student.entity.ParentStudent;
import com.pzhu.eduadmin.modules.student.entity.Student;
import com.pzhu.eduadmin.modules.student.mapper.ParentStudentMapper;
import com.pzhu.eduadmin.modules.student.mapper.StudentMapper;
import com.pzhu.eduadmin.modules.student.service.StudentService;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.security.CurrentUserHolder;
import com.pzhu.eduadmin.security.LoginUser;
import com.pzhu.eduadmin.security.RateLimitService;
import com.pzhu.eduadmin.security.RequireRole;
import com.pzhu.eduadmin.common.IpUtil;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/parent")
@RequiredArgsConstructor
@RequireRole("PARENT")
public class ParentController {

    private final CourseMapper courseMapper;
    private final EnrollmentService enrollmentService;
    private final EnrollmentMapper enrollmentMapper;
    private final ParentStudentMapper parentStudentMapper;
    private final StudentMapper studentMapper;
    private final NoticeMapper noticeMapper;
    private final FinanceService financeService;
    private final PricingService pricingService;
    private final StudentService studentService;
    private final RateLimitService rateLimitService;
    private final EnrollmentContractService enrollmentContractService;

    @GetMapping("/courses")
    public Result<List<Course>> listCourses() {
        return Result.success(courseMapper.selectList(
                new LambdaQueryWrapper<Course>()
                        .eq(Course::getStatus, 1)));
    }

    /**
     * 家长查看某课程下所有开班（用于在线报名选班）
     * 返回字段：班级名、教师名、起课时间、容量、当前人数、课次摘要
     */
    @GetMapping("/courses/{courseId}/classes")
    public Result<List<ParentClassVO>> listCourseClasses(@PathVariable Long courseId) {
        return Result.success(enrollmentService.listParentCourseClasses(courseId));
    }

    @PostMapping("/enrollments")
    public Result<Enrollment> createEnrollment(
            @Valid @RequestBody Enrollment enrollment,
            @RequestHeader(value = "If-Match", required = false) String snapshotVersion) {
        // 清除客户端不应设置的服务端控制字段
        // 注意：classId 是家长在报名页明确选择的班级，不能清空——
        // EnrollmentServiceImpl.create 依赖 classId 做班级归属/开放/时间冲突校验，
        // FinanceServiceImpl.createPayment 依赖 classId 在缴费后写 ClassStudent 让学员入班。
        // 清空会导致服务端冲突校验被绕过、缴费后学员永不入班（管理端 create 不清 classId，此处应保持一致）。
        enrollment.setId(null);
        enrollment.setAuditorId(null);
        enrollment.setAuditRemark(null);
        enrollment.setHoldExpireTime(null);
        enrollment.setIsDeleted(null);
        enrollment.setCreateTime(null);
        enrollment.setUpdateTime(null);
        if (enrollment.getStudentId() == null) {
            throw new BusinessException(400, "学员ID不能为空");
        }
        if (enrollment.getCourseId() == null) {
            throw new BusinessException(400, "课程ID不能为空");
        }
        Course course = courseMapper.selectById(enrollment.getCourseId());
        if (course == null || course.getStatus() != 1) {
            throw new BusinessException(404, "课程不存在或已下架");
        }
        LoginUser loginUser = CurrentUserHolder.get();
        // Check parent-student binding
        Long bindingCount = parentStudentMapper.selectCount(new LambdaQueryWrapper<ParentStudent>()
                .eq(ParentStudent::getParentUserId, loginUser.getUserId())
                .eq(ParentStudent::getStudentId, enrollment.getStudentId()));
        if (bindingCount == 0) {
            throw new BusinessException(403, "无权为该学员报名");
        }
        enrollment.setParentUserId(loginUser.getUserId());
        enrollment.setStatus(1);
        // 新版 H5 提交它实际展示的快照版本；旧客户端未传版本时，服务端即时创建
        // 一份快照再走同一校验链，保持请求兼容且不允许绕过容量/冲突复核。
        if (snapshotVersion == null || snapshotVersion.isBlank()) {
            snapshotVersion = enrollmentService.getParentEnrollmentSnapshot(
                    loginUser.getUserId(), enrollment.getStudentId()).getVersionToken();
        }
        return Result.success(enrollmentService.createParentEnrollmentFromSnapshot(
                loginUser.getUserId(), enrollment, snapshotVersion));
    }

    @GetMapping("/enrollments")
    public Result<PageResult<Enrollment>> listMyEnrollments(PageQuery query,
            @RequestParam(required = false) Long studentId) {
        LoginUser loginUser = CurrentUserHolder.get();
        return Result.success(PageResult.of(
                enrollmentService.pageByParentUserId(loginUser.getUserId(), studentId,
                        (int) query.getPageNum(), (int) query.getPageSize())));
    }

    /**
     * INC-71：家长撤回自己提交的待审核报名。
     *
     * <p>此前报名一旦提交就只能等教务处理，家长填错课程/选错学员也无法自救；
     * 而这条待审核记录在系统里既占着班级名额，又挡住该学员重新报名同一门课。</p>
     */
    @PutMapping("/enrollments/{id}/withdraw")
    public Result<Enrollment> withdrawEnrollment(@PathVariable Long id) {
        LoginUser loginUser = CurrentUserHolder.get();
        return Result.success(enrollmentService.withdrawEnrollment(id, loginUser.getUserId()));
    }

    @GetMapping("/enrollments/snapshot")
    public Result<ParentEnrollmentSnapshotVO> getEnrollmentSnapshot(@RequestParam Long studentId) {
        Long parentUserId = CurrentUserHolder.get().getUserId();
        return Result.success(enrollmentService.getParentEnrollmentSnapshot(parentUserId, studentId));
    }

    /**
     * 家长自助模拟缴费（仅支持 status=2 待缴费状态的报名）
     * 后端按 enrollment → student → course 拿到价格，构造 PaymentRecord 后走 FinanceService.createPayment
     */
    @PostMapping("/payments")
    public Result<PaymentRecord> mockPayment(@RequestBody Map<String, Long> body) {
        Long enrollmentId = body.get("enrollmentId");
        if (enrollmentId == null) {
            throw new BusinessException(400, "报名ID不能为空");
        }
        Enrollment enrollment = enrollmentMapper.selectById(enrollmentId);
        if (enrollment == null) {
            throw new BusinessException(404, "报名记录不存在");
        }
        LoginUser loginUser = CurrentUserHolder.get();
        // 验证家长与学员的绑定关系
        Long bindingCount = parentStudentMapper.selectCount(
                new LambdaQueryWrapper<ParentStudent>()
                        .eq(ParentStudent::getParentUserId, loginUser.getUserId())
                        .eq(ParentStudent::getStudentId, enrollment.getStudentId()));
        if (bindingCount == 0) {
            throw new BusinessException(403, "无权为该学员缴费");
        }
        if (!Integer.valueOf(2).equals(enrollment.getStatus())) {
            throw new BusinessException(409, "仅待缴费状态的报名可支付");
        }
        // 名额保留已过期则禁止支付，避免占用已释放的名额
        if (enrollment.getHoldExpireTime() != null
                && enrollment.getHoldExpireTime().isBefore(LocalDateTime.now())) {
            throw new BusinessException(409, "名额保留已过期，无法继续支付");
        }
        // 从课程取课时数与价格；必须走逻辑删除过滤，已下架/已删除课程不能继续支付
        Course course = courseMapper.selectById(enrollment.getCourseId());
        if (course == null) {
            throw new BusinessException(404, "关联课程不存在或已下架");
        }
        if (!Integer.valueOf(1).equals(course.getStatus())) {
            throw new BusinessException(409, "课程已下架，无法支付");
        }
        // 课程信息不完整时无法构造支付记录，防止 NPE
        if (course.getTotalLessons() == null || course.getPrice() == null) {
            throw new BusinessException(400, "课程信息不完整，无法支付");
        }
        // 统一计价：家长端未选择套餐/优惠券，按课程总课时生成报价快照
        com.pzhu.eduadmin.modules.finance.dto.PricingQuoteVO quote = pricingService.quote(
                course.getId(), null, null, course.getTotalLessons(), enrollment.getStudentId());
        // 构造 PaymentRecord
        PaymentRecord record = new PaymentRecord();
        record.setEnrollmentId(enrollmentId);
        record.setStudentId(enrollment.getStudentId());
        record.setCourseId(enrollment.getCourseId());
        record.setLessonCount(quote.getTotalLessons());
        record.setAmount(quote.getPayable());
        record.setOriginalAmount(quote.getOriginalAmount());
        record.setDiscountAmount(quote.getPackageDiscount().add(quote.getPromotionDiscount()));
        record.setBonusLessons(quote.getBonusLessons());
        record.setUnitPrice(quote.getUnitPrice());
        record.setPayType(2);  // 2-模拟支付
        // INC-06：一次报名的待缴费只允许成交一笔。用「报名ID」派生固定业务流水号，
        // 双击/连点/网络重试落到 createPayment 的 bizNo 幂等分支（uk_payment_biz_no 兜底），
        // 不会再插出第二笔缴费把课时和营收翻倍。
        record.setBizNo("PARENT-PAY-" + enrollmentId);
        record.setPayTime(LocalDateTime.now());
        record.setOperatorId(loginUser.getUserId());
        record.setOperatorRole("PARENT");
        record.setRemark("家长自助模拟缴费");
        return Result.success(financeService.createPayment(record));
    }

    @GetMapping("/students")
    public Result<List<Student>> listMyStudents() {
        Long parentUserId = CurrentUserHolder.get().getUserId();
        List<ParentStudent> bindings = parentStudentMapper.selectList(
                new LambdaQueryWrapper<ParentStudent>()
                        .eq(ParentStudent::getParentUserId, parentUserId));
        if (bindings.isEmpty()) {
            return Result.success(Collections.emptyList());
        }
        Set<Long> studentIds = bindings.stream()
                .map(ParentStudent::getStudentId).collect(Collectors.toSet());
        return Result.success(studentMapper.selectBatchIds(studentIds));
    }

    /**
     * 家长自助绑定学员。
     *
     * <p>按「学员姓名 + 报名联系电话」精确双校验，唯一命中才允许绑定；
     * 0 条 → 404、多条 → 409，均要求联系教务人工处理。</p>
     *
     * <p>限流理由：0 条/多条 的差异响应等于「该学员是否存在」的探针，
     * 需把枚举成本抬高。注意限流不是安全边界，真正的边界是双要素匹配。</p>
     */
    @PostMapping("/bind-student")
    public Result<Student> bindStudent(@Valid @RequestBody ParentSelfBindRequest body) {
        Long parentUserId = CurrentUserHolder.get().getUserId();
        if (!rateLimitService.tryAcquire("parent-bind:" + parentUserId, 10)) {
            throw new BusinessException(429, "操作过于频繁，请稍后再试");
        }
        return Result.success(studentService.bindParentSelf(parentUserId, body));
    }

    @GetMapping("/notices")
    public Result<PageResult<Notice>> listNotices(PageQuery query) {
        Long parentUserId = CurrentUserHolder.get().getUserId();
        com.baomidou.mybatisplus.extension.plugins.pagination.Page<Notice> page =
                noticeMapper.selectPage(new com.baomidou.mybatisplus.extension.plugins.pagination.Page<>(
                                (int) query.getPageNum(), (int) query.getPageSize()),
                        new LambdaQueryWrapper<Notice>()
                                .in(Notice::getReceiverType, "ALL", "PARENT")
                                .and(w -> w.isNull(Notice::getReceiverId).or().eq(Notice::getReceiverId, parentUserId))
                                .and(w -> w.isNull(Notice::getPublishTime).or().le(Notice::getPublishTime, LocalDateTime.now()))
                                .orderByDesc(Notice::getCreateTime)
                                .orderByDesc(Notice::getId));
        return Result.success(PageResult.of(page));
    }

    @GetMapping("/payments")
    public Result<PageResult<PaymentRecord>> listPayments(PageQuery query,
                                                          @RequestParam(required = false) Long studentId) {
        Long parentUserId = CurrentUserHolder.get().getUserId();
        List<Long> studentIds;
        if (studentId != null) {
            // verify this student belongs to the parent
            long count = parentStudentMapper.selectCount(
                    new LambdaQueryWrapper<ParentStudent>()
                            .eq(ParentStudent::getParentUserId, parentUserId)
                            .eq(ParentStudent::getStudentId, studentId));
            if (count == 0) return Result.success(PageResult.empty());
            studentIds = List.of(studentId);
        } else {
            studentIds = parentStudentMapper.selectList(
                    new LambdaQueryWrapper<ParentStudent>().eq(ParentStudent::getParentUserId, parentUserId))
                    .stream().map(ParentStudent::getStudentId).toList();
        }
        if (studentIds.isEmpty()) return Result.success(PageResult.empty());
        return Result.success(PageResult.of(financeService.pagePaymentsByStudentIds(
                studentIds, (int) query.getPageNum(), (int) query.getPageSize())));
    }

    /** 家长查看自己子女的报名合同/协议（只读，下载走 /api/files 鉴权）。 */
    @GetMapping("/contracts")
    public Result<List<EnrollmentContract>> listContracts(@RequestParam(required = false) Long studentId) {
        Long parentUserId = CurrentUserHolder.get().getUserId();
        return Result.success(enrollmentContractService.listByParent(parentUserId, studentId));
    }

    /** 家长阅读并签署电子合同：记录签署人/时间/IP/版本并生成归档 PDF。 */
    @PostMapping("/contracts/{contractId}/sign")
    public Result<EnrollmentContract> signContract(@PathVariable Long contractId,
                                                   @RequestBody(required = false) ContractSignRequest request,
                                                   HttpServletRequest httpRequest) {
        Long parentUserId = CurrentUserHolder.get().getUserId();
        return Result.success(enrollmentContractService.sign(
                contractId, request, parentUserId,
                IpUtil.getClientIp(httpRequest), httpRequest.getHeader("User-Agent")));
    }
}
