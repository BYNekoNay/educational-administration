package com.pzhu.eduadmin.modules.learning.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.common.EntityNameResolver;
import com.pzhu.eduadmin.modules.course.entity.ClassGroup;
import com.pzhu.eduadmin.modules.course.entity.ClassStudent;
import com.pzhu.eduadmin.modules.course.mapper.ClassGroupMapper;
import com.pzhu.eduadmin.modules.course.mapper.ClassStudentMapper;
import com.pzhu.eduadmin.modules.file.service.FileAssetService;
import com.pzhu.eduadmin.modules.learning.dto.ClassMomentCreateRequest;
import com.pzhu.eduadmin.modules.learning.entity.ClassMoment;
import com.pzhu.eduadmin.modules.learning.mapper.ClassMomentMapper;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;
import com.pzhu.eduadmin.modules.schedule.mapper.ScheduleLessonMapper;
import com.pzhu.eduadmin.security.LoginUser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/** 课堂瞬间服务实现（V21） */
@Slf4j
@Service
@RequiredArgsConstructor
public class ClassMomentServiceImpl implements ClassMomentService {

    private static final int MAX_IMAGES = 9;
    private static final int STATUS_NORMAL = 1;
    private static final int STATUS_HIDDEN = 2;

    private final ClassMomentMapper classMomentMapper;
    private final ClassGroupMapper classGroupMapper;
    private final ClassStudentMapper classStudentMapper;
    private final ScheduleLessonMapper scheduleLessonMapper;
    private final FileAssetService fileAssetService;
    private final EntityNameResolver nameResolver;
    private final ObjectMapper objectMapper;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ClassMoment create(ClassMomentCreateRequest request, LoginUser user) {
        ClassGroup group = classGroupMapper.selectById(request.getClassId());
        if (group == null) {
            throw new BusinessException(404, "班级不存在");
        }
        ScheduleLesson lesson = null;
        if (request.getLessonId() != null) {
            lesson = scheduleLessonMapper.selectById(request.getLessonId());
            if (lesson == null) {
                throw new BusinessException(404, "课次不存在");
            }
            if (!Objects.equals(lesson.getClassId(), request.getClassId())) {
                throw new BusinessException(400, "课次不属于该班级");
            }
        }
        verifyTeacherAccess(user, group, lesson);

        List<String> images = normalizeImages(request.getImageUrls());
        boolean hasContent = request.getContent() != null && !request.getContent().isBlank();
        if (!hasContent && images.isEmpty()) {
            throw new BusinessException(400, "正文与图片至少填写一项");
        }

        // 幂等：client_token 命中有效记录直接返回（HTTP 200），不重复插入
        String clientToken = request.getClientToken() != null && !request.getClientToken().isBlank()
                ? request.getClientToken().trim() : null;
        if (clientToken != null) {
            ClassMoment existing = findByClientToken(clientToken, user);
            if (existing != null) {
                fillDisplayNames(List.of(existing));
                return existing;
            }
        }

        ClassMoment moment = new ClassMoment();
        moment.setClassId(request.getClassId());
        moment.setLessonId(request.getLessonId());
        moment.setTeacherId(user.getUserId());
        moment.setContent(hasContent ? request.getContent().trim() : null);
        moment.setImageUrls(images.isEmpty() ? null : toJson(images));
        moment.setClientToken(clientToken);
        moment.setStatus(STATUS_NORMAL);
        try {
            classMomentMapper.insert(moment);
        } catch (DuplicateKeyException e) {
            // 并发连点：同一 client_token 已有记录，返回已存在的那条（同样只认本人名下）
            ClassMoment existing = clientToken != null ? findByClientToken(clientToken, user) : null;
            if (existing != null) {
                fillDisplayNames(List.of(existing));
                return existing;
            }
            throw new BusinessException(409, "课堂瞬间发布冲突，请刷新后重试");
        }

        // 图片归属回填：下载时按 CLASS_MOMENT + moment.id 解析所在班级
        for (String url : images) {
            try {
                fileAssetService.bind(url, FileAssetService.BIZ_CLASS_MOMENT, moment.getId());
            } catch (Exception e) {
                log.warn("课堂瞬间图片归属回填失败, momentId={}, url={}", moment.getId(), url, e);
            }
        }
        fillDisplayNames(List.of(moment));
        return moment;
    }

    @Override
    public Page<ClassMoment> pageForTeacher(LoginUser user, Long classId, Long lessonId,
                                            int pageNum, int pageSize) {
        LambdaQueryWrapper<ClassMoment> wrapper = new LambdaQueryWrapper<>();
        if (isTeacher(user)) {
            wrapper.eq(ClassMoment::getTeacherId, user.getUserId());
        }
        if (classId != null) {
            wrapper.eq(ClassMoment::getClassId, classId);
        }
        if (lessonId != null) {
            wrapper.eq(ClassMoment::getLessonId, lessonId);
        }
        wrapper.orderByDesc(ClassMoment::getCreateTime).orderByDesc(ClassMoment::getId);
        Page<ClassMoment> page = classMomentMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        fillDisplayNames(page.getRecords());
        return page;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void hide(Long id, LoginUser user) {
        ClassMoment moment = classMomentMapper.selectById(id);
        if (moment == null) {
            throw new BusinessException(404, "课堂瞬间不存在");
        }
        if (isTeacher(user) && !Objects.equals(moment.getTeacherId(), user.getUserId())) {
            throw new BusinessException(403, "无权隐藏他人发布的课堂瞬间");
        }
        moment.setStatus(STATUS_HIDDEN);
        classMomentMapper.updateById(moment);
    }

    @Override
    public List<ClassMoment> listForParentStudent(Long studentId) {
        Set<Long> classIds = activeClassIds(studentId);
        if (classIds.isEmpty()) {
            return List.of();
        }
        List<ClassMoment> moments = classMomentMapper.selectList(new LambdaQueryWrapper<ClassMoment>()
                .in(ClassMoment::getClassId, classIds)
                .eq(ClassMoment::getStatus, STATUS_NORMAL)
                .orderByDesc(ClassMoment::getCreateTime)
                .orderByDesc(ClassMoment::getId)
                .last("LIMIT 100"));
        fillDisplayNames(moments);
        return moments;
    }

    @Override
    public Page<ClassMoment> pageForParentStudent(Long studentId, int pageNum, int pageSize) {
        Set<Long> classIds = activeClassIds(studentId);
        if (classIds.isEmpty()) {
            return new Page<>(pageNum, pageSize);
        }
        Page<ClassMoment> page = classMomentMapper.selectPage(new Page<>(pageNum, pageSize),
                new LambdaQueryWrapper<ClassMoment>()
                        .in(ClassMoment::getClassId, classIds)
                        .eq(ClassMoment::getStatus, STATUS_NORMAL)
                        .orderByDesc(ClassMoment::getCreateTime)
                        .orderByDesc(ClassMoment::getId));
        fillDisplayNames(page.getRecords());
        return page;
    }

    private Set<Long> activeClassIds(Long studentId) {        return classStudentMapper.selectList(new LambdaQueryWrapper<ClassStudent>()
                        .eq(ClassStudent::getStudentId, studentId)
                        .eq(ClassStudent::getStatus, 1))
                .stream().map(ClassStudent::getClassId).filter(Objects::nonNull)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private void verifyTeacherAccess(LoginUser user, ClassGroup group, ScheduleLesson lesson) {
        if (!isTeacher(user)) {
            return;
        }
        boolean ownsClass = Objects.equals(group.getTeacherId(), user.getUserId());
        boolean ownsLesson = lesson != null && Objects.equals(lesson.getTeacherId(), user.getUserId());
        if (!ownsClass && !ownsLesson) {
            throw new BusinessException(403, "无权在该班级发布课堂瞬间");
        }
    }

    private boolean isTeacher(LoginUser user) {
        return user != null && "TEACHER".equals(user.getRoleCode());
    }

    private ClassMoment findByClientToken(String clientToken, LoginUser user) {
        return classMomentMapper.selectOne(new LambdaQueryWrapper<ClassMoment>()
                .eq(ClassMoment::getClientToken, clientToken)
                .eq(isTeacher(user), ClassMoment::getTeacherId, user != null ? user.getUserId() : null)
                .last("LIMIT 1"));
    }

    private List<String> normalizeImages(List<String> urls) {
        if (urls == null || urls.isEmpty()) {
            return List.of();
        }
        LinkedHashSet<String> distinct = new LinkedHashSet<>();
        for (String url : urls) {
            if (url != null && !url.isBlank()) {
                distinct.add(url.trim());
            }
        }
        if (distinct.size() > MAX_IMAGES) {
            throw new BusinessException(400, "图片最多 9 张");
        }
        return new ArrayList<>(distinct);
    }

    private String toJson(List<String> images) {
        try {
            return objectMapper.writeValueAsString(images);
        } catch (Exception e) {
            throw new BusinessException(400, "图片列表格式错误");
        }
    }

    /** 批量回填班级名与教师名（展示用，不落库） */
    private void fillDisplayNames(List<ClassMoment> moments) {
        if (moments == null || moments.isEmpty()) {
            return;
        }
        Set<Long> classIds = moments.stream().map(ClassMoment::getClassId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, ClassGroup> groups = classIds.isEmpty() ? Collections.emptyMap()
                : classGroupMapper.selectBatchIds(classIds).stream()
                        .collect(Collectors.toMap(ClassGroup::getId, g -> g, (a, b) -> a));
        for (ClassMoment moment : moments) {
            ClassGroup group = groups.get(moment.getClassId());
            moment.setClassName(group != null ? group.getClassName() : nameResolver.getClassName(moment.getClassId()));
            moment.setTeacherName(nameResolver.getUserDisplayName(moment.getTeacherId()));
        }
    }
}
