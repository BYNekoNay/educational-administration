package com.pzhu.eduadmin.modules.statistics.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.pzhu.eduadmin.modules.attendance.entity.Attendance;
import com.pzhu.eduadmin.modules.attendance.mapper.AttendanceMapper;
import com.pzhu.eduadmin.modules.course.entity.ClassStudent;
import com.pzhu.eduadmin.modules.course.mapper.ClassStudentMapper;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;
import com.pzhu.eduadmin.modules.schedule.mapper.ScheduleLessonMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 到课率公共计算器（增量审计 A2，消化 INC-50，管理端看板与教师端概览共用）。
 *
 * <p><b>口径（已确认）：分母 = 应到人次 = 已开始的有效课次 × 该课次班级在读学员数。</b></p>
 * <ul>
 *   <li>有效课次：status in (1,2)（排除已取消/已调课），且<b>已开始</b>——
 *       日期早于今天，或今天且开始时刻已过；区间内尚未开始的课次不计入分母，
 *       避免月中看板被未来课次拉低。</li>
 *   <li>分子：这些课次上「在班学员」的到课(1)/迟到(2)考勤人次。
 *       插班补课生不在目标班名册中，不计入分子（INC-43：补课到课不再虚高到课率）；
 *       漏点名的课次有分母无分子，到课率如实下降（旧口径分母=已录考勤行数，
 *       没点名的课次根本不进分母，漏点名反而虚高）。</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class AttendanceRateCalculator {

    private final ScheduleLessonMapper scheduleLessonMapper;
    private final ClassStudentMapper classStudentMapper;
    private final AttendanceMapper attendanceMapper;

    /** 到课率统计结果。 */
    public record RateStat(long attended, long expected) {

        /** 0~1 小数（百分位四舍五入），与教师端既有 0.67 展示口径一致。 */
        public double rateFraction() {
            return expected > 0
                    ? Math.round((double) attended / expected * 100.0) / 100.0
                    : 0.0;
        }

        /** 0~100 百分数（1 位小数），与管理端看板 attendanceRate 展示口径一致。 */
        public BigDecimal ratePercent() {
            return expected > 0
                    ? BigDecimal.valueOf(attended).multiply(BigDecimal.valueOf(100))
                            .divide(BigDecimal.valueOf(expected), 1, RoundingMode.HALF_UP)
                    : BigDecimal.ZERO;
        }
    }

    /**
     * 计算区间到课率。
     *
     * @param start      区间起（含），null 表示不限（教师端全历史口径）
     * @param end        区间止（含），null 表示不限
     * @param teacherId  仅统计该教师课次；null 统计全部课次（管理端看板）
     */
    public RateStat calculate(LocalDate start, LocalDate end, Long teacherId) {
        LocalDate today = LocalDate.now();
        LocalTime nowTime = LocalTime.now();

        LambdaQueryWrapper<ScheduleLesson> lessonWrapper = new LambdaQueryWrapper<ScheduleLesson>()
                .in(ScheduleLesson::getStatus, 1, 2)
                .select(ScheduleLesson::getId, ScheduleLesson::getClassId);
        if (start != null) {
            lessonWrapper.ge(ScheduleLesson::getLessonDate, start);
        }
        if (end != null) {
            lessonWrapper.le(ScheduleLesson::getLessonDate, end);
        }
        if (teacherId != null) {
            lessonWrapper.eq(ScheduleLesson::getTeacherId, teacherId);
        }
        // 已开始：早于今天；或今天且开始时刻已过（无开始时刻的遗留课次按日期粒度视为已开始）
        lessonWrapper.and(w -> w.lt(ScheduleLesson::getLessonDate, today)
                .or(x -> x.eq(ScheduleLesson::getLessonDate, today)
                        .and(y -> y.isNull(ScheduleLesson::getStartTime)
                                .or()
                                .le(ScheduleLesson::getStartTime, nowTime))));
        List<ScheduleLesson> lessons = scheduleLessonMapper.selectList(lessonWrapper);
        if (lessons == null || lessons.isEmpty()) {
            return new RateStat(0, 0);
        }

        // 课次 → 班级；收集班级集合
        Map<Long, Long> classByLesson = new HashMap<>();
        Set<Long> classIds = new HashSet<>();
        for (ScheduleLesson lesson : lessons) {
            if (lesson.getId() != null && lesson.getClassId() != null) {
                classByLesson.put(lesson.getId(), lesson.getClassId());
                classIds.add(lesson.getClassId());
            }
        }
        // 班级 → 在读学员名册（status=1）
        Map<Long, Set<Long>> rosterByClass = new HashMap<>();
        if (!classIds.isEmpty()) {
            classStudentMapper.selectList(new LambdaQueryWrapper<ClassStudent>()
                            .in(ClassStudent::getClassId, classIds)
                            .eq(ClassStudent::getStatus, 1))
                    .forEach(cs -> {
                        if (cs.getClassId() != null && cs.getStudentId() != null) {
                            rosterByClass.computeIfAbsent(cs.getClassId(), k -> new HashSet<>())
                                    .add(cs.getStudentId());
                        }
                    });
        }

        // 应到人次 = Σ 每个已开始有效课次的在读学员数
        long expected = 0;
        for (ScheduleLesson lesson : lessons) {
            Set<Long> roster = lesson.getClassId() != null
                    ? rosterByClass.get(lesson.getClassId()) : null;
            expected += roster != null ? roster.size() : 0;
        }
        if (expected == 0) {
            return new RateStat(0, 0);
        }

        // 到课人次 = 这些课次上「在班学员」的到课/迟到考勤（非在班学员不计，见类注释）
        Set<Long> lessonIds = classByLesson.keySet();
        long attended = attendanceMapper.selectList(new LambdaQueryWrapper<Attendance>()
                        .in(Attendance::getLessonId, lessonIds)
                        .in(Attendance::getStatus, List.of(1, 2))
                        .select(Attendance::getLessonId, Attendance::getStudentId))
                .stream()
                .filter(a -> {
                    Long classId = classByLesson.get(a.getLessonId());
                    if (classId == null || a.getStudentId() == null) {
                        return false;
                    }
                    Set<Long> roster = rosterByClass.get(classId);
                    return roster != null && roster.contains(a.getStudentId());
                })
                .count();
        return new RateStat(attended, expected);
    }
}
