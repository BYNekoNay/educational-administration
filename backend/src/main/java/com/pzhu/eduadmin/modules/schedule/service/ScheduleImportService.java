package com.pzhu.eduadmin.modules.schedule.service;

import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.common.CacheNames;
import com.pzhu.eduadmin.common.excel.ExcelImportUtil;
import com.pzhu.eduadmin.common.excel.ImportResult;
import com.pzhu.eduadmin.modules.course.entity.ClassGroup;
import com.pzhu.eduadmin.modules.course.mapper.ClassGroupMapper;
import com.pzhu.eduadmin.modules.schedule.entity.Classroom;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;
import com.pzhu.eduadmin.modules.schedule.mapper.ClassroomMapper;
import com.pzhu.eduadmin.modules.schedule.mapper.ScheduleLessonMapper;
import com.pzhu.eduadmin.modules.user.entity.User;
import com.pzhu.eduadmin.modules.user.mapper.UserMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.List;

/**
 * 排课 Excel 批量导入（V3 批次）。
 * <p>逐行校验班级/教师/教室存在性、日期时间格式与先后顺序，
 * 冲突检测<strong>直接复用 {@link ScheduleConflictService#checkConflict}</strong>
 * （覆盖教师/教室/班级/教室预约/学员五类冲突）；冲突行记录精确行号后跳过，
 * 合法行即时落库（自动提交），因此同一批次内互相冲突的行也会被后续行的冲突检测拦下。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ScheduleImportService {

    public static final List<String> HEADERS =
            List.of("班级ID", "教师ID", "教室ID", "上课日期", "开始时间", "结束时间");
    private static final String[] SAMPLE = {"1", "3", "2", "2026-12-05", "09:00", "10:30"};

    private final ScheduleLessonMapper scheduleLessonMapper;
    private final ClassGroupMapper classGroupMapper;
    private final ClassroomMapper classroomMapper;
    private final UserMapper userMapper;
    private final ScheduleConflictService scheduleConflictService;

    /** 生成标准导入模板（加粗表头 + 1 条示例行）。 */
    public byte[] generateTemplate() {
        return ExcelImportUtil.buildTemplate(HEADERS.toArray(new String[0]), SAMPLE);
    }

    /**
     * 批量导入：无冲突行落库，冲突/非法行记录行号与原因跳过。
     *
     * <p>INC-93：此前无事务无缓存失效——导入中途抛非预期异常会留下「半批课表」，
     * 且看板/预警缓存继续显示导入前的课次数。补 {@code @Transactional} 后，
     * 逐行校验失败仍然只跳过该行（部分成功是预期语义），但数据库层的非预期异常整批回滚；
     * {@code @CacheEvict} 保证导入结果立刻反映到看板。</p>
     */
    @Transactional(rollbackFor = Exception.class)
    @CacheEvict(cacheNames = {CacheNames.DASHBOARD, CacheNames.RISK_WARNINGS, CacheNames.RISK_SUMMARY},
            allEntries = true)
    public ImportResult importSchedules(MultipartFile file) {
        ExcelImportUtil.validateUpload(file);
        List<ExcelImportUtil.RowData> rows;
        try {
            rows = ExcelImportUtil.readRows(file.getInputStream(), HEADERS);
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new BusinessException(400, "文件读取失败：" + e.getMessage());
        }

        ImportResult result = ImportResult.of(rows.size());
        for (ExcelImportUtil.RowData row : rows) {
            try {
                ScheduleLesson lesson = parseRow(row);
                List<String> conflicts = scheduleConflictService.checkConflict(lesson);
                if (!conflicts.isEmpty()) {
                    result.addError(row.rowNum(), String.join("；", conflicts));
                    continue;
                }
                scheduleLessonMapper.insert(lesson);
                result.setSuccessCount(result.getSuccessCount() + 1);
                if (Integer.valueOf(2).equals(lesson.getStatus())) {
                    result.addNotice(row.rowNum(), "上课日期早于今天，已按「已完成」入库（不产生考勤待补录预警，"
                            + "也不会被定时结课改写）；如需补录考勤请先在课表里撤销结课。");
                }
            } catch (IllegalArgumentException e) {
                result.addError(row.rowNum(), e.getMessage());
            }
        }
        log.info("排课批量导入完成: total={}, success={}, fail={}",
                result.getTotalRows(), result.getSuccessCount(), result.getFailCount());
        return result;
    }

    /** 单行解析与校验；格式/存在性校验失败抛 IllegalArgumentException（带原因）。 */
    private ScheduleLesson parseRow(ExcelImportUtil.RowData row) {
        String classIdStr = row.get("班级ID");
        String teacherIdStr = row.get("教师ID");
        String classroomIdStr = row.get("教室ID");
        String dateStr = row.get("上课日期");
        String startStr = row.get("开始时间");
        String endStr = row.get("结束时间");

        Long classId = requireId(classIdStr, "班级ID");
        ClassGroup group = classGroupMapper.selectById(classId);
        if (group == null) {
            throw new IllegalArgumentException("班级(id=" + classId + ")不存在");
        }
        if (group.getStatus() == null || group.getStatus() != 1) {
            throw new IllegalArgumentException("班级(id=" + classId + ")已结班，无法排课");
        }
        Long teacherId = requireId(teacherIdStr, "教师ID");
        User teacher = userMapper.selectById(teacherId);
        if (teacher == null) {
            throw new IllegalArgumentException("教师(id=" + teacherId + ")不存在");
        }
        // INC-30：导入同样要校验教师角色/启用状态/离职日期，不能把课排给已离职或非教师账号
        if (!"TEACHER".equals(teacher.getRoleCode())) {
            throw new IllegalArgumentException("用户(id=" + teacherId + ")不是教师");
        }
        if (!Integer.valueOf(1).equals(teacher.getStatus())) {
            throw new IllegalArgumentException("教师(id=" + teacherId + ")已停用");
        }
        if (teacher.getLeaveDate() != null && !teacher.getLeaveDate().isAfter(LocalDate.now())) {
            throw new IllegalArgumentException("教师(id=" + teacherId + ")已离职，不能排课");
        }
        Long classroomId = classroomIdStr.isEmpty() ? null : requireId(classroomIdStr, "教室ID");
        if (classroomId != null) {
            Classroom room = classroomMapper.selectById(classroomId);
            if (room == null) {
                throw new IllegalArgumentException("教室(id=" + classroomId + ")不存在");
            }
            // INC-30：停用教室不允许被导入排课
            if (room.getStatus() != null && !Integer.valueOf(1).equals(room.getStatus())) {
                throw new IllegalArgumentException("教室「" + room.getName() + "」已停用，不能排课");
            }
            // 教室容量必须容纳班级上限
            if (group.getMaxStudentCount() != null && room.getCapacity() != null
                    && room.getCapacity() < group.getMaxStudentCount()) {
                throw new IllegalArgumentException(String.format("教室容量不足：%s 可容纳 %d 人，班级上限 %d 人",
                        room.getName(), room.getCapacity(), group.getMaxStudentCount()));
            }
        }

        LocalDate lessonDate;
        try {
            lessonDate = LocalDate.parse(dateStr);
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("上课日期格式应为 YYYY-MM-DD，实际为「" + dateStr + "」");
        }
        LocalTime start;
        LocalTime end;
        try {
            start = LocalTime.parse(startStr);
            end = LocalTime.parse(endStr);
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("开始/结束时间格式应为 HH:mm，实际为「" + startStr + "」/「" + endStr + "」");
        }
        if (!end.isAfter(start)) {
            throw new IllegalArgumentException("结束时间(" + endStr + ")必须晚于开始时间(" + startStr + ")");
        }
        // 说明：导入允许历史日期（用于补录/迁移历史课表），过去日期拦截只作用于新增/批量排课入口。
        // INC-93：但历史行不能一律按「待上课」入库——那样每行都会结课成已完成并生成「考勤待补录」预警，
        // 迁移一次旧课表就能把教务预警刷屏。今天以前的行直接按「已完成」入库（无考勤则不计薪资/课消），
        // 需要补录时教务在课表里撤销结课即可。
        boolean past = lessonDate.isBefore(LocalDate.now());

        ScheduleLesson lesson = new ScheduleLesson();
        lesson.setClassId(classId);
        lesson.setTeacherId(teacherId);
        lesson.setClassroomId(classroomId);
        lesson.setLessonDate(lessonDate);
        lesson.setStartTime(start);
        lesson.setEndTime(end);
        lesson.setStatus(past ? 2 : 1); // 历史=已完成，今天及以后=待上课
        if (past) {
            lesson.setCompleteTime(java.time.LocalDateTime.of(lessonDate, end));
        }
        return lesson;
    }

    private Long requireId(String raw, String label) {
        if (raw.isEmpty()) {
            throw new IllegalArgumentException(label + "不能为空");
        }
        try {
            return Long.valueOf(raw);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(label + "应为数字，实际为「" + raw + "」");
        }
    }
}
