package com.pzhu.eduadmin.modules.exam.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.pzhu.eduadmin.modules.exam.dto.CertificateVerifyVO;
import com.pzhu.eduadmin.modules.exam.entity.ExamLevel;
import com.pzhu.eduadmin.modules.exam.entity.ExamSignup;
import com.pzhu.eduadmin.modules.exam.mapper.ExamLevelMapper;
import com.pzhu.eduadmin.modules.exam.mapper.ExamSignupMapper;
import com.pzhu.eduadmin.modules.student.entity.Student;
import com.pzhu.eduadmin.modules.student.mapper.StudentMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 证书真伪校验（公开接口，无需登录）。
 *
 * <p>只按 exam_signup.certificate_no + status=3(已发证) 精确匹配，
 * 返回学员姓名脱敏、考级项目/级别/发证日期/有效状态；任何未命中均返回 valid=false，
 * 不区分"编号不存在"与"记录已撤销"，避免枚举证书编号。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CertificateVerifyService {

    private static final int STATUS_ISSUED = 3;
    private static final int MAX_CERT_NO_LENGTH = 60;

    private final ExamSignupMapper examSignupMapper;
    private final ExamLevelMapper examLevelMapper;
    private final StudentMapper studentMapper;

    public CertificateVerifyVO verify(String certNo) {
        CertificateVerifyVO vo = new CertificateVerifyVO();
        vo.setValid(false);
        vo.setValidStatus("无效");
        if (certNo == null || certNo.isBlank()) {
            return vo;
        }
        String normalized = certNo.trim();
        if (normalized.length() > MAX_CERT_NO_LENGTH) {
            return vo;
        }
        try {
            List<ExamSignup> matches = examSignupMapper.selectList(new LambdaQueryWrapper<ExamSignup>()
                    .eq(ExamSignup::getCertificateNo, normalized)
                    .eq(ExamSignup::getStatus, STATUS_ISSUED)
                    .and(w -> w.isNull(ExamSignup::getCertificateStatus)
                            .or().ne(ExamSignup::getCertificateStatus, 2))
                    .orderByDesc(ExamSignup::getCertificateIssuedAt)
                    .orderByDesc(ExamSignup::getId)
                    .last("LIMIT 1"));
            if (matches == null || matches.isEmpty()) {
                return vo;
            }
            ExamSignup signup = matches.get(0);
            vo.setValid(true);
            vo.setValidStatus("有效");

            Student student = signup.getStudentId() != null
                    ? studentMapper.selectById(signup.getStudentId()) : null;
            vo.setStudentName(maskName(student != null ? student.getName() : null));

            ExamLevel level = signup.getExamId() != null
                    ? examLevelMapper.selectById(signup.getExamId()) : null;
            if (level != null) {
                vo.setExamName(level.getName());
                vo.setLevelName(level.getLevelName());
            }
            if (signup.getCertificateIssuedAt() != null) {
                vo.setIssueDate(signup.getCertificateIssuedAt().toLocalDate());
            }
            return vo;
        } catch (Exception e) {
            log.warn("证书真伪校验失败, certNo={}", normalized, e);
            return vo;
        }
    }

    /** 姓名脱敏：张小明→张*明，张三→张*，单字→*，空→***。 */
    static String maskName(String name) {
        if (name == null || name.isBlank()) {
            return "***";
        }
        String n = name.trim();
        int len = n.codePointCount(0, n.length());
        if (len <= 1) {
            return "*";
        }
        if (len == 2) {
            return n.substring(0, 1) + "*";
        }
        return n.substring(0, 1) + "*".repeat(len - 2) + n.substring(n.length() - 1);
    }
}
