package com.pzhu.eduadmin.modules.enrollment.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.modules.enrollment.dto.ContractSignRequest;
import com.pzhu.eduadmin.modules.enrollment.dto.EnrollmentContractRequest;
import com.pzhu.eduadmin.modules.enrollment.entity.Enrollment;
import com.pzhu.eduadmin.modules.enrollment.entity.EnrollmentContract;
import com.pzhu.eduadmin.modules.enrollment.mapper.EnrollmentContractMapper;
import com.pzhu.eduadmin.modules.enrollment.mapper.EnrollmentMapper;
import com.pzhu.eduadmin.modules.file.entity.FileAsset;
import com.pzhu.eduadmin.modules.file.service.FileAssetService;
import com.pzhu.eduadmin.modules.file.service.FileStorageService;
import com.pzhu.eduadmin.modules.statistics.service.OperationLogService;
import com.pzhu.eduadmin.modules.student.entity.ParentStudent;
import com.pzhu.eduadmin.modules.student.entity.Student;
import com.pzhu.eduadmin.modules.student.mapper.ParentStudentMapper;
import com.pzhu.eduadmin.modules.student.mapper.StudentMapper;
import com.pzhu.eduadmin.modules.user.entity.User;
import com.pzhu.eduadmin.modules.user.mapper.UserMapper;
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
    private final FileStorageService fileStorageService;
    private final ContractPdfService contractPdfService;
    private final OperationLogService operationLogService;
    private final UserMapper userMapper;
    private final EntityNameResolver nameResolver;

    /** INC-110：合同版本号取自机构配置（可选依赖，单测手工构造时为 null 则退回默认版本）。 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.pzhu.eduadmin.modules.system.service.SysConfigService sysConfigService;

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
        // V51：只按当前有效的家长-学员绑定关系查询，解绑后立即不可见，与报名/请假口径一致
        List<Long> boundStudentIds = parentStudentMapper.selectList(
                        new LambdaQueryWrapper<com.pzhu.eduadmin.modules.student.entity.ParentStudent>()
                                .eq(com.pzhu.eduadmin.modules.student.entity.ParentStudent::getParentUserId, parentUserId))
                .stream().map(com.pzhu.eduadmin.modules.student.entity.ParentStudent::getStudentId)
                .filter(java.util.Objects::nonNull).toList();
        if (boundStudentIds.isEmpty()) {
            return List.of();
        }
        List<Enrollment> enrollments = enrollmentMapper.selectList(
                new LambdaQueryWrapper<Enrollment>()
                        .in(Enrollment::getStudentId, boundStudentIds)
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
        // INC-156：报名已进入终态（驳回/失效/已退费/撤回/退班）时不再新建合同。
        // 此前可以给一条 7-已撤回的报名挂合同，家长端「待签合同」列表照样出现，
        // 签完还生成 PDF 与文件归属，形成「没有对应缴费却有一份生效合同」的对账黑洞。
        assertEnrollmentContractable(enrollment, "上传合同");
        if (request == null || !StringUtils.hasText(request.getFileUrl())) {
            throw new BusinessException(400, "合同附件不能为空，请先上传文件");
        }
        EnrollmentContract contract = new EnrollmentContract();
        contract.setEnrollmentId(enrollmentId);
        contract.setStudentId(enrollment.getStudentId());
        contract.setFileUrl(request.getFileUrl());
        contract.setFileName(resolveFileName(request));
        contract.setContractVersion(StringUtils.hasText(request.getContractVersion())
                ? request.getContractVersion() : "v1.0");
        // INC-29：上传合同时只能是「待签署(1)」。原来允许直接传 status=2/3/4，
        // 等于管理员可以手造一份「已签署」合同，跳过家长签署与 PDF 归档。
        if (request.getStatus() != null && request.getStatus() != 1) {
            throw new BusinessException(400, "新建合同状态只能为待签署(1)，签署请走家长签署流程");
        }
        contract.setStatus(1);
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
        Integer originalStatus = contract.getStatus();
        if (request != null) {
            if (request.getStatus() != null) {
                int target = validateStatus(request.getStatus());
                int current = originalStatus == null ? 1 : originalStatus;
                // INC-29：状态机单向流转，禁止回退/跳跃：
                // 1待签署 → 2已签署 → 3已归档；2 → 4已终止（退费自动终止，也允许手工终止）。
                // 3/4 为终态，任何变更一律拒绝；跨级（1→3/4）同样拒绝。
                if (target != current) {
                    boolean allowed = (current == 1 && target == 2)
                            || (current == 2 && (target == 3 || target == 4));
                    if (!allowed) {
                        throw new BusinessException(409, "合同状态不允许从 " + statusText(current)
                                + " 变更为 " + statusText(target));
                    }
                }
                contract.setStatus(target);
                if (target >= 2 && contract.getSignedTime() == null) {
                    contract.setSignedTime(LocalDateTime.now());
                }
            }
            if (request.getRemark() != null) contract.setRemark(request.getRemark());
        }
        // V52：带读取时状态做 CAS，避免并发签署/归档/终止后覆盖对方结果
        LambdaUpdateWrapper<EnrollmentContract> contractUpdate = new LambdaUpdateWrapper<EnrollmentContract>()
                .eq(EnrollmentContract::getId, contractId)
                .set(EnrollmentContract::getStatus, contract.getStatus())
                .set(EnrollmentContract::getSignedTime, contract.getSignedTime())
                .set(EnrollmentContract::getRemark, contract.getRemark());
        if (originalStatus == null) {
            contractUpdate.isNull(EnrollmentContract::getStatus);
        } else {
            contractUpdate.eq(EnrollmentContract::getStatus, originalStatus);
        }
        if (contractMapper.update(null, contractUpdate) == 0) {
            throw new BusinessException(409, "合同状态已变更，请刷新后重试");
        }
        return getWithDisplay(contract);
    }

    @Transactional(rollbackFor = Exception.class)
    public void delete(Long enrollmentId, Long contractId) {
        EnrollmentContract contract = contractMapper.selectById(contractId);
        if (contract == null || !enrollmentId.equals(contract.getEnrollmentId())) {
            throw new BusinessException(404, "合同不存在");
        }
        // INC-29：已签署及之后的状态不允许物理删除（审计链与退费凭证依赖该合同）
        if (contract.getStatus() != null && contract.getStatus() >= 2) {
            throw new BusinessException(409, "已签署/已归档的合同不可删除，如需作废请改为「已终止」");
        }
        // V52：条件删除，避免并发签署把待签合同置为已签署后仍被物理删除
        LambdaQueryWrapper<EnrollmentContract> deleteWrapper = new LambdaQueryWrapper<EnrollmentContract>()
                .eq(EnrollmentContract::getId, contractId)
                .and(w -> w.isNull(EnrollmentContract::getStatus)
                        .or().lt(EnrollmentContract::getStatus, 2));
        if (contractMapper.delete(deleteWrapper) == 0) {
            throw new BusinessException(409, "合同状态已变更，无法删除");
        }
        // 删除待签合同后同步释放其上传附件归属，避免文件永久占用上传配额与磁盘
        fileAssetService.releaseBiz(FileAssetService.BIZ_ENROLLMENT_CONTRACT, contractId);
    }

    /**
     * 家长在线阅读并签署电子合同：记录签署人/时间/IP/版本，生成 PDF 归档。
     * 重复签署幂等返回已签署记录，不重复生成文件。
     */
    @Transactional(rollbackFor = Exception.class)
    public EnrollmentContract sign(Long contractId, ContractSignRequest request, Long parentUserId,
                                   String ip, String userAgent) {
        EnrollmentContract contract = contractMapper.selectById(contractId);
        if (contract == null) {
            throw new BusinessException(404, "合同不存在");
        }
        Long bindingCount = parentStudentMapper.selectCount(new LambdaQueryWrapper<ParentStudent>()
                .eq(ParentStudent::getParentUserId, parentUserId)
                .eq(ParentStudent::getStudentId, contract.getStudentId()));
        if (bindingCount == null || bindingCount == 0) {
            throw new BusinessException(403, "无权签署该合同");
        }
        // INC-156：签署入口此前完全不读报名状态——报名被驳回/撤回/退费后，
        // 家长端列表里那条「待签署」合同依然能签，签完还生成 PDF 与文件归属，
        // 系统里就留下一份对应不到任何有效缴费的合同。
        assertEnrollmentContractable(enrollmentMapper.selectById(contract.getEnrollmentId()), "签署合同");
        Integer status = contract.getStatus();
        if (Integer.valueOf(4).equals(status)) {
            throw new BusinessException(409, "合同已终止，无法签署");
        }
        if (Integer.valueOf(3).equals(status)) {
            throw new BusinessException(409, "合同已归档，无法重复签署");
        }
        // INC-53：合同一旦被某位家长签署，就不能被另一位家长再签并覆盖签署人。
        // 原幂等条件要求「签署人 + PDF 地址」同时非空，PDF 生成失败的中间态（status=2、signerId 有值、
        // PDF 为空）会让第二位家长直接续签，把签署人/IP/时间全部改写成自己。
        boolean resumeSameSigner = false;
        if (Integer.valueOf(2).equals(status)) {
            if (contract.getSignerId() != null && !contract.getSignerId().equals(parentUserId)) {
                throw new BusinessException(409, "该合同已由其他家长签署，不能重复签署；如需变更请联系教务");
            }
            if (contract.getSignerId() != null && StringUtils.hasText(contract.getSignedPdfUrl())) {
                // INC-109：幂等返回前补一次 bind 自愈。历史上 bind 在事务内，
                // 曾因绑定失败连带回滚/或事务提交后进程崩溃而留下「已签署 + PDF 存在 + 无文件归属」，
                // 这类孤儿文件在存储清理里会被当成无用文件删掉，家长再打开合同就是 404。
                bindContractPdf(contract, parentUserId, false);
                return getWithDisplay(contract); // 幂等返回
            }
            // 同一签署人但 PDF 缺失：继续补生成，签署信息不覆盖
            resumeSameSigner = contract.getSignerId() != null;
        }

        String signerName = request != null && StringUtils.hasText(request.getSignerName())
                ? request.getSignerName().trim() : defaultSignerName(parentUserId);
        // INC-110：合同版本号一律由服务端决定，忽略客户端上报——
        // 客户端可传任意 version 字符串，事后无法证明家长签的是哪一版模板，合同证据链失效。
        String version = currentContractVersion(contract);

        // INC-109：状态翻转改为带原状态条件的 CAS，两个家长并发签署时只有先到的事务能写入签署人，
        // 后到者 affected=0 → 409 刷新，不再出现「B 覆盖 A 的签署人/IP/时间」。
        // 同一次写入里显式把 signed_pdf_url 置空：updateById 默认忽略 null 字段（FieldStrategy.NOT_NULL），
        // 此前 contract.setSignedPdfUrl(null) + updateById 是空操作，补生成期间旧 PDF 地址仍留在库中。
        Integer originalStatus = contract.getStatus();
        com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<EnrollmentContract> flip =
                new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<EnrollmentContract>()
                        .eq(EnrollmentContract::getId, contractId)
                        .set(EnrollmentContract::getStatus, 2)
                        .set(EnrollmentContract::getSignedPdfUrl, null);
        if (originalStatus == null) {
            flip.isNull(EnrollmentContract::getStatus);
        } else {
            flip.eq(EnrollmentContract::getStatus, originalStatus);
        }
        if (!resumeSameSigner) {
            flip.set(EnrollmentContract::getSignedTime, LocalDateTime.now())
               .set(EnrollmentContract::getSignerId, parentUserId)
               .set(EnrollmentContract::getSignerName, signerName)
               .set(EnrollmentContract::getSignIp, ip)
               .set(EnrollmentContract::getSignUserAgent, truncate(userAgent, 255))
               .set(EnrollmentContract::getContractVersion, version);
        }
        if (contractMapper.update(null, flip) == 0) {
            throw new BusinessException(409, "合同状态已被其他操作变更，请刷新后重试");
        }
        contract.setStatus(2);
        contract.setSignedPdfUrl(null);
        if (!resumeSameSigner) {
            // 内存对象必须与上面 CAS 写入的列保持一致，否则方法返回值里签署痕迹为空
            contract.setSignedTime(LocalDateTime.now());
            contract.setSignerId(parentUserId);
            contract.setSignerName(signerName);
            contract.setSignIp(ip);
            contract.setSignUserAgent(truncate(userAgent, 255));
            contract.setContractVersion(version);
        } else {
            signerName = contract.getSignerName() != null ? contract.getSignerName() : signerName;
            version = contract.getContractVersion() != null ? contract.getContractVersion() : version;
        }

        // PDF 生成/入库失败直接抛出 → 整个事务回滚，不会留下「已签署但没有合同文件」的半态。
        // 文件归属登记与绑定放到事务提交后（bindContractPdf），避免绑定异常连带吞掉签署结果，
        // 失败后由下一次签署调用或幂等返回自愈。
        byte[] pdf = contractPdfService.generate(contract);
        String url = fileStorageService.storeGeneratedPdf(pdf);
        int attached = contractMapper.update(null,
                new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<EnrollmentContract>()
                        .eq(EnrollmentContract::getId, contractId)
                        .eq(EnrollmentContract::getStatus, 2)
                        .set(EnrollmentContract::getSignedPdfUrl, url));
        if (attached == 0) {
            throw new BusinessException(409, "合同文件写入失败，请重新签署");
        }
        contract.setSignedPdfUrl(url);
        bindContractPdf(contract, parentUserId, true, (long) pdf.length);

        operationLogService.log("报名合同",
                "家长签署电子合同（合同ID=" + contract.getId() + "，版本=" + version
                        + "，签署人=" + signerName + "）",
                "ENROLLMENT_CONTRACT", contract.getId());
        return getWithDisplay(contract);
    }

    /**
     * INC-110：服务端合同版本号。取机构配置 {@code contract.version}，缺省 v1.0；
     * 已有合同的版本优先保留（同一份合同不能改判版本号）。
     */
    private String currentContractVersion(EnrollmentContract contract) {
        if (contract != null && StringUtils.hasText(contract.getContractVersion())) {
            return contract.getContractVersion().trim();
        }
        if (sysConfigService != null) {
            try {
                String configured = sysConfigService.getString("contract.version", null);
                if (StringUtils.hasText(configured)) {
                    return configured.trim();
                }
            } catch (Exception ignored) {
                // 配置读取失败退回默认版本，不阻断签署
            }
        }
        return "v1.0";
    }

    /** INC-109：文件归属登记 + 绑定（事务提交后执行，失败只记日志，可由后续调用自愈）。 */
    private void bindContractPdf(EnrollmentContract contract, Long operatorId, boolean registerFile) {
        bindContractPdf(contract, operatorId, registerFile, null);
    }

    private void bindContractPdf(EnrollmentContract contract, Long operatorId,
                                 boolean registerFile, Long fileSize) {
        if (contract == null || !StringUtils.hasText(contract.getSignedPdfUrl())) {
            return;
        }
        final Long contractId = contract.getId();
        final String url = contract.getSignedPdfUrl();
        com.pzhu.eduadmin.common.AfterCommitNotifier.run(() -> {
            try {
                if (registerFile) {
                    fileAssetService.register(FileAssetService.storedNameOf(url),
                            "报名合同-" + contractId + ".pdf", "application/pdf",
                            fileSize == null ? 0L : fileSize, operatorId);
                }
                fileAssetService.bind(url, FileAssetService.BIZ_ENROLLMENT_CONTRACT, contractId);
            } catch (Exception e) {
                log.warn("合同文件归属登记失败，将在下次签署调用时重试: contractId={}, url={}", contractId, url, e);
            }
        });
    }

    /** 管理端归档已签署合同。 */
    @Transactional(rollbackFor = Exception.class)
    public EnrollmentContract archive(Long enrollmentId, Long contractId) {
        EnrollmentContract contract = requireContract(enrollmentId, contractId);
        if (Integer.valueOf(4).equals(contract.getStatus())) {
            throw new BusinessException(409, "合同已终止，无法归档");
        }
        if (!Integer.valueOf(2).equals(contract.getStatus())) {
            throw new BusinessException(409, "仅已签署合同可归档");
        }
        contract.setStatus(3);
        int rows = contractMapper.update(null, new LambdaUpdateWrapper<EnrollmentContract>()
                .eq(EnrollmentContract::getId, contractId)
                .eq(EnrollmentContract::getStatus, 2)
                .set(EnrollmentContract::getStatus, 3));
        if (rows == 0) {
            throw new BusinessException(409, "合同状态已变更，请刷新后重试");
        }
        operationLogService.log("报名合同", "归档合同（合同ID=" + contractId + "）",
                "ENROLLMENT_CONTRACT", contractId);
        return getWithDisplay(contract);
    }

    /** 管理端终止合同（退费、协商解除等）。 */
    @Transactional(rollbackFor = Exception.class)
    public EnrollmentContract terminate(Long enrollmentId, Long contractId, String reason) {
        EnrollmentContract contract = requireContract(enrollmentId, contractId);
        if (Integer.valueOf(4).equals(contract.getStatus())) {
            return getWithDisplay(contract);
        }
        // 与 updateStatus 状态机保持一致：仅已签署(2)可终止；
        // 待签署(1)需走驳回/失效自动收尾，已归档(3)不可再终止
        if (!Integer.valueOf(2).equals(contract.getStatus())) {
            throw new BusinessException(409,
                    "合同当前状态不允许终止（仅已签署合同可终止，待签署合同请通过驳回报名或失效收尾处理）");
        }
        contract.setStatus(4);
        String suffix = "合同终止" + (StringUtils.hasText(reason) ? "：" + reason.trim() : "");
        contract.setRemark(StringUtils.hasText(contract.getRemark())
                ? contract.getRemark() + "；" + suffix : suffix);
        int rows = contractMapper.update(null, new LambdaUpdateWrapper<EnrollmentContract>()
                .eq(EnrollmentContract::getId, contractId)
                .eq(EnrollmentContract::getStatus, 2)
                .set(EnrollmentContract::getStatus, 4)
                .set(EnrollmentContract::getRemark, contract.getRemark()));
        if (rows == 0) {
            throw new BusinessException(409, "合同状态已变更，请刷新后重试");
        }
        operationLogService.log("报名合同",
                "终止合同（合同ID=" + contractId + "，原因=" + (StringUtils.hasText(reason) ? reason : "未填写") + "）",
                "ENROLLMENT_CONTRACT", contractId);
        return getWithDisplay(contract);
    }

    /**
     * INC-156：允许挂合同的报名状态——1-待审核、2-待缴费、3-已缴费。
     * 4-已驳回 / 5-已失效 / 6-已退费 / 7-已撤回 都属于「这单已经不算数」，
     * 再上传或签署合同会造出对应不到任何有效缴费的合同与 PDF。
     */
    private static final java.util.Set<Integer> CONTRACTABLE_ENROLLMENT_STATUS =
            java.util.Set.of(1, 2, 3);

    private void assertEnrollmentContractable(Enrollment enrollment, String action) {
        if (enrollment == null) {
            throw new BusinessException(404, "报名记录不存在");
        }
        Integer status = enrollment.getStatus();
        if (status == null || !CONTRACTABLE_ENROLLMENT_STATUS.contains(status)) {
            throw new BusinessException(409, "该报名当前为「" + enrollmentStatusText(status)
                    + "」，不能" + action + "；如需继续请先重新报名缴费");
        }
    }

    private String enrollmentStatusText(Integer status) {
        if (status == null) return "未知";
        return switch (status) {
            case 1 -> "待审核";
            case 2 -> "待缴费";
            case 3 -> "已缴费";
            case 4 -> "已驳回";
            case 5 -> "已失效";
            case 6 -> "已退费";
            case 7 -> "已撤回";
            default -> "未知(" + status + ")";
        };
    }

    private EnrollmentContract requireContract(Long enrollmentId, Long contractId) {
        EnrollmentContract contract = contractMapper.selectById(contractId);
        if (contract == null || !enrollmentId.equals(contract.getEnrollmentId())) {
            throw new BusinessException(404, "合同不存在");
        }
        return contract;
    }

    private String defaultSignerName(Long parentUserId) {
        User user = userMapper.selectById(parentUserId);
        if (user != null) {
            if (StringUtils.hasText(user.getRealName())) return user.getRealName();
            if (StringUtils.hasText(user.getUsername())) return user.getUsername();
        }
        return "家长";
    }

    private String truncate(String value, int max) {
        if (value == null) return null;
        return value.length() <= max ? value : value.substring(0, max);
    }

    private int validateStatus(Integer status) {
        if (status == null || status < 1 || status > 4) {
            throw new BusinessException(400, "合同状态仅支持 1-待签署、2-已签署、3-已归档、4-已终止");
        }
        return status;
    }

    private String statusText(int status) {
        return switch (status) {
            case 1 -> "待签署";
            case 2 -> "已签署";
            case 3 -> "已归档";
            case 4 -> "已终止";
            default -> "未知(" + status + ")";
        };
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
