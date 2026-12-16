package com.pzhu.eduadmin;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.modules.exam.entity.ExamLevel;
import com.pzhu.eduadmin.modules.exam.entity.ExamSignup;
import com.pzhu.eduadmin.modules.exam.mapper.ExamLevelMapper;
import com.pzhu.eduadmin.modules.exam.mapper.ExamSignupMapper;
import com.pzhu.eduadmin.modules.exam.service.ExamServiceImpl;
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

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 考级发证（V16）单元测试：状态机、参数校验、CAS。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("考级电子证书颁发")
class ExamCertificateTest {

    @Mock private ExamLevelMapper examLevelMapper;
    @Mock private ExamSignupMapper examSignupMapper;
    @Mock private StudentMapper studentMapper;
    @Mock private com.pzhu.eduadmin.modules.file.service.FileAssetService fileAssetService;
    @Mock private com.pzhu.eduadmin.modules.statistics.service.OperationLogService operationLogService;

    private ExamServiceImpl service;

    @BeforeAll
    static void initLambdaCache() {
        MybatisConfiguration cfg = new MybatisConfiguration();
        MapperBuilderAssistant asst = new MapperBuilderAssistant(cfg, "");
        TableInfoHelper.initTableInfo(asst, ExamSignup.class);
        TableInfoHelper.initTableInfo(asst, ExamLevel.class);
    }

    @BeforeEach
    void setUp() {
        service = new ExamServiceImpl(examLevelMapper, examSignupMapper, studentMapper,
                fileAssetService, operationLogService);
    }

    private ExamSignup signup(Integer status) {
        ExamSignup s = new ExamSignup();
        s.setId(1L);
        s.setExamId(10L);
        s.setStudentId(5L);
        s.setStatus(status);
        // V43：已考试/已发证记录必须有及格成绩，否则无法发证
        if (status != null && status >= 2) {
            s.setScore(new java.math.BigDecimal("85"));
        }
        return s;
    }

    @Test
    @DisplayName("已考试(status=2)发证：状态置 3 并记录发证时间")
    void issueCertificate_fromExamined() {
        // 连续打桩：第一次读 = 发证前快照(status=2)，第二次读 = CAS 更新后的记录
        ExamSignup updated = signup(3);
        updated.setCertificateNo("MZ2026-YJ-001");
        updated.setExamId(10L);
        updated.setStudentId(5L);
        when(examSignupMapper.selectById(1L)).thenReturn(signup(2), updated);
        when(examSignupMapper.update(any(), any())).thenReturn(1);
        ExamLevel level = new ExamLevel();
        level.setId(10L);
        level.setName("美术考级");
        level.setLevelName("一级");
        when(examLevelMapper.selectList(any())).thenReturn(List.of(level));
        lenient().when(studentMapper.selectList(any())).thenReturn(List.of());

        ExamSignup result = service.issueCertificate(1L, " MZ2026-YJ-001 ", null);

        assertThat(result.getStatus()).isEqualTo(3);
        assertThat(result.getCertificateNo()).isEqualTo("MZ2026-YJ-001");
        assertThat(result.getExamName()).isEqualTo("美术考级 - 一级");
        // 发证时间与状态置 3 通过 UPDATE 落库（mock 不回写实体，验证 SQL set 片段）
        org.mockito.ArgumentCaptor<com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper>
                captor = org.mockito.ArgumentCaptor.forClass(
                        com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper.class);
        org.mockito.Mockito.verify(examSignupMapper).update(eq(null), captor.capture());
        String sqlSet = captor.getValue().getSqlSet();
        assertThat(sqlSet).contains("certificate_issued_at=").contains("status=").contains("certificate_no=");
        // 状态置 3（占位符后的参数值表里应有 Integer 3）
        assertThat(captor.getValue().getParamNameValuePairs().containsValue(3)).isTrue();
    }

    @Test
    @DisplayName("已报名(status=1)未录成绩：不允许直接发证 409")
    void issueCertificate_rejectsUnexamined() {
        when(examSignupMapper.selectById(1L)).thenReturn(signup(1));

        assertThatThrownBy(() -> service.issueCertificate(1L, "NO-001", null))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("尚未录入考试成绩");
    }

    @Test
    @DisplayName("已发证(status=3)换证：允许更新证书文件")
    void issueCertificate_reissueAllowed() {
        ExamSignup updated = signup(3);
        updated.setCertificateFileUrl("/api/files/d4e5f60718293a4b5c6d7e8f012abcd4.pdf");
        updated.setExamId(10L);
        updated.setStudentId(5L);
        when(examSignupMapper.selectById(1L)).thenReturn(signup(3), updated);
        when(examSignupMapper.update(any(), any())).thenReturn(1);
        when(examLevelMapper.selectList(any())).thenReturn(List.of());
        lenient().when(studentMapper.selectList(any())).thenReturn(List.of());

        ExamSignup result = service.issueCertificate(1L, null,
                "/api/files/d4e5f60718293a4b5c6d7e8f012abcd4.pdf");

        assertThat(result.getStatus()).isEqualTo(3);
        assertThat(result.getCertificateFileUrl()).contains(".pdf");
    }

    @Test
    @DisplayName("编号与文件全空：400")
    void issueCertificate_requiresNoOrFile() {
        when(examSignupMapper.selectById(1L)).thenReturn(signup(2));

        assertThatThrownBy(() -> service.issueCertificate(1L, "  ", " "))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("至少填写一项");
    }

    @Test
    @DisplayName("证书文件非本系统路径：400（防外链/越权注入）")
    void issueCertificate_rejectsExternalFileUrl() {
        when(examSignupMapper.selectById(1L)).thenReturn(signup(2));

        assertThatThrownBy(() -> service.issueCertificate(1L, "NO-1", "http://evil.com/cert.pdf"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("/api/files/");
    }

    @Test
    @DisplayName("CAS 失败（状态已被并发变更）：409")
    void issueCertificate_casConflict() {
        when(examSignupMapper.selectById(1L)).thenReturn(signup(2));
        when(examSignupMapper.update(any(), any())).thenReturn(0);

        assertThatThrownBy(() -> service.issueCertificate(1L, "NO-1", null))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("状态已变更");
    }

    @Test
    @DisplayName("证书编号超长：400")
    void issueCertificate_rejectsOverlongNo() {
        when(examSignupMapper.selectById(1L)).thenReturn(signup(2));
        String longNo = "X".repeat(61);

        assertThatThrownBy(() -> service.issueCertificate(1L, longNo, null))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("60");
    }

    @Test
    @DisplayName("状态机收紧（1C）：普通编辑禁止将已报名直接置为已发证(3)，必须走证书端点")
    void updateSignup_cannotSetIssuedDirectly() {
        when(examSignupMapper.selectById(1L)).thenReturn(signup(1));
        ExamSignup req = new ExamSignup();
        req.setId(1L);
        req.setStatus(3);

        assertThatThrownBy(() -> service.updateExamSignup(req))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("颁发证书");
        // 校验失败不产生任何写入
        org.mockito.Mockito.verify(examSignupMapper, org.mockito.Mockito.never())
                .update(any(), org.mockito.ArgumentMatchers.any(com.baomidou.mybatisplus.core.conditions.Wrapper.class));
    }

    @Test
    @DisplayName("状态机收紧（1C）：普通编辑仅允许 1→2（录入考试成绩）")
    void updateSignup_allowsOnlyMarkExamined() {
        when(examSignupMapper.selectById(1L)).thenReturn(signup(1));
        when(examSignupMapper.update(any(), any())).thenReturn(1);
        ExamSignup req = new ExamSignup();
        req.setId(1L);
        req.setStatus(2);
        req.setScore(new java.math.BigDecimal("88"));

        ExamSignup result = service.updateExamSignup(req);
        assertThat(result).isNotNull();
        verify(examSignupMapper).update(any(), any());
    }
}
