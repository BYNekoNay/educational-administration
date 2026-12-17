package com.pzhu.eduadmin;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.common.EntityNameResolver;
import com.pzhu.eduadmin.modules.enrollment.dto.EnrollmentContractRequest;
import com.pzhu.eduadmin.modules.enrollment.entity.EnrollmentContract;
import com.pzhu.eduadmin.modules.enrollment.entity.Enrollment;
import com.pzhu.eduadmin.modules.enrollment.mapper.EnrollmentContractMapper;
import com.pzhu.eduadmin.modules.enrollment.mapper.EnrollmentMapper;
import com.pzhu.eduadmin.modules.enrollment.service.ContractPdfService;
import com.pzhu.eduadmin.modules.enrollment.service.EnrollmentContractService;
import com.pzhu.eduadmin.modules.file.service.FileAssetService;
import com.pzhu.eduadmin.modules.file.service.FileStorageService;
import com.pzhu.eduadmin.modules.statistics.service.OperationLogService;
import com.pzhu.eduadmin.modules.student.mapper.ParentStudentMapper;
import com.pzhu.eduadmin.modules.student.mapper.StudentMapper;
import com.pzhu.eduadmin.modules.user.mapper.UserMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("V52：合同状态变更条件更新 CAS")
class EnrollmentContractCasTest {

    @Mock private EnrollmentContractMapper contractMapper;
    @Mock private EnrollmentMapper enrollmentMapper;
    @Mock private StudentMapper studentMapper;
    @Mock private ParentStudentMapper parentStudentMapper;
    @Mock private FileAssetService fileAssetService;
    @Mock private FileStorageService fileStorageService;
    @Mock private ContractPdfService contractPdfService;
    @Mock private OperationLogService operationLogService;
    @Mock private UserMapper userMapper;
    @Mock private EntityNameResolver nameResolver;

    private EnrollmentContractService service;

    @BeforeAll
    static void initLambdaCache() {
        MybatisConfiguration cfg = new MybatisConfiguration();
        MapperBuilderAssistant asst = new MapperBuilderAssistant(cfg, "");
        TableInfoHelper.initTableInfo(asst, EnrollmentContract.class);
        TableInfoHelper.initTableInfo(asst, Enrollment.class);
    }

    @BeforeEach
    void setUp() {
        service = new EnrollmentContractService(contractMapper, enrollmentMapper, studentMapper,
                parentStudentMapper, fileAssetService, fileStorageService, contractPdfService,
                operationLogService, userMapper, nameResolver);
    }

    private EnrollmentContract contract(int status) {
        EnrollmentContract c = new EnrollmentContract();
        c.setId(88L);
        c.setEnrollmentId(66L);
        c.setStatus(status);
        when(contractMapper.selectById(88L)).thenReturn(c);
        return c;
    }

    @Test
    @DisplayName("updateStatus 并发状态变更导致条件更新 0 行时返回 409")
    void updateStatus_concurrentChange_returns409() {
        contract(1);
        when(contractMapper.update(any(), any())).thenReturn(0);

        assertThatThrownBy(() -> service.updateStatus(66L, 88L, new EnrollmentContractRequest()))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("合同状态已变更")
                .satisfies(ex -> assertThat(((BusinessException) ex).getCode()).isEqualTo(409));
    }

    @Test
    @DisplayName("archive 并发状态下条件更新 0 行时返回 409")
    void archive_concurrentChange_returns409() {
        contract(2);
        when(contractMapper.update(any(), any())).thenReturn(0);

        assertThatThrownBy(() -> service.archive(66L, 88L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("合同状态已变更")
                .satisfies(ex -> assertThat(((BusinessException) ex).getCode()).isEqualTo(409));
    }

    @Test
    @DisplayName("terminate 并发状态下条件更新 0 行时返回 409")
    void terminate_concurrentChange_returns409() {
        contract(2);
        when(contractMapper.update(any(), any())).thenReturn(0);

        assertThatThrownBy(() -> service.terminate(66L, 88L, "测试"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("合同状态已变更")
                .satisfies(ex -> assertThat(((BusinessException) ex).getCode()).isEqualTo(409));
    }

    @Test
    @DisplayName("delete 并发已签署导致条件删除 0 行时返回 409 且不释放附件")
    void delete_concurrentSigned_returns409() {
        contract(1);
        when(contractMapper.delete(any(LambdaQueryWrapper.class))).thenReturn(0);

        assertThatThrownBy(() -> service.delete(66L, 88L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("合同状态已变更")
                .satisfies(ex -> assertThat(((BusinessException) ex).getCode()).isEqualTo(409));
        verify(fileAssetService, never()).releaseBiz(any(), any());
    }
}