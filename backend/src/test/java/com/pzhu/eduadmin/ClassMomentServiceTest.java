package com.pzhu.eduadmin;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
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
import com.pzhu.eduadmin.modules.learning.service.ClassMomentServiceImpl;
import com.pzhu.eduadmin.modules.schedule.mapper.ScheduleLessonMapper;
import com.pzhu.eduadmin.security.LoginUser;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 课堂瞬间服务测试：client_token 幂等、授课归属、图片归属绑定、家长班级过滤、隐藏权限。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("课堂瞬间服务")
class ClassMomentServiceTest {

    private static final Long TEACHER_ID = 4L;
    private static final Long CLASS_ID = 1L;

    @Mock private ClassMomentMapper classMomentMapper;
    @Mock private ClassGroupMapper classGroupMapper;
    @Mock private ClassStudentMapper classStudentMapper;
    @Mock private ScheduleLessonMapper scheduleLessonMapper;
    @Mock private FileAssetService fileAssetService;
    @Mock private EntityNameResolver nameResolver;

    private ClassMomentServiceImpl service;

    @BeforeAll
    static void initLambdaCache() {
        MybatisConfiguration cfg = new MybatisConfiguration();
        MapperBuilderAssistant asst = new MapperBuilderAssistant(cfg, "");
        TableInfoHelper.initTableInfo(asst, ClassMoment.class);
        TableInfoHelper.initTableInfo(asst, ClassStudent.class);
    }

    @BeforeEach
    void setUp() {
        service = new ClassMomentServiceImpl(classMomentMapper, classGroupMapper, classStudentMapper,
                scheduleLessonMapper, fileAssetService, nameResolver, new ObjectMapper());
        ClassGroup group = new ClassGroup();
        group.setId(CLASS_ID);
        group.setClassName("美术周末A班");
        group.setTeacherId(TEACHER_ID);
        when(classGroupMapper.selectById(CLASS_ID)).thenReturn(group);
        when(classGroupMapper.selectBatchIds(any())).thenReturn(List.of(group));
        when(nameResolver.getUserDisplayName(any())).thenReturn("张老师");
    }

    private LoginUser user(Long id, String role) {
        return new LoginUser(id, "user-" + id, role);
    }

    private ClassMomentCreateRequest request(String token, List<String> images) {
        ClassMomentCreateRequest request = new ClassMomentCreateRequest();
        request.setClassId(CLASS_ID);
        request.setContent("今天孩子们完成了秋色主题创作");
        request.setImageUrls(images);
        request.setClientToken(token);
        return request;
    }

    @Test
    @DisplayName("client_token 命中已有记录 — 直接返回，不重复插入/绑定")
    void create_IdempotentByClientToken() {
        ClassMoment existing = new ClassMoment();
        existing.setId(9L);
        existing.setClassId(CLASS_ID);
        existing.setTeacherId(TEACHER_ID);
        when(classMomentMapper.selectOne(any())).thenReturn(existing);

        ClassMoment result = service.create(request("token-1", List.of("/api/files/a.jpg")), user(TEACHER_ID, "TEACHER"));

        assertThat(result.getId()).isEqualTo(9L);
        verify(classMomentMapper, never()).insert(any(ClassMoment.class));
        verify(fileAssetService, never()).bind(any(), any(), any());
    }

    @Test
    @DisplayName("V51：client_token 幂等查询按当前教师归属隔离")
    void create_ClientTokenScopedByTeacher() {
        when(classMomentMapper.selectOne(any())).thenReturn(null);
        when(classMomentMapper.insert(any(ClassMoment.class))).thenAnswer(inv -> {
            inv.getArgument(0, ClassMoment.class).setId(101L);
            return 1;
        });

        service.create(request("token-cross-teacher", List.of("/api/files/a.jpg")),
                user(TEACHER_ID, "TEACHER"));

        ArgumentCaptor<com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper> captor =
                ArgumentCaptor.forClass(com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper.class);
        verify(classMomentMapper).selectOne(captor.capture());
        assertThat(captor.getValue().getSqlSegment()).contains("teacher_id");
    }

    @Test
    @DisplayName("发布成功 — 图片回填 file_asset 归属为 CLASS_MOMENT")
    void create_BindsImagesToFileAsset() {
        when(classMomentMapper.selectOne(any())).thenReturn(null);
        when(classMomentMapper.insert(any(ClassMoment.class))).thenAnswer(inv -> {
            inv.getArgument(0, ClassMoment.class).setId(100L);
            return 1;
        });

        ClassMoment result = service.create(request("token-2",
                List.of("/api/files/a.jpg", "/api/files/b.jpg")), user(TEACHER_ID, "TEACHER"));

        assertThat(result.getId()).isEqualTo(100L);
        assertThat(result.getImageUrls()).contains("a.jpg").contains("b.jpg");
        verify(fileAssetService).bind("/api/files/a.jpg", FileAssetService.BIZ_CLASS_MOMENT, 100L);
        verify(fileAssetService).bind("/api/files/b.jpg", FileAssetService.BIZ_CLASS_MOMENT, 100L);
    }

    @Test
    @DisplayName("非本班教师发布 — 403")
    void create_NotClassTeacher_Forbidden() {
        ClassGroup group = new ClassGroup();
        group.setId(CLASS_ID);
        group.setTeacherId(9L);
        when(classGroupMapper.selectById(CLASS_ID)).thenReturn(group);

        assertThatThrownBy(() -> service.create(request("token-3", List.of("/api/files/a.jpg")),
                user(TEACHER_ID, "TEACHER")))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getCode()).isEqualTo(403));
    }

    @Test
    @DisplayName("家长列表 — 仅返回在读班级的正常状态瞬间")
    void listForParentStudent_FiltersActiveClasses() {
        ClassStudent membership = new ClassStudent();
        membership.setClassId(CLASS_ID);
        membership.setStudentId(5L);
        membership.setStatus(1);
        when(classStudentMapper.selectList(any())).thenReturn(List.of(membership));
        ClassMoment moment = new ClassMoment();
        moment.setId(1L);
        moment.setClassId(CLASS_ID);
        moment.setTeacherId(TEACHER_ID);
        moment.setStatus(1);
        when(classMomentMapper.selectList(any())).thenReturn(List.of(moment));

        List<ClassMoment> result = service.listForParentStudent(5L);

        assertThat(result).hasSize(1);
        assertThat(result.get(0).getClassName()).isEqualTo("美术周末A班");
        ArgumentCaptor<com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper> captor =
                ArgumentCaptor.forClass(com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper.class);
        verify(classMomentMapper).selectList(captor.capture());
        assertThat(captor.getValue().getSqlSegment()).contains("status");
    }

    @Test
    @DisplayName("隐藏他人发布的瞬间 — 403；本人可隐藏")
    void hide_OnlyPublisherOrAdmin() {
        ClassMoment moment = new ClassMoment();
        moment.setId(1L);
        moment.setTeacherId(9L);
        moment.setStatus(1);
        when(classMomentMapper.selectById(1L)).thenReturn(moment);

        assertThatThrownBy(() -> service.hide(1L, user(TEACHER_ID, "TEACHER")))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getCode()).isEqualTo(403));

        service.hide(1L, user(9L, "TEACHER"));
        verify(classMomentMapper, times(1)).updateById(any(ClassMoment.class));
        assertThat(moment.getStatus()).isEqualTo(2);

        service.hide(1L, user(1L, "SUPER_ADMIN"));
        verify(classMomentMapper, times(2)).updateById(any(ClassMoment.class));
    }
}
