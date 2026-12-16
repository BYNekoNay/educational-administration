package com.pzhu.eduadmin.modules.schedule.statistics;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.pzhu.eduadmin.modules.attendance.mapper.AttendanceMapper;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;
import com.pzhu.eduadmin.modules.schedule.mapper.ScheduleLessonMapper;
import com.pzhu.eduadmin.modules.statistics.service.AttendanceRateCalculator;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class TeacherStatisticsServiceImpl implements TeacherStatisticsService {

    private final ScheduleLessonMapper scheduleLessonMapper;
    private final AttendanceMapper attendanceMapper;
    /** A2：与管理端看板共用的到课率计算器（INC-50 统一口径）。 */
    private final AttendanceRateCalculator attendanceRateCalculator;

    @Override
    public Map<String, Object> getOverview(Long teacherId) {
        YearMonth thisMonth = YearMonth.now();
        YearMonth lastMonth = thisMonth.minusMonths(1);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("thisMonth", buildMonthStat(teacherId, thisMonth));
        result.put("lastMonth", buildMonthStat(teacherId, lastMonth));
        result.put("completionRate", calcCompletionRate(teacherId));
        result.put("attendanceRate", calcAttendanceRate(teacherId));
        result.put("substituteCount", countSubstituteLessons(teacherId));
        return result;
    }

    @Override
    public List<Map<String, Object>> getMonthly(Long teacherId, Integer year) {
        List<ScheduleLesson> allLessons = scheduleLessonMapper.selectList(
                new LambdaQueryWrapper<ScheduleLesson>()
                        .eq(ScheduleLesson::getTeacherId, teacherId)
                        .in(ScheduleLesson::getStatus, 1, 2)
                        .orderByAsc(ScheduleLesson::getLessonDate));

        Map<String, MonthAccum> accums = new LinkedHashMap<>();
        for (ScheduleLesson l : allLessons) {
            if (l.getLessonDate() == null) continue;
            if (year != null && l.getLessonDate().getYear() != year) continue;
            String key = l.getLessonDate().getYear() + "-" + String.format("%02d", l.getLessonDate().getMonthValue());
            accums.computeIfAbsent(key, k -> new MonthAccum()).add(l);
        }

        List<Map<String, Object>> result = new ArrayList<>();
        for (Map.Entry<String, MonthAccum> e : accums.entrySet()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("month", e.getKey());
            item.put("lessonCount", e.getValue().lessonCount);
            item.put("totalHours", e.getValue().totalMinutes / 60.0);
            item.put("substituteCount", e.getValue().substituteCount);
            item.put("studentCount", countDistinctStudents(e.getValue().lessonIds));
            result.add(item);
        }
        return result;
    }

    // ===== private helpers =====

    private Map<String, Object> buildMonthStat(Long teacherId, YearMonth ym) {
        LocalDate from = ym.atDay(1);
        LocalDate to = ym.atEndOfMonth();

        List<ScheduleLesson> lessons = scheduleLessonMapper.selectList(
                new LambdaQueryWrapper<ScheduleLesson>()
                        .eq(ScheduleLesson::getTeacherId, teacherId)
                        .ge(ScheduleLesson::getLessonDate, from)
                        .le(ScheduleLesson::getLessonDate, to)
                        .in(ScheduleLesson::getStatus, 1, 2));

        long lessonCount = lessons.size();
        // INC-65 口径统一：「已完成课时」与完成率分子一致，均按课次状态 status=2 统计。
        // 完成是课次状态概念；「已排未点名」的数据质量缺口由考勤缺口/薪资复核单独盯，
        // 不再在此处混入「且存在有效考勤」导致卡片与完成率对不上。
        long completedLessonCount = lessons.stream()
                .filter(l -> Integer.valueOf(2).equals(l.getStatus()))
                .count();
        Set<Long> lessonIds = lessons.stream().map(ScheduleLesson::getId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        double totalHours = lessons.stream()
                .mapToLong(l -> {
                    try {
                        return java.time.Duration.between(l.getStartTime(), l.getEndTime()).toMinutes();
                    } catch (Exception ex) { return 60; } // 默认1小时
                }).sum() / 60.0;

        long studentCount = countDistinctStudents(lessonIds);

        Map<String, Object> m = new LinkedHashMap<>();
        m.put("lessonCount", lessonCount);
        m.put("scheduledLessonCount", lessonCount);
        m.put("completedLessonCount", completedLessonCount);
        m.put("totalHours", totalHours);
        m.put("studentCount", studentCount);
        return m;
    }

    private double calcCompletionRate(Long teacherId) {
        // 分母仅统计有效课次（1=待上课,2=已完成），排除已取消/已调课（status=4）
        long total = scheduleLessonMapper.selectCount(
                new LambdaQueryWrapper<ScheduleLesson>()
                        .eq(ScheduleLesson::getTeacherId, teacherId)
                        .in(ScheduleLesson::getStatus, 1, 2));
        if (total == 0) return 0.0;
        long completed = scheduleLessonMapper.selectCount(
                new LambdaQueryWrapper<ScheduleLesson>()
                        .eq(ScheduleLesson::getTeacherId, teacherId)
                        .eq(ScheduleLesson::getStatus, 2)); // 已完成
        return Math.round((double) completed / total * 100.0) / 100.0;
    }

    private double calcAttendanceRate(Long teacherId) {
        // A2：与管理端看板共用 AttendanceRateCalculator——
        // 分母 = 应到人次（已开始有效课次 × 在班学员），分子 = 在班学员到课/迟到人次；
        // 全历史口径（区间不限）。旧口径分母=已录考勤行数，漏点名反而虚高（INC-50）。
        return attendanceRateCalculator.calculate(null, null, teacherId).rateFraction();
    }

    private long countDistinctStudents(Set<Long> lessonIds) {
        if (lessonIds.isEmpty()) return 0;
        return attendanceMapper.selectList(
                new LambdaQueryWrapper<com.pzhu.eduadmin.modules.attendance.entity.Attendance>()
                        .in(com.pzhu.eduadmin.modules.attendance.entity.Attendance::getLessonId, (Collection<Long>) lessonIds)
                        .in(com.pzhu.eduadmin.modules.attendance.entity.Attendance::getStatus, 1, 2)
                        .select(com.pzhu.eduadmin.modules.attendance.entity.Attendance::getStudentId))
                .stream().map(com.pzhu.eduadmin.modules.attendance.entity.Attendance::getStudentId).distinct().count();
    }

    private long countSubstituteLessons(Long teacherId) {
        return scheduleLessonMapper.selectCount(
                new LambdaQueryWrapper<ScheduleLesson>()
                        .eq(ScheduleLesson::getTeacherId, teacherId)
                        .isNotNull(ScheduleLesson::getSourceLessonId)
                        .in(ScheduleLesson::getStatus, 1, 2));
    }

    private static class MonthAccum {
        long lessonCount = 0;
        long totalMinutes = 0;
        long substituteCount = 0;
        Set<Long> lessonIds = new HashSet<>();
        void add(ScheduleLesson l) {
            lessonCount++;
            if (l.getSourceLessonId() != null) substituteCount++;
            long dur = 60;
            try { dur = java.time.Duration.between(l.getStartTime(), l.getEndTime()).toMinutes(); } catch (Exception ignored) {}
            totalMinutes += dur;
            if (l.getId() != null) lessonIds.add(l.getId());
        }
    }
}
