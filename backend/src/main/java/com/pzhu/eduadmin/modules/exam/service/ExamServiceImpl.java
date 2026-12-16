package com.pzhu.eduadmin.modules.exam.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.toolkit.support.SFunction;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.common.QueryHelper;
import com.pzhu.eduadmin.modules.exam.entity.ExamLevel;
import com.pzhu.eduadmin.modules.exam.entity.ExamSignup;
import com.pzhu.eduadmin.modules.exam.mapper.ExamLevelMapper;
import com.pzhu.eduadmin.modules.exam.mapper.ExamSignupMapper;
import com.pzhu.eduadmin.modules.student.entity.Student;
import com.pzhu.eduadmin.modules.student.mapper.StudentMapper;
import com.pzhu.eduadmin.modules.statistics.service.OperationLogService;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ExamServiceImpl implements ExamService {

    private final ExamLevelMapper examLevelMapper;
    private final ExamSignupMapper examSignupMapper;
    private final StudentMapper studentMapper;
    private final com.pzhu.eduadmin.modules.file.service.FileAssetService fileAssetService;
    private final OperationLogService operationLogService;

    /** INC-80：过期考级项目的补录开关（默认关闭，开启后允许对已考完的项目报名/录分/发证）。 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.pzhu.eduadmin.modules.system.service.SysConfigService sysConfigService;

    /** INC-80 的补录开关配置键。 */
    static final String BACKFILL_KEY = "exam.backfill_allowed";

    /**
     * INC-148：考后录分/发证窗口（天）。考试日期已过但仍在该窗口内时，
     * 成绩与证书类操作默认放行；超出窗口才需要 {@link #BACKFILL_KEY} 开关。
     */
    static final String RESULT_WINDOW_KEY = "exam.result_backfill_days";
    static final int DEFAULT_RESULT_WINDOW_DAYS = 90;

    /**
     * INC-80：校验考级项目的考试日期是否仍开放操作。
     *
     * <p>默认拒绝三类越界动作：考试日期已过去的报名、录分、发证。
     * 机构确实需要补录历史场次时，由 {@code exam.backfill_allowed=true} 放行，
     * 放行时在操作日志里写明，避免「补录」变成常态化的数据造假通道。</p>
     *
     * @param action 动作名（报名 / 修改 / 发证），用于拼装错误文案
     */
    private void assertExamDateOpen(ExamLevel level, String action) {
        if (level == null || level.getExamDate() == null) {
            return;
        }
        assertExamDateOpen(level, action, level.getExamDate());
    }

    /**
     * INC-148：按动作分口径 —— 报名严格到考试当天，成绩/证书给一个考后录分窗口。
     *
     * <p>原实现把「考试日期已过」同时压在报名、录分、发证上，而 {@code exam.backfill_allowed}
     * 是全局开关：一旦为了让晚到的成绩能录而打开它，过期项目的<b>报名</b>也一并放行，
     * 两个诉求互相牵制。更致命的是现实流程就是「考完再录分/发证」，只要当天没录完，
     * 第二天起录分/发证就被 409 拦死（线上种子考试日期普遍早于当天），默认配置下
     * 成绩与证书根本录不进去。这里拆开：过期只拦新报名，录分/发证在考后窗口内默认放行。</p>
     *
     * @param effectiveDeadline 该动作允许的最晚操作日期（含当日）；超过它才走补录开关
     */
    private void assertExamDateOpen(ExamLevel level, String action, java.time.LocalDate effectiveDeadline) {
        if (level == null || effectiveDeadline == null) {
            return; // 未填考试日期的项目视为长期有效，不做臆测拦截
        }
        if (!java.time.LocalDate.now().isAfter(effectiveDeadline)) {
            return;
        }
        boolean backfill = sysConfigService != null
                && sysConfigService.getBoolean(BACKFILL_KEY, false);
        if (backfill) {
            try {
                operationLogService.log("考级管理", "补录模式放行过期项目的" + action
                        + "（项目=" + level.getLevelName() + "，考试日期=" + level.getExamDate() + "）");
            } catch (Exception ignored) {
                // 审计失败不阻断业务，但补录本身仍已被放行，属可接受降级
            }
            return;
        }
        throw new BusinessException(409, "该考级项目的考试日期为 " + level.getExamDate()
                + "，已超出" + action + "允许的时间范围（最晚 " + effectiveDeadline
                + "），不能" + action + "。确需补录历史场次，请到「系统参数」开启 "
                + BACKFILL_KEY + " 后再操作");
    }

    /** INC-148：报名口径——考试日期一过即拒绝（除非开补录开关）。 */
    private void assertSignupOpen(ExamLevel level) {
        assertExamDateOpen(level, "报名");
    }

    /** INC-148：成绩/证书口径——考后 {@link #RESULT_WINDOW_KEY} 天内默认放行。 */
    private void assertResultOpen(ExamLevel level, String action) {
        if (level == null || level.getExamDate() == null) {
            return;
        }
        int windowDays = sysConfigService == null
                ? DEFAULT_RESULT_WINDOW_DAYS
                : Math.max(0, sysConfigService.getInt(RESULT_WINDOW_KEY, DEFAULT_RESULT_WINDOW_DAYS));
        assertExamDateOpen(level, action, level.getExamDate().plusDays(windowDays));
    }

    private static final Map<String, SFunction<ExamLevel, ?>> LEVEL_SORT_MAP = Map.of(
            "id", ExamLevel::getId,
            "name", ExamLevel::getName,
            "examDate", ExamLevel::getExamDate,
            "fee", ExamLevel::getFee
    );
    private static final Map<String, SFunction<ExamSignup, ?>> SIGNUP_SORT_MAP = Map.of(
            "id", ExamSignup::getId,
            "score", ExamSignup::getScore,
            "status", ExamSignup::getStatus
    );

    @Override
    public Page<ExamLevel> pageExamLevels(int pageNum, int pageSize, String keyword, String sortField, String sortOrder) {
        LambdaQueryWrapper<ExamLevel> wrapper = new LambdaQueryWrapper<>();
        QueryHelper.applyKeyword(wrapper, keyword, ExamLevel::getName, ExamLevel::getLevelName);
        QueryHelper.applySort(wrapper, sortField, sortOrder, LEVEL_SORT_MAP, () -> wrapper.orderByDesc(ExamLevel::getId));
        return examLevelMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
    }

    @Override
    public ExamLevel getExamLevelById(Long id) {
        return examLevelMapper.selectById(id);
    }

    @Override
    public ExamLevel createExamLevel(ExamLevel examLevel) {
        if (examLevel.getName() == null || examLevel.getName().isBlank()) {
            throw new BusinessException(400, "考级项目名称不能为空");
        }
        examLevelMapper.insert(examLevel);
        return examLevel;
    }

    @Override
    public ExamLevel updateExamLevel(ExamLevel examLevel) {
        ExamLevel existing = examLevelMapper.selectById(examLevel.getId());
        if (existing == null) {
            throw new BusinessException(404, "考级项目不存在");
        }
        examLevelMapper.updateById(examLevel);
        return examLevelMapper.selectById(examLevel.getId());
    }

    @Override
    public void deleteExamLevel(Long id) {
        Long signupCount = examSignupMapper.selectCount(new LambdaQueryWrapper<ExamSignup>()
                .eq(ExamSignup::getExamId, id));
        if (signupCount > 0) {
            throw new BusinessException(409, "该考级项目下已有报名记录，无法删除");
        }
        examLevelMapper.deleteById(id);
    }

    @Override
    public Page<ExamSignup> pageExamSignups(int pageNum, int pageSize, String sortField, String sortOrder) {
        return pageExamSignups(pageNum, pageSize, null, sortField, sortOrder);
    }

    @Override
    public Page<ExamSignup> pageExamSignups(int pageNum, int pageSize, Long examId, String sortField, String sortOrder) {
        LambdaQueryWrapper<ExamSignup> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(examId != null, ExamSignup::getExamId, examId);
        QueryHelper.applySort(wrapper, sortField, sortOrder, SIGNUP_SORT_MAP, () -> wrapper.orderByDesc(ExamSignup::getId));
        Page<ExamSignup> page = examSignupMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        enrichSignupNames(page.getRecords());
        return page;
    }

    private void enrichSignupNames(List<ExamSignup> records) {
        if (records == null || records.isEmpty()) {
            return;
        }
        // 查询考级项目
        Set<Long> examIds = records.stream().map(ExamSignup::getExamId).filter(id -> id != null).collect(Collectors.toSet());
        final Map<Long, String> examNameMap;
        if (!examIds.isEmpty()) {
            List<ExamLevel> levels = examLevelMapper.selectList(
                    new LambdaQueryWrapper<ExamLevel>().in(ExamLevel::getId, examIds));
            examNameMap = levels.stream().collect(Collectors.toMap(
                    ExamLevel::getId,
                    l -> l.getName() + (l.getLevelName() != null && !l.getLevelName().isBlank() ? " - " + l.getLevelName() : ""),
                    (a, b) -> a));
        } else {
            examNameMap = Collections.emptyMap();
        }
        // 查询学员
        Set<Long> studentIds = records.stream().map(ExamSignup::getStudentId).filter(id -> id != null).collect(Collectors.toSet());
        final Map<Long, String> studentNameMap;
        if (!studentIds.isEmpty()) {
            List<Student> students = studentMapper.selectList(
                    new LambdaQueryWrapper<Student>().in(Student::getId, studentIds));
            studentNameMap = students.stream().collect(Collectors.toMap(Student::getId, Student::getName, (a, b) -> a));
        } else {
            studentNameMap = Collections.emptyMap();
        }
        // 回填姓名
        records.forEach(s -> {
            s.setExamName(examNameMap.getOrDefault(s.getExamId(), "未知项目"));
            s.setStudentName(studentNameMap.getOrDefault(s.getStudentId(), "未知学员"));
        });
    }

    @Override
    public ExamSignup getSignupById(Long id) {
        return examSignupMapper.selectById(id);
    }

    @Override
    public ExamSignup createExamSignup(ExamSignup signup) {
        // 防止批量赋值绕过状态机：强制重置服务端控制字段
        signup.setId(null);
        signup.setStatus(1); // 强制初始状态为"已报名"
        signup.setScore(null);
        signup.setCertificateNo(null);
        signup.setCertificateFileUrl(null);
        // INC-139：证书状态与发证时间同样属于「颁发证书」端点独占字段。
        // 原剥离清单漏了这两项，客户端可在报名接口直接传 certificateStatus=1 / 未来的发证时间，
        // 造出一条「未发证却被统计为已获证」的记录，且时间戳与真实发证动作无关。
        signup.setCertificateStatus(null);
        signup.setCertificateIssuedAt(null);
        signup.setIsDeleted(null);

        if (signup.getStudentId() == null) throw new BusinessException(400, "学员ID不能为空");
        if (signup.getExamId() == null) throw new BusinessException(400, "考级项目ID不能为空");
        if (examLevelMapper.selectById(signup.getExamId()) == null) {
            throw new BusinessException(404, "考级项目不存在");
        }
        // INC-80：项目考试日期已经过去的，默认不能再报名。
        // 此前完全不校验 exam_date，可以给一场三个月前就结束的考级新建报名，
        // 随后录分、发证，家长端出现「未来才考、却已拿到证书」的记录，年度考级统计也被一起带偏。
        assertSignupOpen(examLevelMapper.selectById(signup.getExamId()));
        Student student = studentMapper.selectById(signup.getStudentId());
        if (student == null) {
            throw new BusinessException(404, "学员不存在");
        }
        // 与 Enrollment.create 保持一致，拒绝已退班(status=4)学员报名考级
        if (student.getStatus() != null && student.getStatus() == 4) {
            throw new BusinessException(409, "该学员已退班，无法报名考级");
        }
        Long existCount = examSignupMapper.selectCount(new LambdaQueryWrapper<ExamSignup>()
                .eq(ExamSignup::getExamId, signup.getExamId())
                .eq(ExamSignup::getStudentId, signup.getStudentId()));
        if (existCount > 0) {
            throw new BusinessException(409, "该学员已报名此考级项目");
        }
        try {
            examSignupMapper.insert(signup);
        } catch (DuplicateKeyException e) {
            throw new BusinessException(409, "该学员已报名此考级项目");
        }
        return signup;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ExamSignup updateExamSignup(ExamSignup signup) {
        // 校验记录存在性及状态变更合法性
        ExamSignup existing = examSignupMapper.selectById(signup.getId());
        if (existing == null) {
            throw new BusinessException(404, "报名记录不存在");
        }
        // V43：已发证（status=3）的记录禁止直接改成绩/状态，避免证书与成绩不一致；更正须先撤销发证
        if (Integer.valueOf(3).equals(existing.getStatus())
                || Integer.valueOf(1).equals(existing.getCertificateStatus())) {
            throw new BusinessException(409, "该报名已发证，不能直接修改成绩或状态；如需更正请先撤销发证");
        }
        // 有效状态变更: 1→2(已考试) 仅此一种；禁止普通编辑直接置 3(已发证)——发证必须走
        // 专用端点 PUT /signups/{id}/certificate（校验证书要素、记录发证时间并通知家长）。
        // 终态(2/3)不可再变更状态。null-safe 比较，防止 null 自动拆箱 NPE
        if (signup.getStatus() != null && !signup.getStatus().equals(existing.getStatus())) {
            if (!Integer.valueOf(1).equals(existing.getStatus())
                    || !Integer.valueOf(2).equals(signup.getStatus())) {
                throw new BusinessException(400,
                        "普通编辑仅允许将已报名(1)标记为已考试(2)；发证请使用「颁发证书」入口");
            }
        }
        // studentId/examId 创建后不可变更，防止 mass-assignment 将报名转移到其他学员/考试
        signup.setStudentId(null);
        signup.setExamId(null);
        // 证书字段只能走「颁发证书」端点，普通编辑一律剥离
        signup.setCertificateNo(null);
        signup.setCertificateFileUrl(null);
        // INC-139：同 createExamSignup，普通编辑也不能改判证书状态与发证时间
        signup.setCertificateStatus(null);
        signup.setCertificateIssuedAt(null);
        if (signup.getScore() != null
                && (signup.getScore().compareTo(java.math.BigDecimal.ZERO) < 0
                || signup.getScore().compareTo(java.math.BigDecimal.valueOf(100)) > 0)) {
            throw new BusinessException(400, "考试成绩必须在 0-100 之间");
        }
        // INC-80：录分（含标记已考试）同样受考试日期约束——过期项目默认不能继续写入结果
        if (signup.getScore() != null || Integer.valueOf(2).equals(signup.getStatus())) {
            assertResultOpen(examLevelMapper.selectById(existing.getExamId()), "录入成绩");
        }
        // 剥离服务端控制的审计字段，防止客户端覆盖报名时间
        signup.setCreateTime(null);
        signup.setUpdateTime(null);

        // CAS 原子更新（对齐 EnrollmentServiceImpl 的审核写法）。
        // 原实现是 updateById 裸更新（WHERE 只有主键）：两名教务同时审批、或同一人
        // 用陈旧页面连点时，两次 UPDATE 都会成功，先提交者的终态会被后提交者静默覆盖，
        // 且 1→2/3 only 的规则在数据库层没有任何强制力（终态可被改回）。
        // 前置条件用"读到的状态快照"而非固定的 1：这样无论本次是否变更状态，
        // 只要记录在我读取之后被别人推走，本次写入就会被拒绝。
        LambdaUpdateWrapper<ExamSignup> wrapper = new LambdaUpdateWrapper<ExamSignup>()
                .eq(ExamSignup::getId, signup.getId())
                .eq(ExamSignup::getStatus, existing.getStatus());
        // 只 set 允许客户端变更的字段，不做整体回写（mass-assignment 防护）
        if (signup.getStatus() != null) {
            wrapper.set(ExamSignup::getStatus, signup.getStatus());
        }
        if (signup.getScore() != null) {
            wrapper.set(ExamSignup::getScore, signup.getScore());
        }
        if (signup.getCertificateNo() != null) {
            wrapper.set(ExamSignup::getCertificateNo, signup.getCertificateNo());
        }
        if (signup.getCertificateFileUrl() != null) {
            wrapper.set(ExamSignup::getCertificateFileUrl, signup.getCertificateFileUrl());
        }
        // update(null, wrapper) 不触发自动填充，显式刷新 update_time
        wrapper.set(ExamSignup::getUpdateTime, LocalDateTime.now());

        int updated = examSignupMapper.update(null, wrapper);
        if (updated == 0) {
            throw new BusinessException(409, "该考级报名状态已变更，请刷新后重试");
        }
        return examSignupMapper.selectById(signup.getId());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void cancelExamSignup(Long signupId) {
        ExamSignup existing = examSignupMapper.selectById(signupId);
        if (existing == null) {
            throw new BusinessException(404, "报名记录不存在或已撤销");
        }
        if (Integer.valueOf(3).equals(existing.getStatus())
                || (existing.getCertificateNo() != null && !existing.getCertificateNo().isBlank())
                || (existing.getCertificateFileUrl() != null && !existing.getCertificateFileUrl().isBlank())
                || existing.getCertificateIssuedAt() != null) {
            throw new BusinessException(409, "该报名已发证，不能撤销；如需更正请走换证流程");
        }
        if (existing.getScore() != null) {
            throw new BusinessException(409, "该报名已录入考试成绩，不能撤销；请先核对成绩后再处理");
        }
        if (!Integer.valueOf(1).equals(existing.getStatus())) {
            throw new BusinessException(409, "仅「已报名」状态的记录可撤销");
        }
        int updated = examSignupMapper.deleteById(signupId);
        if (updated == 0) {
            throw new BusinessException(409, "报名状态已变更，请刷新后重试");
        }
        try {
            operationLogService.log("考级管理", "撤销考级报名（报名id=" + signupId + "）",
                    "EXAM_SIGNUP", signupId);
        } catch (Exception ignored) {
            // 日志失败不影响撤销
        }
    }

    @Override
    public Page<ExamSignup> pageArchives(int pageNum, int pageSize, String keyword) {
        LambdaQueryWrapper<ExamSignup> wrapper = new LambdaQueryWrapper<ExamSignup>()
                .eq(ExamSignup::getStatus, 2);
        if (keyword != null && !keyword.isBlank()) {
            List<Student> matched = studentMapper.selectList(
                    new LambdaQueryWrapper<Student>().like(Student::getName, keyword));
            List<Long> studentIds = matched.stream().map(Student::getId).collect(Collectors.toList());
            if (!studentIds.isEmpty()) {
                wrapper.in(ExamSignup::getStudentId, studentIds);
            } else {
                wrapper.eq(ExamSignup::getId, -1L);
            }
        }
        wrapper.orderByDesc(ExamSignup::getCreateTime);
        Page<ExamSignup> page = examSignupMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        enrichSignupNames(page.getRecords());
        return page;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ExamSignup revokeCertificate(Long signupId, String reason) {
        ExamSignup existing = examSignupMapper.selectById(signupId);
        if (existing == null) {
            throw new BusinessException(404, "报名记录不存在");
        }
        if (Integer.valueOf(2).equals(existing.getCertificateStatus())) {
            return existing; // 幂等：已撤销
        }
        if (!Integer.valueOf(3).equals(existing.getStatus())) {
            throw new BusinessException(409, "仅已发证的报名可撤销发证");
        }
        // INC-140：撤销发证＝证书作废。原实现只把 certificate_status 改成 2，
        // 电子文件地址、发证时间、编号都原样保留，家长端依旧能下载那张「已作废」的 PDF，
        // 机构对外声称的"撤销"在系统里没有任何实际效力。
        // 现在同步清空证书文件（原地址写进审计日志留证，需要时可由运维从存储找回），
        // 证书编号保留不回收——uk_certificate_no 要求编号唯一，重新发证必须换新号。
        String revokedFileUrl = existing.getCertificateFileUrl();
        int updated = examSignupMapper.update(null, new LambdaUpdateWrapper<ExamSignup>()
                .eq(ExamSignup::getId, signupId)
                .eq(ExamSignup::getStatus, 3)
                .set(ExamSignup::getStatus, 2)
                .set(ExamSignup::getCertificateStatus, 2)
                .set(ExamSignup::getCertificateFileUrl, null)
                .set(ExamSignup::getUpdateTime, LocalDateTime.now()));
        if (updated == 0) {
            ExamSignup latest = examSignupMapper.selectById(signupId);
            if (latest != null && Integer.valueOf(2).equals(latest.getCertificateStatus())) {
                return latest;
            }
            throw new BusinessException(409, "报名状态已变更，请刷新后重试");
        }
        existing.setStatus(2);
        existing.setCertificateStatus(2);
        // INC-111：撤销发证后证书文件已无人可读（家长端 410），必须释放归属，
        // 否则它永远占着上传者配额，存储清理任务也不会把它当成孤儿。
        if (fileAssetService != null) {
            fileAssetService.unbind(revokedFileUrl,
                    com.pzhu.eduadmin.modules.file.service.FileAssetService.BIZ_CERTIFICATE, signupId);
        }
        existing.setCertificateFileUrl(null);
        // selectById 不带学员姓名（仅在列表 enrich 时回填），审计前单独取一次，避免记录成“学员=null”
        Student student = studentMapper.selectById(existing.getStudentId());
        String studentName = student != null ? student.getName() : ("id=" + existing.getStudentId());
        // 线上验证（V41）：operation_log.operation 为 VARCHAR(100)，原文案拼完整
        // /api/files/... 地址加原因后必然超长 → Data too long → 撤销整体回滚。
        // 这里只记文件存储名（去掉 /api/files/ 前缀），文案仍保持「撤销发证」开头供审计检索；
        // 极端超长由 OperationLogServiceImpl.fitOperation 兜底截断。
        String revokedFileName = "无";
        if (revokedFileUrl != null && !revokedFileUrl.isBlank()) {
            int slash = revokedFileUrl.lastIndexOf('/');
            revokedFileName = slash >= 0 ? revokedFileUrl.substring(slash + 1) : revokedFileUrl;
        }
        operationLogService.logStrict("考级管理",
                "撤销发证（学员=" + studentName + "，报名id=" + signupId
                        + "，证号=" + existing.getCertificateNo()
                        + "，原证书=" + revokedFileName
                        + "，已发证→已考试，原因=" + reason + "）",
                "EXAM_SIGNUP", signupId);
        return existing;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ExamSignup issueCertificate(Long signupId, String certificateNo, String certificateFileUrl) {
        ExamSignup existing = examSignupMapper.selectById(signupId);
        if (existing == null) {
            throw new BusinessException(404, "报名记录不存在");
        }
        // 编号与文件至少一项（换证场景允许只更新其一）
        boolean hasNo = certificateNo != null && !certificateNo.isBlank();
        boolean hasFile = certificateFileUrl != null && !certificateFileUrl.isBlank();
        if (!hasNo && !hasFile) {
            throw new BusinessException(400, "证书编号与证书文件至少填写一项");
        }
        // 状态机：仅 已考试(2)→发证 或 已发证(3)→换证；已报名(1)须先录入考试成绩
        Integer current = existing.getStatus();
        if (current == null || (current != 2 && current != 3)) {
            throw new BusinessException(409, "该报名尚未录入考试成绩，不能发证（请先在报名列表录入成绩）");
        }
        // V43：无成绩或不及格不能发证（及格线 60 分）
        if (existing.getScore() == null) {
            throw new BusinessException(409, "该报名尚未录入考试成绩，不能发证");
        }
        if (existing.getScore().compareTo(java.math.BigDecimal.valueOf(60)) < 0) {
            throw new BusinessException(409, "考试成绩不及格（低于60分），不能颁发证书");
        }
        // V43：已撤销的证书编号不得静默复活
        if (Integer.valueOf(2).equals(existing.getCertificateStatus())) {
            if (!hasNo) {
                throw new BusinessException(409, "该证书已撤销作废，重新发证必须填写新的证书编号");
            }
            String normalizedForCheck = certificateNo.trim();
            if (normalizedForCheck.equals(existing.getCertificateNo())) {
                throw new BusinessException(409, "该证书编号已撤销作废，重新发证请更换新编号");
            }
        }
        // INC-80：发证也必须落在考试日期尚未过期的项目上（补录开关打开时放行并留痕）
        assertResultOpen(examLevelMapper.selectById(existing.getExamId()), "颁发证书");
        LambdaUpdateWrapper<ExamSignup> wrapper = new LambdaUpdateWrapper<ExamSignup>()
                .eq(ExamSignup::getId, signupId)
                .eq(ExamSignup::getStatus, current)
                .set(ExamSignup::getStatus, 3)
                .set(ExamSignup::getCertificateStatus, 1)
                .set(ExamSignup::getCertificateIssuedAt, LocalDateTime.now())
                .set(ExamSignup::getUpdateTime, LocalDateTime.now());
        if (hasNo) {
            if (certificateNo.length() > 60) {
                throw new BusinessException(400, "证书编号长度不能超过60");
            }
            // INC-08：证书编号必须全局唯一，否则验真接口按编号取最新会指错证书
            String normalizedNo = certificateNo.trim();
            Long dup = examSignupMapper.selectCount(new LambdaQueryWrapper<ExamSignup>()
                    .eq(ExamSignup::getCertificateNo, normalizedNo)
                    .ne(ExamSignup::getId, signupId));
            if (dup != null && dup > 0) {
                throw new BusinessException(409, "证书编号【" + normalizedNo + "】已被其他报名占用，请重新编号");
            }
            wrapper.set(ExamSignup::getCertificateNo, normalizedNo);
        }
        if (hasFile) {
            // 只接受本系统受保护下载路径，防止注入外链或越权路径
            String url = certificateFileUrl.trim();
            if (!url.startsWith("/api/files/")) {
                throw new BusinessException(400, "证书文件必须为本系统上传文件（/api/files/ 路径）");
            }
            wrapper.set(ExamSignup::getCertificateFileUrl, url);
        }
        // CAS：防并发发证/审核竞态
        int updated = examSignupMapper.update(null, wrapper);
        if (updated == 0) {
            throw new BusinessException(409, "该报名状态已变更，请刷新后重试");
        }
        ExamSignup result = examSignupMapper.selectById(signupId);
        // E2：证书文件归属回填（下载时按 EXAM_CERTIFICATE + 报名归属鉴权）
        if (result != null && result.getCertificateFileUrl() != null) {
            try {
                fileAssetService.bind(result.getCertificateFileUrl(),
                        com.pzhu.eduadmin.modules.file.service.FileAssetService.BIZ_CERTIFICATE, signupId);
            } catch (Exception ignored) {
                // 归属回填失败不影响发证
            }
        }
        enrichSignupNames(List.of(result));
        try {
            operationLogService.log("考级管理", "考级发证（学员=" + (result != null ? result.getStudentName() : "")
                    + "，报名id=" + signupId + "）", "EXAM_SIGNUP", signupId);
        } catch (Exception e) {
            // 操作日志失败不影响发证
        }
        return result;
    }

    @Override
    public List<ExamSignup> listByStudent(Long studentId) {
        List<ExamSignup> list = examSignupMapper.selectList(
                new LambdaQueryWrapper<ExamSignup>()
                        .eq(ExamSignup::getStudentId, studentId)
                        .orderByDesc(ExamSignup::getCreateTime));
        enrichSignupNames(list);
        return list;
    }
}
