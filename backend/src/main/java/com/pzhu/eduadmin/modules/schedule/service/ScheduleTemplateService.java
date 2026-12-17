package com.pzhu.eduadmin.modules.schedule.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.modules.course.entity.ClassGroup;
import com.pzhu.eduadmin.modules.course.entity.Course;
import com.pzhu.eduadmin.modules.course.mapper.ClassGroupMapper;
import com.pzhu.eduadmin.modules.course.mapper.CourseMapper;
import com.pzhu.eduadmin.modules.schedule.dto.ScheduleTemplateGenerateRequest;
import com.pzhu.eduadmin.modules.schedule.dto.ScheduleTemplateRequest;
import com.pzhu.eduadmin.modules.schedule.entity.Classroom;
import com.pzhu.eduadmin.modules.schedule.entity.Period;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleTemplate;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleTemplateItem;
import com.pzhu.eduadmin.modules.schedule.mapper.ClassroomMapper;
import com.pzhu.eduadmin.modules.schedule.mapper.PeriodMapper;
import com.pzhu.eduadmin.modules.schedule.mapper.ScheduleTemplateItemMapper;
import com.pzhu.eduadmin.modules.schedule.mapper.ScheduleTemplateMapper;
import com.pzhu.eduadmin.modules.statistics.service.OperationLogService;
import com.pzhu.eduadmin.modules.user.entity.User;
import com.pzhu.eduadmin.modules.user.mapper.UserMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/** 排课模板：保存每周固定节次，按周/月批量生成课次。 */
@Service
@RequiredArgsConstructor
public class ScheduleTemplateService {

    private static final int MAX_RANGE_DAYS = 92;

    private final ScheduleTemplateMapper templateMapper;
    private final ScheduleTemplateItemMapper itemMapper;
    private final ClassGroupMapper classGroupMapper;
    private final CourseMapper courseMapper;
    private final UserMapper userMapper;
    private final ClassroomMapper classroomMapper;
    private final PeriodMapper periodMapper;
    private final ScheduleService scheduleService;
    private final OperationLogService operationLogService;

    public Page<ScheduleTemplate> page(int pageNum, int pageSize, String keyword, Integer status) {
        LambdaQueryWrapper<ScheduleTemplate> wrapper = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(keyword)) {
            wrapper.like(ScheduleTemplate::getTemplateName, keyword.trim());
        }
        if (status != null) {
            wrapper.eq(ScheduleTemplate::getStatus, status);
        }
        wrapper.orderByDesc(ScheduleTemplate::getId);
        Page<ScheduleTemplate> page = templateMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        fillNames(page.getRecords(), false);
        return page;
    }

    public ScheduleTemplate get(Long id) {
        ScheduleTemplate template = templateMapper.selectById(id);
        if (template == null) {
            throw new BusinessException(404, "排课模板不存在");
        }
        fillNames(List.of(template), true);
        return template;
    }

    @Transactional(rollbackFor = Exception.class)
    public ScheduleTemplate create(ScheduleTemplateRequest request) {
        validateRequest(request);
        ScheduleTemplate template = new ScheduleTemplate();
        template.setTemplateName(request.getTemplateName().trim());
        template.setClassId(request.getClassId());
        template.setRemark(request.getRemark());
        template.setStatus(1);
        templateMapper.insert(template);
        saveItems(template.getId(), request.getItems());
        operationLogService.log("排课模板", "创建排课模板（模板=" + template.getTemplateName() + "）",
                "SCHEDULE_TEMPLATE", template.getId());
        return get(template.getId());
    }

    @Transactional(rollbackFor = Exception.class)
    public ScheduleTemplate update(Long id, ScheduleTemplateRequest request) {
        ScheduleTemplate existing = templateMapper.selectById(id);
        if (existing == null) {
            throw new BusinessException(404, "排课模板不存在");
        }
        validateRequest(request);
        existing.setTemplateName(request.getTemplateName().trim());
        existing.setClassId(request.getClassId());
        existing.setRemark(request.getRemark());
        templateMapper.updateById(existing);
        // 全量替换固定节次
        itemMapper.delete(new LambdaQueryWrapper<ScheduleTemplateItem>()
                .eq(ScheduleTemplateItem::getTemplateId, id));
        saveItems(id, request.getItems());
        operationLogService.log("排课模板", "修改排课模板（模板=" + existing.getTemplateName() + "）",
                "SCHEDULE_TEMPLATE", id);
        return get(id);
    }

    public ScheduleTemplate setStatus(Long id, Integer status) {
        ScheduleTemplate template = templateMapper.selectById(id);
        if (template == null) {
            throw new BusinessException(404, "排课模板不存在");
        }
        if (status == null || (status != 0 && status != 1)) {
            throw new BusinessException(400, "模板状态仅支持 1-启用、0-停用");
        }
        template.setStatus(status);
        templateMapper.updateById(template);
        operationLogService.log("排课模板",
                (status == 1 ? "启用" : "停用") + "排课模板（模板=" + template.getTemplateName() + "）",
                "SCHEDULE_TEMPLATE", id);
        return get(id);
    }

    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        ScheduleTemplate template = templateMapper.selectById(id);
        if (template == null) {
            throw new BusinessException(404, "排课模板不存在");
        }
        itemMapper.delete(new LambdaQueryWrapper<ScheduleTemplateItem>()
                .eq(ScheduleTemplateItem::getTemplateId, id));
        templateMapper.deleteById(id);
        operationLogService.log("排课模板", "删除排课模板（模板=" + template.getTemplateName() + "）",
                "SCHEDULE_TEMPLATE", id);
    }

    /** 按日期区间批量生成课次；逐条复用 ScheduleService.createLesson（含 5 维冲突检测）。 */
    public ScheduleTemplateGenerateRequest.GenerateResult generate(Long id, ScheduleTemplateGenerateRequest request) {
        ScheduleTemplate template = templateMapper.selectById(id);
        if (template == null) {
            throw new BusinessException(404, "排课模板不存在");
        }
        if (!Integer.valueOf(1).equals(template.getStatus())) {
            throw new BusinessException(409, "模板已停用，请先启用");
        }
        if (request == null || request.getStartDate() == null || request.getEndDate() == null) {
            throw new BusinessException(400, "生成开始日期和结束日期不能为空");
        }
        LocalDate start = request.getStartDate();
        LocalDate end = request.getEndDate();
        if (end.isBefore(start)) {
            throw new BusinessException(400, "结束日期不能早于开始日期");
        }
        // A1：生成区间起点不允许早于今天（逐条 createLesson 也会拦，但前置给出明确错误，
        // 避免整段过去区间被逐条记为 skipped/冲突却返回"成功"）
        com.pzhu.eduadmin.common.TimeRules.assertNotPastDate(start, "生成开始日期");
        long days = ChronoUnit.DAYS.between(start, end) + 1;
        if (days > MAX_RANGE_DAYS) {
            throw new BusinessException(400, "单次最多生成 " + MAX_RANGE_DAYS + " 天的课次，请缩短日期范围");
        }
        List<ScheduleTemplateItem> items = itemMapper.selectList(
                new LambdaQueryWrapper<ScheduleTemplateItem>()
                        .eq(ScheduleTemplateItem::getTemplateId, id)
                        .orderByAsc(ScheduleTemplateItem::getWeekday));
        if (items.isEmpty()) {
            throw new BusinessException(409, "模板未配置固定节次");
        }

        ScheduleTemplateGenerateRequest.GenerateResult result = new ScheduleTemplateGenerateRequest.GenerateResult();
        for (LocalDate date = start; !date.isAfter(end); date = date.plusDays(1)) {
            int weekday = date.getDayOfWeek().getValue();
            for (ScheduleTemplateItem item : items) {
                if (!Objects.equals(item.getWeekday(), weekday)) {
                    continue;
                }
                ScheduleLesson lesson = new ScheduleLesson();
                lesson.setClassId(template.getClassId());
                lesson.setTeacherId(item.getTeacherId());
                lesson.setClassroomId(item.getClassroomId());
                lesson.setLessonDate(date);
                lesson.setStartTime(item.getStartTime());
                lesson.setEndTime(item.getEndTime());
                lesson.setPeriodId(item.getPeriodId());
                lesson.setPeriodCount(item.getPeriodCount() != null ? item.getPeriodCount() : 1);
                lesson.setStatus(1);
                try {
                    scheduleService.createLesson(lesson);
                    result.setCreated(result.getCreated() + 1);
                } catch (BusinessException e) {
                    result.setSkipped(result.getSkipped() + 1);
                    result.getConflicts().add(conflict(date, item, e.getMessage()));
                } catch (Exception e) {
                    result.setSkipped(result.getSkipped() + 1);
                    result.getConflicts().add(conflict(date, item, "生成失败：" + e.getMessage()));
                }
            }
        }
        operationLogService.log("排课模板",
                "按模板批量排课（模板=" + template.getTemplateName() + "，区间=" + start + "~" + end
                        + "，成功=" + result.getCreated() + "，跳过=" + result.getSkipped() + "）",
                "SCHEDULE_TEMPLATE", id);
        return result;
    }

    private ScheduleTemplateGenerateRequest.Conflict conflict(LocalDate date, ScheduleTemplateItem item, String reason) {
        ScheduleTemplateGenerateRequest.Conflict c = new ScheduleTemplateGenerateRequest.Conflict();
        c.setDate(date);
        c.setTime((item.getStartTime() != null ? item.getStartTime().toString() : "") + "-"
                + (item.getEndTime() != null ? item.getEndTime().toString() : ""));
        c.setReason(reason);
        return c;
    }

    private void validateRequest(ScheduleTemplateRequest request) {
        if (request == null || !StringUtils.hasText(request.getTemplateName())) {
            throw new BusinessException(400, "模板名称不能为空");
        }
        if (request.getClassId() == null || classGroupMapper.selectById(request.getClassId()) == null) {
            throw new BusinessException(404, "所选班级不存在");
        }
        if (request.getItems() == null || request.getItems().isEmpty()) {
            throw new BusinessException(400, "请至少配置一个固定节次");
        }
        if (request.getItems().stream().anyMatch(Objects::isNull)) {
            throw new BusinessException(400, "固定节次配置不能包含空记录");
        }
        // 只校验「每个节次都指定了教师」：同一教师一周可以上多节课，不能拿去重后的教师数与原 item 数比对
        if (request.getItems().stream().anyMatch(item -> item.getTeacherId() == null)) {
            throw new BusinessException(400, "每个固定节次都必须指定教师");
        }
        Set<Long> teacherIds = request.getItems().stream()
                .map(ScheduleTemplateRequest.Item::getTeacherId)
                .collect(Collectors.toSet());
        Map<Long, User> teachers = userMapper.selectBatchIds(teacherIds).stream()
                .collect(Collectors.toMap(User::getId, Function.identity(), (a, b) -> a));
        for (Long teacherId : teacherIds) {
            User teacher = teachers.get(teacherId);
            if (teacher == null || !"TEACHER".equals(teacher.getRoleCode())
                    || !Integer.valueOf(1).equals(teacher.getStatus())) {
                throw new BusinessException(400, "所选教师不存在或已停用");
            }
        }
        for (ScheduleTemplateRequest.Item item : request.getItems()) {
            if (item == null) {
                throw new BusinessException(400, "固定节次配置不能包含空记录");
            }
            if (item.getPeriodCount() != null && (item.getPeriodCount() < 1 || item.getPeriodCount() > 8)) {
                throw new BusinessException(400, "连堂数仅支持 1-8");
            }
            if (item.getWeekday() == null || item.getWeekday() < 1 || item.getWeekday() > 7) {
                throw new BusinessException(400, "星期仅支持 1-7（周一至周日）");
            }
            if (item.getStartTime() == null || item.getEndTime() == null
                    || !item.getEndTime().isAfter(item.getStartTime())) {
                throw new BusinessException(400, "固定节次的结束时间必须晚于开始时间");
            }
            if (item.getClassroomId() != null && classroomMapper.selectById(item.getClassroomId()) == null) {
                throw new BusinessException(404, "所选教室不存在");
            }
            if (item.getClassroomId() == null) {
                throw new BusinessException(400, "每个固定节次都必须指定教室");
            }
            if (item.getPeriodId() != null && periodMapper.selectById(item.getPeriodId()) == null) {
                throw new BusinessException(404, "所选节次时段不存在");
            }
        }
    }

    private void saveItems(Long templateId, List<ScheduleTemplateRequest.Item> items) {
        for (ScheduleTemplateRequest.Item source : items) {
            ScheduleTemplateItem item = new ScheduleTemplateItem();
            item.setTemplateId(templateId);
            item.setWeekday(source.getWeekday());
            item.setPeriodId(source.getPeriodId());
            item.setPeriodCount(source.getPeriodCount() != null ? source.getPeriodCount() : 1);
            item.setStartTime(source.getStartTime());
            item.setEndTime(source.getEndTime());
            item.setTeacherId(source.getTeacherId());
            item.setClassroomId(source.getClassroomId());
            itemMapper.insert(item);
        }
    }

    private void fillNames(List<ScheduleTemplate> records, boolean withItems) {
        if (records == null || records.isEmpty()) {
            return;
        }
        Set<Long> classIds = records.stream().map(ScheduleTemplate::getClassId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, ClassGroup> classes = classIds.isEmpty() ? Collections.emptyMap()
                : classGroupMapper.selectBatchIds(classIds).stream()
                .collect(Collectors.toMap(ClassGroup::getId, Function.identity(), (a, b) -> a));
        for (ScheduleTemplate template : records) {
            ClassGroup group = classes.get(template.getClassId());
            template.setClassName(group != null ? group.getClassName() : "");
            if (group != null && group.getCourseId() != null) {
                Course course = courseMapper.selectByIdIncludeDeleted(group.getCourseId());
                template.setCourseName(course != null ? course.getName() : "");
            } else {
                template.setCourseName("");
            }
            Long count = itemMapper.selectCount(new LambdaQueryWrapper<ScheduleTemplateItem>()
                    .eq(ScheduleTemplateItem::getTemplateId, template.getId()));
            template.setItemCount(count != null ? count.intValue() : 0);
            if (withItems) {
                List<ScheduleTemplateItem> items = itemMapper.selectList(
                        new LambdaQueryWrapper<ScheduleTemplateItem>()
                                .eq(ScheduleTemplateItem::getTemplateId, template.getId())
                                .orderByAsc(ScheduleTemplateItem::getWeekday)
                                .orderByAsc(ScheduleTemplateItem::getStartTime));
                fillItemNames(items);
                template.setItems(items);
            }
        }
    }

    private void fillItemNames(List<ScheduleTemplateItem> items) {
        if (items == null || items.isEmpty()) return;
        Set<Long> teacherIds = items.stream().map(ScheduleTemplateItem::getTeacherId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> teacherNames = teacherIds.isEmpty() ? Collections.emptyMap()
                : userMapper.selectBatchIds(teacherIds).stream()
                .collect(Collectors.toMap(User::getId,
                        u -> u.getRealName() != null ? u.getRealName() : u.getUsername(), (a, b) -> a));
        Set<Long> roomIds = items.stream().map(ScheduleTemplateItem::getClassroomId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> roomNames = roomIds.isEmpty() ? Collections.emptyMap()
                : classroomMapper.selectBatchIds(roomIds).stream()
                .collect(Collectors.toMap(Classroom::getId, Classroom::getName, (a, b) -> a));
        Set<Long> periodIds = items.stream().map(ScheduleTemplateItem::getPeriodId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> periodNames = periodIds.isEmpty() ? Collections.emptyMap()
                : periodMapper.selectBatchIds(periodIds).stream()
                .collect(Collectors.toMap(Period::getId, Period::getName, (a, b) -> a));
        items.forEach(item -> {
            item.setTeacherName(teacherNames.getOrDefault(item.getTeacherId(), ""));
            item.setClassroomName(roomNames.getOrDefault(item.getClassroomId(), ""));
            item.setPeriodName(periodNames.getOrDefault(item.getPeriodId(), ""));
        });
    }
}
