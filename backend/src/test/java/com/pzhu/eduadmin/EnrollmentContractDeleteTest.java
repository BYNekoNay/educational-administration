package com.pzhu.eduadmin;

import com.pzhu.eduadmin.modules.enrollment.entity.EnrollmentContract;
import com.pzhu.eduadmin.modules.enrollment.mapper.EnrollmentContractMapper;
import com.pzhu.eduadmin.modules.enrollment.mapper.EnrollmentMapper;
import com.pzhu.eduadmin.modules.enrollment.service.ContractPdfService;
import com.pzhu.eduadmin.modules.enrollment.service.EnrollmentContractService;
import com.pzhu.eduadmin.modules.file.service.FileAssetService;
import com.pzhu.eduadmin.modules.file.service.FileStorageService;
import com.pzhu.eduadmin.common.EntityNameResolver;
import com.pzhu.eduadmin.modules.statistics.service.OperationLogService;
import com.pzhu.eduadmin.modules.student.mapper.ParentStudentMapper;
import com.pzhu.eduadmin.modules.student.mapper.StudentMapper;
import com.pzhu.eduadmin.modules.user.mapper.UserMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("待签合同删除释放附件")
class EnrollmentContractDeleteTest {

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

    @Test
    @DisplayName("删除待签合同同步 releaseBiz 释放附件归属")
    void deletePendingContractReleasesFileAsset() {
        EnrollmentContract contract = new EnrollmentContract();
        contract.setId(88L);
        contract.setEnrollmentId(66L);
        contract.setStatus(1);
        when(contractMapper.selectById(88L)).thenReturn(contract);

        EnrollmentContractService service = new EnrollmentContractService(contractMapper, enrollmentMapper,
                studentMapper, parentStudentMapper, fileAssetService, fileStorageService,
                contractPdfService, operationLogService, userMapper, nameResolver);

        service.delete(66L, 88L);

        verify(contractMapper).deleteById(88L);
        verify(fileAssetService).releaseBiz(FileAssetService.BIZ_ENROLLMENT_CONTRACT, 88L);
    }
}