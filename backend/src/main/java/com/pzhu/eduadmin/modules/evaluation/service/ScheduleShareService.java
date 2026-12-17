package com.pzhu.eduadmin.modules.evaluation.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.modules.attendance.service.AttendanceService;
import com.pzhu.eduadmin.modules.evaluation.dto.PublicScheduleItem;
import com.pzhu.eduadmin.modules.evaluation.dto.PublicScheduleShareVO;
import com.pzhu.eduadmin.modules.evaluation.dto.ScheduleShareCreateRequest;
import com.pzhu.eduadmin.modules.evaluation.entity.ScheduleShare;
import com.pzhu.eduadmin.modules.evaluation.mapper.ScheduleShareMapper;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;
import com.pzhu.eduadmin.modules.statistics.service.OperationLogService;
import com.pzhu.eduadmin.modules.student.entity.ParentStudent;
import com.pzhu.eduadmin.modules.student.entity.Student;
import com.pzhu.eduadmin.modules.student.mapper.ParentStudentMapper;
import com.pzhu.eduadmin.modules.student.mapper.StudentMapper;
import com.pzhu.eduadmin.security.RateLimitService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** 课表分享：带有效期的只读链接，免登录访问并脱敏。 */
@Service
@RequiredArgsConstructor
public class ScheduleShareService {

    private static final int MIN_HOURS = 1;
    private static final int MAX_HOURS = 168;
    /** 公网访问限频：每链接+IP 每分钟 30 次 */
    private static final int PUBLIC_LIMIT_PER_MINUTE = 30;

    private final ScheduleShareMapper shareMapper;
    private final ParentStudentMapper parentStudentMapper;
    private final StudentMapper studentMapper;
    private final AttendanceService attendanceService;
    private final RateLimitService rateLimitService;
    private final OperationLogService operationLogService;

    @Transactional(rollbackFor = Exception.class)
    public ScheduleShare create(Long parentUserId, ScheduleShareCreateRequest request) {
        if (request == null || request.getStudentId() == null) {
            throw new BusinessException(400, "学员ID不能为空");
        }
        assertBinding(parentUserId, request.getStudentId());
        int hours = request.getExpireHours() != null ? request.getExpireHours() : 24;
        if (hours < MIN_HOURS || hours > MAX_HOURS) {
            throw new BusinessException(400, "有效期仅支持 1-168 小时");
        }
        ScheduleShare share = new ScheduleShare();
        share.setToken(UUID.randomUUID().toString().replace("-", "")
                + UUID.randomUUID().toString().replace("-", ""));
        share.setParentUserId(parentUserId);
        share.setStudentId(request.getStudentId());
        share.setExpireTime(LocalDateTime.now().plusHours(hours));
        share.setStatus(1);
        share.setViewCount(0);
        shareMapper.insert(share);
        operationLogService.log("课表分享",
                "生成课表分享链接（学员=" + request.getStudentId() + "，有效期=" + hours + "小时）",
                "SCHEDULE_SHARE", share.getId());
        return share;
    }

    public List<ScheduleShare> listMine(Long parentUserId, Long studentId) {
        if (studentId != null) {
            assertBinding(parentUserId, studentId);
        }
        return shareMapper.selectList(new LambdaQueryWrapper<ScheduleShare>()
                .eq(ScheduleShare::getParentUserId, parentUserId)
                .eq(studentId != null, ScheduleShare::getStudentId, studentId)
                .orderByDesc(ScheduleShare::getId));
    }

    @Transactional(rollbackFor = Exception.class)
    public ScheduleShare revoke(Long parentUserId, Long id) {
        ScheduleShare share = shareMapper.selectById(id);
        if (share == null || !Objects.equals(share.getParentUserId(), parentUserId)) {
            throw new BusinessException(404, "分享链接不存在");
        }
        if (!Integer.valueOf(0).equals(share.getStatus())) {
            share.setStatus(0);
            shareMapper.updateById(share);
            operationLogService.log("课表分享", "失效课表分享链接（链接ID=" + id + "）",
                    "SCHEDULE_SHARE", id);
        }
        return share;
    }

    /** 公网只读访问：校验有效期与状态、限频、累加访问次数、返回脱敏课表。 */
    public PublicScheduleShareVO publicView(String token, String clientIp) {
        if (!StringUtils.hasText(token)) {
            throw new BusinessException(400, "分享令牌不能为空");
        }
        String rateKey = "schedule-share:" + token + ":" + clientIp;
        if (!rateLimitService.tryAcquire(rateKey, PUBLIC_LIMIT_PER_MINUTE)) {
            throw new BusinessException(429, "访问过于频繁，请稍后再试");
        }
        ScheduleShare share = shareMapper.selectOne(new LambdaQueryWrapper<ScheduleShare>()
                .eq(ScheduleShare::getToken, token));
        if (share == null) {
            throw new BusinessException(404, "分享链接不存在");
        }
        if (!Integer.valueOf(1).equals(share.getStatus())
                || share.getExpireTime() == null
                || share.getExpireTime().isBefore(LocalDateTime.now())) {
            throw new BusinessException(410, "分享链接已失效");
        }
        // 公开访问前校验学员仍存活且家长绑定关系仍有效，避免解绑/删学员后旧链接继续泄露课表
        Student student = studentMapper.selectById(share.getStudentId());
        Long bindingCount = student == null || share.getStudentId() == null
                ? 0L
                : parentStudentMapper.selectCount(new LambdaQueryWrapper<ParentStudent>()
                        .eq(ParentStudent::getParentUserId, share.getParentUserId())
                        .eq(ParentStudent::getStudentId, share.getStudentId()));
        if (student == null || bindingCount == null || bindingCount == 0) {
            throw new BusinessException(410, "分享链接已失效");
        }
        share.setViewCount((share.getViewCount() != null ? share.getViewCount() : 0) + 1);
        share.setLastViewTime(LocalDateTime.now());
        shareMapper.updateById(share);

        PublicScheduleShareVO vo = new PublicScheduleShareVO();
        vo.setStudentName(maskName(student.getName()));
        vo.setContactPhone(maskPhone(student.getContactPhone()));
        vo.setExpireTime(share.getExpireTime());
        List<ScheduleLesson> lessons = attendanceService.getStudentSchedules(share.getStudentId());
        // INC-44：公开链接只返回白名单字段。原来直接把 ScheduleLesson 实体（含 leaveStatus、
        // teacherId/teacherName、classroomId、考勤待办标记）吐给未登录访客，等于把孩子的请假
        // 记录和内部主键一起公开了。
        List<PublicScheduleItem> items = (lessons == null ? List.<ScheduleLesson>of() : lessons).stream()
                .map(l -> {
                    PublicScheduleItem item = new PublicScheduleItem();
                    item.setLessonDate(l.getLessonDate());
                    item.setStartTime(l.getStartTime());
                    item.setEndTime(l.getEndTime());
                    item.setStatus(l.getStatus());
                    item.setClassName(l.getClassName());
                    item.setCourseName(l.getCourseName());
                    return item;
                })
                // 公开接口限制返回量，避免超长响应
                .limit(200)
                .toList();
        vo.setLessons(items);
        return vo;
    }

    private void assertBinding(Long parentUserId, Long studentId) {
        Long count = parentStudentMapper.selectCount(new LambdaQueryWrapper<ParentStudent>()
                .eq(ParentStudent::getParentUserId, parentUserId)
                .eq(ParentStudent::getStudentId, studentId));
        if (count == null || count == 0) {
            throw new BusinessException(403, "无权访问该学员数据");
        }
    }

    /** 姓名脱敏：保留首字，其余用 * 代替（两字保留首字+*，三字及以上首尾保留）。 */
    static String maskName(String name) {
        if (name == null || name.isBlank()) return "";
        String trimmed = name.trim();
        if (trimmed.length() == 1) return trimmed + "*";
        if (trimmed.length() == 2) return trimmed.charAt(0) + "*";
        return trimmed.charAt(0) + "*".repeat(trimmed.length() - 2) + trimmed.charAt(trimmed.length() - 1);
    }

    /** 手机号脱敏：保留前 3 后 4，中间 *。 */
    static String maskPhone(String phone) {
        if (phone == null || phone.isBlank()) return "";
        String trimmed = phone.trim();
        if (trimmed.length() < 7) return "*".repeat(trimmed.length());
        return trimmed.substring(0, 3) + "****" + trimmed.substring(trimmed.length() - 4);
    }
}
