package com.pzhu.eduadmin;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.modules.exam.controller.ParentExamController;
import com.pzhu.eduadmin.modules.exam.entity.ExamSignup;
import com.pzhu.eduadmin.modules.exam.service.ExamService;
import com.pzhu.eduadmin.modules.file.service.FileStorageService;
import com.pzhu.eduadmin.modules.student.entity.ParentStudent;
import com.pzhu.eduadmin.modules.student.mapper.ParentStudentMapper;
import com.pzhu.eduadmin.security.CurrentUserHolder;
import com.pzhu.eduadmin.security.LoginUser;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

/**
 * 家长端「考级与证书」归属校验测试（1B）：
 * 家长-学员绑定 + 报名记录属于该学员，防止越权查看/下载他人证书。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("家长端考级证书归属校验")
class ParentExamControllerTest {

    @Mock private ExamService examService;
    @Mock private ParentStudentMapper parentStudentMapper;
    @Mock private FileStorageService fileStorageService;

    private ParentExamController controller;

    @BeforeAll
    static void init() {
        MybatisConfiguration cfg = new MybatisConfiguration();
        MapperBuilderAssistant asst = new MapperBuilderAssistant(cfg, "");
        TableInfoHelper.initTableInfo(asst, ParentStudent.class);
        TableInfoHelper.initTableInfo(asst, ExamSignup.class);
        CurrentUserHolder.set(new LoginUser(7L, "parent1", "PARENT"));
    }

    @AfterAll
    static void clear() {
        CurrentUserHolder.clear();
    }

    @BeforeEach
    void setUp() {
        controller = new ParentExamController(examService, parentStudentMapper, fileStorageService);
        lenient().when(parentStudentMapper.selectCount(any())).thenReturn(1L);
    }

    private ExamSignup signup(Long id, Long studentId, String certUrl) {
        ExamSignup s = new ExamSignup();
        s.setId(id);
        s.setStudentId(studentId);
        s.setCertificateFileUrl(certUrl);
        s.setCertificateNo("MZ2026-YJ-001");
        return s;
    }

    @Test
    @DisplayName("未绑定学员：403")
    void childExams_notBound() {
        when(parentStudentMapper.selectCount(any())).thenReturn(0L);

        assertThatThrownBy(() -> controller.childExams(5L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("无权访问");
    }

    @Test
    @DisplayName("已绑定：返回该学员的考级报名列表")
    void childExams_bound() {
        ExamSignup own = signup(1L, 5L, null);
        when(examService.listByStudent(5L)).thenReturn(List.of(own));

        assertThat(controller.childExams(5L).getData()).containsExactly(own);
    }

    @Test
    @DisplayName("证书下载：报名不属于该学员（拼 ID 越权）→ 403")
    void certificate_notOwned() {
        when(examService.listByStudent(5L)).thenReturn(List.of(signup(2L, 5L, "/api/files/d4e5f60718293a4b5c6d7e8f012abcd4.pdf")));

        assertThatThrownBy(() -> controller.childExamCertificate(5L, 999L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("不属于该学员");
    }

    @Test
    @DisplayName("证书下载：报名属于该学员但尚未发证 → 404")
    void certificate_notIssuedYet() {
        when(examService.listByStudent(5L)).thenReturn(List.of(signup(1L, 5L, null)));

        assertThatThrownBy(() -> controller.childExamCertificate(5L, 1L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("尚未颁发证书");
    }

    @Test
    @DisplayName("证书下载：证书 URL 非本系统路径 → 400")
    void certificate_illegalUrl() {
        when(examService.listByStudent(5L)).thenReturn(List.of(signup(1L, 5L, "http://evil.com/a.pdf")));

        assertThatThrownBy(() -> controller.childExamCertificate(5L, 1L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("非法");
    }
}
