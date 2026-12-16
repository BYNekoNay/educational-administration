package com.pzhu.eduadmin.modules.learning.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.modules.attendance.entity.Attendance;
import com.pzhu.eduadmin.modules.attendance.mapper.AttendanceMapper;
import com.pzhu.eduadmin.modules.course.entity.ClassStudent;
import com.pzhu.eduadmin.modules.course.mapper.ClassStudentMapper;
import com.pzhu.eduadmin.modules.learning.entity.Homework;
import com.pzhu.eduadmin.modules.learning.entity.LearningRecord;
import com.pzhu.eduadmin.modules.learning.mapper.HomeworkMapper;
import com.pzhu.eduadmin.modules.learning.mapper.LearningRecordMapper;
import com.pzhu.eduadmin.modules.schedule.mapper.ScheduleLessonMapper;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class LearningServiceImpl implements LearningService {

    private final HomeworkMapper homeworkMapper;
    private final LearningRecordMapper learningRecordMapper;
    private final AttendanceMapper attendanceMapper;
    private final ScheduleLessonMapper scheduleLessonMapper;
    private final ClassStudentMapper classStudentMapper;
    private final com.pzhu.eduadmin.modules.course.mapper.ClassGroupMapper classGroupMapper;
    private final com.pzhu.eduadmin.modules.file.service.FileAssetService fileAssetService;

    @Override
    public Page<Homework> pageHomeworks(int pageNum, int pageSize) {
        return homeworkMapper.selectPage(new Page<>(pageNum, pageSize),
                new LambdaQueryWrapper<Homework>().orderByDesc(Homework::getCreateTime));
    }

    @Override
    public Homework createHomework(Homework homework) {
        if (homework.getLessonId() == null) throw new BusinessException(400, "课次ID不能为空");
        validateDeadline(homework.getDeadline());
        homeworkMapper.insert(homework);
        // E2：教师布置的作业附件绑定到作业本身，否则家长不是上传人、会被文件鉴权拒绝
        try {
            fileAssetService.bind(homework.getAttachmentUrl(),
                    com.pzhu.eduadmin.modules.file.service.FileAssetService.BIZ_HOMEWORK_ASSIGN, homework.getId());
        } catch (Exception ignored) {
            // 归属回填失败不影响布置作业
        }
        return homework;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Homework updateHomework(Homework homework) {
        if (homework == null || homework.getId() == null) {
            throw new BusinessException(400, "作业ID不能为空");
        }
        Homework existing = homeworkMapper.selectById(homework.getId());
        if (existing == null) {
            throw new BusinessException(404, "作业不存在");
        }
        validateDeadline(homework.getDeadline());
        LambdaUpdateWrapper<Homework> wrapper = new LambdaUpdateWrapper<Homework>()
                .eq(Homework::getId, homework.getId());
        boolean changed = false;
        if (homework.getContent() != null) {
            wrapper.set(Homework::getContent, homework.getContent());
            changed = true;
        }
        if (homework.getAttachmentUrl() != null) {
            wrapper.set(Homework::getAttachmentUrl, homework.getAttachmentUrl());
            changed = true;
        }
        if (homework.getDeadline() != null) {
            wrapper.set(Homework::getDeadline, homework.getDeadline());
            changed = true;
        }
        if (!changed) {
            return existing;
        }
        // update(null, wrapper) 不触发自动填充，显式刷新 update_time
        wrapper.set(Homework::getUpdateTime, LocalDateTime.now());
        if (homeworkMapper.update(null, wrapper) == 0) {
            throw new BusinessException(404, "作业不存在");
        }
        // INC-102：换附件后必须把新文件绑到作业上、把旧文件的归属摘掉。
        // 布置作业的附件家长不是上传人，可读性完全依赖 file_asset 的 biz_type/biz_id（E2）——
        // 原实现只在 createHomework 里 bind，更新时既不 bind 新文件也不解绑旧文件，
        // 结果是家长打不开换上去的新附件（无归属 → 鉴权 403），旧附件还一直被挂着不放。
        String oldUrl = existing.getAttachmentUrl();
        String newUrl = homework.getAttachmentUrl();
        if (newUrl != null && !newUrl.isBlank() && !newUrl.equals(oldUrl)) {
            try {
                fileAssetService.bind(newUrl,
                        com.pzhu.eduadmin.modules.file.service.FileAssetService.BIZ_HOMEWORK_ASSIGN,
                        homework.getId());
            } catch (Exception ignored) {
                // 归属回填失败不阻断作业更新
            }
        }
        if (oldUrl != null && !oldUrl.isBlank() && !oldUrl.equals(newUrl)) {
            try {
                fileAssetService.unbind(oldUrl,
                        com.pzhu.eduadmin.modules.file.service.FileAssetService.BIZ_HOMEWORK_ASSIGN,
                        homework.getId());
            } catch (Exception ignored) {
                // 解绑失败同样不阻断，最差是旧文件多留一段时间等人工清理
            }
        }
        return homeworkMapper.selectById(homework.getId());
    }

    /** 截止时间不得早于当前时间（创建/更新提交时校验；为空表示不限制）。 */
    private void validateDeadline(LocalDateTime deadline) {
        if (deadline != null && deadline.isBefore(LocalDateTime.now())) {
            throw new BusinessException(400, "作业截止时间不能早于当前时间");
        }
    }

    @Override
    public Homework getHomeworkById(Long id) {
        return homeworkMapper.selectById(id);
    }

    @Override
    public List<Homework> getHomeworksByLessonId(Long lessonId) {
        return homeworkMapper.selectList(
                new LambdaQueryWrapper<Homework>().eq(Homework::getLessonId, lessonId));
    }

    @Override
    public List<Homework> getHomeworksByStudentId(Long studentId) {
        Set<Long> lessonIds = studentLessonIds(studentId);
        if (lessonIds.isEmpty()) return List.of();

        return homeworkMapper.selectList(
                new LambdaQueryWrapper<Homework>()
                        .in(Homework::getLessonId, lessonIds)
                        .orderByDesc(Homework::getCreateTime));
    }

    @Override
    public Page<Homework> pageForParentStudent(Long studentId, Long lessonId, int pageNum, int pageSize) {
        LambdaQueryWrapper<Homework> wrapper = new LambdaQueryWrapper<>();
        if (lessonId != null) {
            wrapper.eq(Homework::getLessonId, lessonId);
        } else {
            Set<Long> lessonIds = studentLessonIds(studentId);
            if (lessonIds.isEmpty()) {
                return new Page<>(pageNum, pageSize);
            }
            wrapper.in(Homework::getLessonId, lessonIds);
        }
        // 明确按布置时间倒序；同一时间按 id 倒序，保证翻页不重复/不丢行
        wrapper.orderByDesc(Homework::getCreateTime).orderByDesc(Homework::getId);
        return homeworkMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
    }

    /** 解析学员所在活跃班级对应的全部课次ID集合（用于作业查询与统计） */
    private Set<Long> studentLessonIds(Long studentId) {
        Set<Long> classIds = classStudentMapper.selectList(
                        new LambdaQueryWrapper<ClassStudent>()
                                .eq(ClassStudent::getStudentId, studentId)
                                .eq(ClassStudent::getStatus, 1))
                .stream().map(ClassStudent::getClassId).collect(Collectors.toSet());
        if (classIds.isEmpty()) return Set.of();

        return scheduleLessonMapper.selectList(
                        new LambdaQueryWrapper<ScheduleLesson>().in(ScheduleLesson::getClassId, classIds))
                .stream().map(ScheduleLesson::getId).collect(Collectors.toSet());
    }

    @Override
    public Page<LearningRecord> pageLearningRecords(int pageNum, int pageSize) {
        return learningRecordMapper.selectPage(new Page<>(pageNum, pageSize),
                new LambdaQueryWrapper<LearningRecord>().orderByDesc(LearningRecord::getCreateTime));
    }

    @Override
    public LearningRecord createLearningRecord(LearningRecord record) {
        if (record.getStudentId() == null) throw new BusinessException(400, "学员ID不能为空");
        learningRecordMapper.insert(record);
        return record;
    }

    @Override
    public List<LearningRecord> getRecordsByLessonIdAndStudentId(Long lessonId, Long studentId) {
        return learningRecordMapper.selectList(
                new LambdaQueryWrapper<LearningRecord>()
                        .eq(LearningRecord::getLessonId, lessonId)
                        .eq(LearningRecord::getStudentId, studentId));
    }

    @Override
    public List<LearningRecord> getRecordsByLessonId(Long lessonId) {
        return learningRecordMapper.selectList(
                new LambdaQueryWrapper<LearningRecord>().eq(LearningRecord::getLessonId, lessonId));
    }

    @Override
    public List<LearningRecord> getRecordsByStudentId(Long studentId) {
        return learningRecordMapper.selectList(
                new LambdaQueryWrapper<LearningRecord>()
                        .eq(LearningRecord::getStudentId, studentId)
                        .orderByDesc(LearningRecord::getCreateTime));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public List<LearningRecord> batchCreateRecords(List<LearningRecord> records) {
        if (records == null || records.isEmpty()) {
            return new ArrayList<>();
        }
        List<LearningRecord> result = new ArrayList<>();
        List<LearningRecord> withLesson = new ArrayList<>();
        List<LearningRecord> withoutLesson = new ArrayList<>();
        Set<String> inputKeys = new java.util.HashSet<>();
        for (LearningRecord r : records) {
            if (r.getStudentId() == null) {
                throw new BusinessException(400, "学情记录中学员ID不能为空");
            }
            if (r.getLessonId() == null) {
                withoutLesson.add(r);
                continue;
            }
            // 批内去重：同一课次同一学员只保留第一条
            if (inputKeys.add(r.getLessonId() + ":" + r.getStudentId())) {
                withLesson.add(r);
            }
        }
        // 一次 IN 查询已存在记录（此前逐条 selectCount + insert，15 人班 30 次往返）
        Set<String> existingKeys = new java.util.HashSet<>();
        if (!withLesson.isEmpty()) {
            Set<Long> lessonIds = withLesson.stream().map(LearningRecord::getLessonId).collect(Collectors.toSet());
            Set<Long> studentIds = withLesson.stream().map(LearningRecord::getStudentId).collect(Collectors.toSet());
            learningRecordMapper.selectList(new LambdaQueryWrapper<LearningRecord>()
                            .in(LearningRecord::getLessonId, lessonIds)
                            .in(LearningRecord::getStudentId, studentIds))
                    .forEach(r -> existingKeys.add(r.getLessonId() + ":" + r.getStudentId()));
        }
        List<LearningRecord> toInsert = withLesson.stream()
                .filter(r -> !existingKeys.contains(r.getLessonId() + ":" + r.getStudentId()))
                .toList();
        if (!toInsert.isEmpty()) {
            try {
                learningRecordMapper.batchInsert(toInsert);
                result.addAll(toInsert);
            } catch (DuplicateKeyException e) {
                // 并发插入冲突：逐条兜底，最大化保留可写入记录
                for (LearningRecord r : toInsert) {
                    try {
                        learningRecordMapper.insert(r);
                        result.add(r);
                    } catch (DuplicateKeyException ignored) {
                        // 已被并发写入，跳过
                    }
                }
            }
        }
        // lessonId 为空的记录无法参与批量去重，保持原逐条写入语义
        for (LearningRecord r : withoutLesson) {
            try {
                learningRecordMapper.insert(r);
                result.add(r);
            } catch (DuplicateKeyException ignored) {
                // 并发插入冲突，跳过该条记录
            }
        }
        return result;
    }

    @Override
    public Map<String, Object> getStudentArchive(Long studentId) {
        // 1. 出勤统计（分母与仪表盘统一口径，含 1=到场,2=迟到,3=请假,4=缺勤）
        List<Attendance> attendances = attendanceMapper.selectList(
                new LambdaQueryWrapper<Attendance>().eq(Attendance::getStudentId, studentId));
        long present = attendances.stream().filter(a -> a.getStatus() != null && (a.getStatus() == 1 || a.getStatus() == 2)).count();
        long total = attendances.stream().filter(a -> a.getStatus() != null && (a.getStatus() == 1 || a.getStatus() == 2 || a.getStatus() == 3 || a.getStatus() == 4)).count();
        double attRate = total == 0 ? 0.0 : Math.round((double) present / total * 100.0) / 100.0;

        // 2. 作业：总数用 count 查询统计，展示列表限制 50 条
        Set<Long> lessonIds = studentLessonIds(studentId);
        long totalHomeworks = lessonIds.isEmpty() ? 0L : homeworkMapper.selectCount(
                new LambdaQueryWrapper<Homework>().in(Homework::getLessonId, lessonIds));
        List<Homework> homeworks = lessonIds.isEmpty() ? List.of() : homeworkMapper.selectList(
                new LambdaQueryWrapper<Homework>()
                        .in(Homework::getLessonId, lessonIds)
                        .orderByDesc(Homework::getCreateTime).last("LIMIT 50"));

        // 3. 学习记录（点评）：总数用 count 查询统计，展示列表限制 50 条
        long totalRecords = learningRecordMapper.selectCount(
                new LambdaQueryWrapper<LearningRecord>()
                        .eq(LearningRecord::getStudentId, studentId));
        List<LearningRecord> records = learningRecordMapper.selectList(
                new LambdaQueryWrapper<LearningRecord>()
                        .eq(LearningRecord::getStudentId, studentId)
                        .orderByDesc(LearningRecord::getCreateTime).last("LIMIT 50"));

        Map<String, Object> archive = new LinkedHashMap<>();
        archive.put("attendanceRate", attRate);
        // 与到课率分母保持一致（统计 status IN 1,2,3,4，M11 统一口径），避免前端总数与比率口径不符
        archive.put("totalAttendance", total);
        archive.put("totalHomeworks", totalHomeworks);
        archive.put("totalRecords", totalRecords);
        archive.put("homeworks", homeworks);
        archive.put("records", records);
        return archive;
    }

    @Override
    public void verifyTeacherStudentAccess(Long teacherId, Long studentId) {
        // 查找学员所在的活跃班级
        List<Long> studentClassIds = classStudentMapper.selectList(
                new LambdaQueryWrapper<ClassStudent>()
                        .eq(ClassStudent::getStudentId, studentId)
                        .eq(ClassStudent::getStatus, 1))
                .stream().map(ClassStudent::getClassId).collect(Collectors.toList());
        if (studentClassIds.isEmpty()) {
            throw new BusinessException(403, "该学员不在任何活跃班级中");
        }
        // 只认“当前任课关系”：班级 current teacher_id，而不是历史上过任何一节课
        Long matchCount = classGroupMapper.selectCount(
                new LambdaQueryWrapper<com.pzhu.eduadmin.modules.course.entity.ClassGroup>()
                        .in(com.pzhu.eduadmin.modules.course.entity.ClassGroup::getId, studentClassIds)
                        .eq(com.pzhu.eduadmin.modules.course.entity.ClassGroup::getTeacherId, teacherId)
                        .eq(com.pzhu.eduadmin.modules.course.entity.ClassGroup::getStatus, 1));
        if (matchCount == null || matchCount == 0) {
            throw new BusinessException(403, "该学员不属于您当前任课的班级，无法查看");
        }
    }
}
