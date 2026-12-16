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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 到课率公共计算器（增量审计 A2，消化 INC-50，管理端看板与教师端概览共用）。
 *
 * <p><b>口径（INC-89 修订）：分母 = 应到人次 = Σ 每个已开始有效课次「当日在班名册」人数。</b></p>
 * <ul>
 *   <li>有效课次：status in (1,2)（排除已取消/已调课），且<b>已开始</b>——
 *       日期早于今天，或今天且开始时刻已过；区间内尚未开始的课次不计入分母，
 *       避免月中看板被未来课次拉低。</li>
 *   <li><b>当日在班名册</b>：不再用「当前 status=1」的名册套所有历史课次，
 *       而按课次日期用 {@code class_student.join_time / leave_time} 还原：
 *       {@code join_time <= lessonDate AND (leave_time IS NULL OR leave_time >= lessonDate)}。
 *       旧口径会把退班/转出学员从历史课次分母里抹掉（美化到课率），
 *       又把新转入学员算进转入前的课次（拉低到课率）。</li>
 *   <li>分子：这些课次上「当日在班学员」的到课(1)/迟到(2)考勤人次。
 *       插班补课学员不在该课次当日名册中，不计入分母也不计入分子
 *       （INC-43 口径；补课到课的可见性问题见 INC-73，在点名列表单独标注）；
 *       漏点名的课次有分母无分子，到课率如实下降。</li>
 * </ul>
 *
 * <p>历史数据兜底：V21 之前离班的记录可能 {@code leave_time} 为空，
 * 此时以该行的 {@code update_time} 作为离班时点近似（退班动作会更新该行），
 * 避免「早已退出的学员」被算进其后所有课次的应到人次。</p>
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
                .select(ScheduleLesson::getId, ScheduleLesson::getClassId, ScheduleLesson::getLessonDate);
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
        // INC-89：按班级取出<b>全部</b>名册行（含已退出），再按课次日期还原当日在班
        Map<Long, List<ClassStudent>> membersByClass = new HashMap<>();
        if (!classIds.isEmpty()) {
            classStudentMapper.selectList(new LambdaQueryWrapper<ClassStudent>()
                            .in(ClassStudent::getClassId, classIds))
                    .forEach(cs -> {
                        if (cs.getClassId() != null && cs.getStudentId() != null) {
                            membersByClass.computeIfAbsent(cs.getClassId(), k -> new ArrayList<>()).add(cs);
                        }
                    });
        }

        // 应到人次 = Σ 每个已开始有效课次的当日在班学员数；同时缓存各课次的当日名册用于分子过滤
        long expected = 0;
        Map<Long, Set<Long>> rosterByLesson = new HashMap<>();
        for (ScheduleLesson lesson : lessons) {
            if (lesson.getId() == null || lesson.getClassId() == null) {
                continue;
            }
            Set<Long> roster = rosterAt(membersByClass.get(lesson.getClassId()), lesson.getLessonDate());
            if (!roster.isEmpty()) {
                rosterByLesson.put(lesson.getId(), roster);
                expected += roster.size();
            }
        }
        if (expected == 0) {
            return new RateStat(0, 0);
        }

        // 到课人次 = 这些课次上「当日在班学员」的到课/迟到考勤
        long attended = attendanceMapper.selectList(new LambdaQueryWrapper<Attendance>()
                        .in(Attendance::getLessonId, rosterByLesson.keySet())
                        .in(Attendance::getStatus, List.of(1, 2))
                        .select(Attendance::getLessonId, Attendance::getStudentId))
                .stream()
                .filter(a -> {
                    Set<Long> roster = rosterByLesson.get(a.getLessonId());
                    return roster != null && a.getStudentId() != null && roster.contains(a.getStudentId());
                })
                .count();
        return new RateStat(attended, expected);
    }

    /**
     * 还原某班级在 {@code date} 当天在班的学员集合（INC-89）。
     *
     * <p>在班条件：{@code join_time} 晚于当天则不算（当天尚未加入），离开当天仍算应到
     * （{@code leave_time >= date}）。{@code join_time} 为空视为「当天在班」——历史行的
     * {@code create_time} 只是建行/导入时间，与进班时间无关，用它兜底会把明明在班的学员踢出名册。</p>
     *
     * <p>已退出（status=2）但缺 {@code leave_time} 的历史行用 {@code update_time} 近似离班时点。</p>
     */
    public Set<Long> rosterAt(List<ClassStudent> members, LocalDate date) {
        Set<Long> roster = new HashSet<>();
        if (members == null || members.isEmpty()) {
            return roster;
        }
        for (ClassStudent cs : members) {
            if (cs.getStudentId() == null) {
                continue;
            }
            // 加入时点只看 join_time。
            // 不使用 create_time 兜底：历史行的 create_time 是「这行被建/被导入的时间」，
            // 与真正进班时间无关（比如整批补录、或迁移后重建），拿它判断会把
            // 一个当天明明在班、只是没写 join_time 的学员踢出名册——点名名单凭空少人，
            // 比多算一个应到人次严重得多。join_time 为空一律视为「当天在班」。
            LocalDate join = cs.getJoinTime() != null ? cs.getJoinTime().toLocalDate() : null;
            if (join != null && date != null && join.isAfter(date)) {
                continue; // 课次当天还没加入
            }
            LocalDate leave = cs.getLeaveTime() != null ? cs.getLeaveTime().toLocalDate() : null;
            // INC-154：离班有两个终态——2-转出（转班时写入）与 3-已退出（退班/全额退费退班）。
            // 此前兜底只认 status=2，而退班链路（StudentServiceImpl.withdrawStudent、
            // FinanceServiceImpl 全额退费退班）写的正是 3，这些行一旦缺 leave_time 就永远留在名册里，
            // 到课率分母被已离开学员长期虚占，退班学员的历史到课率反而变差。
            if (leave == null && cs.getStatus() != null && (cs.getStatus() == 2 || cs.getStatus() == 3)) {
                // 历史数据缺失离班时点：以行更新时间近似
                leave = cs.getUpdateTime() != null ? cs.getUpdateTime().toLocalDate() : null;
            }
            if (leave != null && date != null && leave.isBefore(date)) {
                continue; // 课次当天已离班
            }
            roster.add(cs.getStudentId());
        }
        return roster;
    }

    /** 单班级某日在班学员集合，供点名列表等按课次还原名册的场景复用（INC-89）。 */
    public Set<Long> rosterAt(Long classId, LocalDate date) {
        if (classId == null) {
            return Set.of();
        }
        return rosterAt(classStudentMapper.selectList(new LambdaQueryWrapper<ClassStudent>()
                .eq(ClassStudent::getClassId, classId)), date);
    }
}
