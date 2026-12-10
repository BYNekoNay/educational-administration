package com.pzhu.eduadmin.modules.enrollment.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.modules.enrollment.dto.EnrollmentContractRequest;
import com.pzhu.eduadmin.modules.enrollment.entity.Enrollment;
import com.pzhu.eduadmin.modules.enrollment.entity.EnrollmentContract;
import com.pzhu.eduadmin.modules.enrollment.mapper.EnrollmentContractMapper;
import com.pzhu.eduadmin.modules.enrollment.mapper.EnrollmentMapper;
import com.pzhu.eduadmin.modules.file.entity.FileAsset;
import com.pzhu.eduadmin.modules.file.service.FileAssetService;
import com.pzhu.eduadmin.modules.student.entity.Student;
import com.pzhu.eduadmin.modules.student.mapper.ParentStudentMapper;
import com.pzhu.eduadmin.modules.student.mapper.StudentMapper;
import com.pzhu.eduadmin.common.EntityNameResolver;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.List;

/** 报名合同/协议归档服务。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EnrollmentContractService {

    private final EnrollmentContractMapper contractMapper;
    private final EnrollmentMapper enrollmentMapper;
    private final StudentMapper studentMapper;
    private final ParentStudentMapper parentStudentMapper;
    private final FileAssetService fileAssetService;
    private final EntityNameResolver nameResolver;

    public List<EnrollmentContract> listByEnrollment(Long enrollmentId) {
        Enrollment enrollment = enrollmentMapper.selectById(enrollmentId);
        if (enrollment == null) throw new BusinessException(404, "报名记录不存在");
        List<EnrollmentContract> list = contractMapper.selectList(
                new LambdaQueryWrapper<EnrollmentContract>()
                        .eq(EnrollmentContract::getEnrollmentId, enrollmentId)
                        .orderByDesc(EnrollmentContract::getId));
        fillDisplay(list);
        return list;
    }

    public List<EnrollmentContract> listByParent(Long parentUserId, Long studentId) {
        // 兼容历史数据：按报名 parent_user_id 或家长-学员绑定关系均可查看
        List<Long> boundStudentIds = parentStudentMapper.selectList(
                        new LambdaQueryWrapper<com.pzhu.eduadmin.modules.student.entity.ParentStudent>()
                                .eq(com.pzhu.eduadmin.modules.student.entity.ParentStudent::getParentUserId, parentUserId))
                .stream().map(com.pzhu.eduadmin.modules.student.entity.ParentStudent::getStudentId)
                .filter(java.util.Objects::nonNull).toList();
        List<Enrollment> enrollments = enrollmentMapper.selectList(
                new LambdaQueryWrapper<Enrollment>()
                        .and(w -> {
                            w.eq(Enrollment::getParentUserId, parentUserId);
                            if (!boundStudentIds.isEmpty()) {
                                w.or().in(Enrollment::getStudentId, boundStudentIds);
                            }
                        })
                        .eq(studentId != null, Enrollment::getStudentId, studentId));
        if (enrollments.isEmpty()) return List.of();
        List<Long> ids = enrollments.stream().map(Enrollment::getId).toList();
        List<EnrollmentContract> list = contractMapper.selectList(
                new LambdaQueryWrapper<EnrollmentContract>()
                        .in(EnrollmentContract::getEnrollmentId, ids)
                        .orderByDesc(EnrollmentContract::getId));
        fillDisplay(list);
        return list;
    }

    @Transactional(rollbackFor = Exception.class)
    public EnrollmentContract create(Long enrollmentId, EnrollmentContractRequest request, Long uploaderId) {
        Enrollment enrollment = enrollmentMapper.selectById(enrollmentId);
        if (enrollment == null) throw new BusinessException(404, "报名记录不存在");
        if (request == null || !StringUtils.hasText(request.getFileUrl())) {
            throw new BusinessException(400, "合同附件不能为空，请先上传文件");
        }
        EnrollmentContract contract = new EnrollmentContract();
        contract.setEnrollmentId(enrollmentId);
        contract.setStudentId(enrollment.getStudentId());
        contract.setFileUrl(request.getFileUrl());
        contract.setFileName(resolveFileName(request));
        contract.setStatus(request.getStatus() != null ? validateStatus(request.getStatus()) : 1);
        contract.setRemark(request.getRemark());
        contract.setUploaderId(uploaderId);
        if (contract.getStatus() >= 2) contract.setSignedTime(LocalDateTime.now());
        contractMapper.insert(contract);
        fileAssetService.bind(contract.getFileUrl(), FileAssetService.BIZ_ENROLLMENT_CONTRACT, contract.getId());
        return getWithDisplay(contract);
    }

    @Transactional(rollbackFor = Exception.class)
    public EnrollmentContract updateStatus(Long enrollmentId, Long contractId, EnrollmentContractRequest request) {
        EnrollmentContract contract = contractMapper.selectById(contractId);
        if (contract == null || !enrollmentId.equals(contract.getEnrollmentId())) {
            throw new BusinessException(404, "合同不存在");
        }
        if (request != null) {
            if (request.getStatus() != null) {
                int status = validateStatus(request.getStatus());
                contract.setStatus(status);
                if (status >= 2 && contract.getSignedTime() == null) {
                    contract.setSignedTime(LocalDateTime.now());
                }
            }
            if (request.getRemark() != null) contract.setRemark(request.getRemark());
        }
        contractMapper.updateById(contract);
        return getWithDisplay(contract);
    }

    @Transactional(rollbackFor = Exception.class)
    public void delete(Long enrollmentId, Long contractId) {
        EnrollmentContract contract = contractMapper.selectById(contractId);
        if (contract == null || !enrollmentId.equals(contract.getEnrollmentId())) {
            throw new BusinessException(404, "合同不存在");
        }
        contractMapper.deleteById(contractId);
    }

    private int validateStatus(Integer status) {
        if (status == null || status < 1 || status > 3) {
            throw new BusinessException(400, "合同状态仅支持 1-待签署、2-已签署、3-已归档");
        }
        return status;
    }

    private String resolveFileName(EnrollmentContractRequest request) {
        if (StringUtils.hasText(request.getFileName())) return request.getFileName();
        String storedName = storedNameOf(request.getFileUrl());
        if (storedName != null) {
            FileAsset asset = fileAssetService.findByStoredName(storedName);
            if (asset != null && StringUtils.hasText(asset.getOriginalName())) {
                return asset.getOriginalName();
            }
        }
        return "报名合同";
    }

    private String storedNameOf(String fileUrl) {
        if (!StringUtils.hasText(fileUrl)) return null;
        int idx = fileUrl.lastIndexOf('/');
        return idx >= 0 ? fileUrl.substring(idx + 1) : fileUrl;
    }

    private EnrollmentContract getWithDisplay(EnrollmentContract contract) {
        fillDisplay(List.of(contract));
        return contract;
    }

    private void fillDisplay(List<EnrollmentContract> list) {
        if (list == null || list.isEmpty()) return;
        for (EnrollmentContract c : list) {
            if (c.getStudentId() != null) {
                Student student = studentMapper.selectById(c.getStudentId());
                c.setStudentName(student != null ? student.getName() : "");
            }
            Enrollment enrollment = enrollmentMapper.selectById(c.getEnrollmentId());
            if (enrollment != null && enrollment.getCourseId() != null) {
                c.setCourseId(enrollment.getCourseId());
                try {
                    c.setCourseName(nameResolver.getCourseName(enrollment.getCourseId()));
                } catch (Exception ignored) {
                    c.setCourseName("");
                }
            }
        }
    }
}
