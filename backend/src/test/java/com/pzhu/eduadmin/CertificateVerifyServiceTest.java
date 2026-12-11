package com.pzhu.eduadmin;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.pzhu.eduadmin.modules.exam.dto.CertificateVerifyVO;
import com.pzhu.eduadmin.modules.exam.entity.ExamLevel;
import com.pzhu.eduadmin.modules.exam.entity.ExamSignup;
import com.pzhu.eduadmin.modules.exam.mapper.ExamLevelMapper;
import com.pzhu.eduadmin.modules.exam.mapper.ExamSignupMapper;
import com.pzhu.eduadmin.modules.exam.service.CertificateVerifyService;
import com.pzhu.eduadmin.modules.student.entity.Student;
import com.pzhu.eduadmin.modules.student.mapper.StudentMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * 证书真伪校验：仅有效证书返回脱敏信息，未命中/参数为空统一 valid=false。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("证书真伪校验")
class CertificateVerifyServiceTest {

    @Mock private ExamSignupMapper examSignupMapper;
    @Mock private ExamLevelMapper examLevelMapper;
    @Mock private StudentMapper studentMapper;

    private CertificateVerifyService service;

    @BeforeAll
    static void initLambdaCache() {
        MybatisConfiguration cfg = new MybatisConfiguration();
        MapperBuilderAssistant asst = new MapperBuilderAssistant(cfg, "");
        TableInfoHelper.initTableInfo(asst, ExamSignup.class);
        TableInfoHelper.initTableInfo(asst, ExamLevel.class);
        TableInfoHelper.initTableInfo(asst, Student.class);
    }

    @BeforeEach
    void setUp() {
        service = new CertificateVerifyService(examSignupMapper, examLevelMapper, studentMapper);
    }

    @Test
    @DisplayName("有效证书：返回脱敏姓名、项目/级别/发证日期与有效状态")
    void verify_validCertificateReturnsMaskedInfo() {
        ExamSignup signup = new ExamSignup();
        signup.setId(1L);
        signup.setExamId(10L);
        signup.setStudentId(5L);
        signup.setStatus(3);
        signup.setCertificateNo("MZ2026-YJ-001");
        signup.setCertificateIssuedAt(LocalDateTime.of(2026, 12, 1, 10, 30));
        when(examSignupMapper.selectList(any())).thenReturn(List.of(signup));

        Student student = new Student();
        student.setId(5L);
        student.setName("张小明");
        when(studentMapper.selectById(5L)).thenReturn(student);

        ExamLevel level = new ExamLevel();
        level.setId(10L);
        level.setName("美术考级");
        level.setLevelName("一级");
        when(examLevelMapper.selectById(10L)).thenReturn(level);

        CertificateVerifyVO vo = service.verify(" MZ2026-YJ-001 ");

        assertThat(vo.isValid()).isTrue();
        assertThat(vo.getValidStatus()).isEqualTo("有效");
        assertThat(vo.getStudentName()).isEqualTo("张*明");
        assertThat(vo.getExamName()).isEqualTo("美术考级");
        assertThat(vo.getLevelName()).isEqualTo("一级");
        assertThat(vo.getIssueDate()).isEqualTo(LocalDate.of(2026, 12, 1));
    }

    @Test
    @DisplayName("无效证书编号：valid=false 且不返回任何证书信息")
    void verify_unknownCertificateReturnsInvalid() {
        when(examSignupMapper.selectList(any())).thenReturn(List.of());

        CertificateVerifyVO vo = service.verify("NOT-EXIST");

        assertThat(vo.isValid()).isFalse();
        assertThat(vo.getValidStatus()).isEqualTo("无效");
        assertThat(vo.getStudentName()).isNull();
        assertThat(vo.getExamName()).isNull();
        assertThat(vo.getLevelName()).isNull();
        assertThat(vo.getIssueDate()).isNull();
    }

    @Test
    @DisplayName("空编号：valid=false，不查询数据库")
    void verify_blankCertificateReturnsInvalid() {
        CertificateVerifyVO vo = service.verify("  ");

        assertThat(vo.isValid()).isFalse();
        org.mockito.Mockito.verifyNoInteractions(examSignupMapper);
    }
}
