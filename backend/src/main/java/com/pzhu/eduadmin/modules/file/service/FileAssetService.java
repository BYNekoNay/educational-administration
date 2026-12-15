package com.pzhu.eduadmin.modules.file.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.pzhu.eduadmin.modules.course.entity.ClassGroup;
import com.pzhu.eduadmin.modules.course.entity.ClassStudent;
import com.pzhu.eduadmin.modules.course.mapper.ClassGroupMapper;
import com.pzhu.eduadmin.modules.course.mapper.ClassStudentMapper;
import com.pzhu.eduadmin.modules.exam.entity.ExamSignup;
import com.pzhu.eduadmin.modules.exam.mapper.ExamSignupMapper;
import com.pzhu.eduadmin.modules.file.entity.FileAsset;
import com.pzhu.eduadmin.modules.file.mapper.FileAssetMapper;
import com.pzhu.eduadmin.modules.learning.entity.ClassMoment;
import com.pzhu.eduadmin.modules.learning.entity.Homework;
import com.pzhu.eduadmin.modules.learning.entity.HomeworkSubmission;
import com.pzhu.eduadmin.modules.learning.mapper.ClassMomentMapper;
import com.pzhu.eduadmin.modules.learning.mapper.HomeworkMapper;
import com.pzhu.eduadmin.modules.learning.mapper.HomeworkSubmissionMapper;
import com.pzhu.eduadmin.modules.student.entity.ParentStudent;
import com.pzhu.eduadmin.modules.student.mapper.ParentStudentMapper;
import com.pzhu.eduadmin.security.LoginUser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.util.Objects;

/**
 * 受保护文件的归属登记与读取鉴权（E2）。
 *
 * <p>规则（与 {@code GET /api/files/{name}} 一一对应）：
 * <ul>
 *   <li>SUPER_ADMIN / EDU_ADMIN：放行；</li>
 *   <li>上传人本人：放行；</li>
 *   <li>TEACHER：仅放行"自己布置的作业"的提交附件（HOMEWORK_SUBMISSION）；</li>
 *   <li>PARENT：仅放行绑定子女的作业提交 / 考级证书 / 课堂瞬间；</li>
 *   <li>无归属记录的历史文件：仅管理端可读，其余拒绝。</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FileAssetService {

    public static final String BIZ_HOMEWORK = "HOMEWORK_SUBMISSION";
    public static final String BIZ_HOMEWORK_ASSIGN = "HOMEWORK";
    public static final String BIZ_CERTIFICATE = "EXAM_CERTIFICATE";
    public static final String BIZ_CLASS_MOMENT = "CLASS_MOMENT";
    public static final String BIZ_ENROLLMENT_CONTRACT = "ENROLLMENT_CONTRACT";
    public static final String BIZ_TEACHER_AVATAR = "TEACHER_AVATAR";

    private final FileAssetMapper fileAssetMapper;
    private final HomeworkSubmissionMapper homeworkSubmissionMapper;
    private final HomeworkMapper homeworkMapper;
    private final ClassMomentMapper classMomentMapper;
    private final ExamSignupMapper examSignupMapper;
    private final ClassStudentMapper classStudentMapper;
    private final ClassGroupMapper classGroupMapper;
    private final ParentStudentMapper parentStudentMapper;
    private final com.pzhu.eduadmin.modules.schedule.mapper.ScheduleLessonMapper scheduleLessonMapper;
    private final com.pzhu.eduadmin.modules.user.mapper.UserMapper userMapper;

    /** 合同归属为可选依赖，避免既有单测构造器变更；生产由 Spring 注入。 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.pzhu.eduadmin.modules.enrollment.mapper.EnrollmentContractMapper enrollmentContractMapper;

    /** 单用户文件总量配额（INC-46）：默认 200MB，可用 file.quota-per-user-bytes 覆盖。 */
    @org.springframework.beans.factory.annotation.Value("${file.quota-per-user-bytes:209715200}")
    private long quotaPerUserBytes;

    /** 上传前配额校验：超额直接 409，避免被无限上传把磁盘写满。 */
    public void assertQuota(Long ownerUserId, long incomingBytes) {
        if (ownerUserId == null || quotaPerUserBytes <= 0) {
            return;
        }
        java.util.List<FileAsset> assets = fileAssetMapper.selectList(new LambdaQueryWrapper<FileAsset>()
                .eq(FileAsset::getOwnerUserId, ownerUserId)
                .select(FileAsset::getFileSize));
        long used = assets.stream().map(FileAsset::getFileSize)
                .filter(Objects::nonNull).mapToLong(Long::longValue).sum();
        if (used + incomingBytes > quotaPerUserBytes) {
            throw new com.pzhu.eduadmin.common.BusinessException(409, String.format(
                    "上传空间不足：已用 %.1fMB，单用户上限 %.0fMB，请删除历史附件后重试",
                    used / 1048576.0, quotaPerUserBytes / 1048576.0));
        }
    }

    /** 上传成功后登记归属（同一 storedName 只登记一次，唯一键兜底） */
    public void register(String storedName, String originalName, String contentType, Long fileSize, Long ownerUserId) {
        if (storedName == null || storedName.isBlank() || ownerUserId == null) {
            return;
        }
        FileAsset asset = new FileAsset();
        asset.setStoredName(storedName);
        asset.setOriginalName(originalName);
        asset.setContentType(contentType);
        asset.setFileSize(fileSize);
        asset.setOwnerUserId(ownerUserId);
        try {
            fileAssetMapper.insert(asset);
        } catch (DuplicateKeyException ignored) {
            // 重复登记（例如重试上传）直接忽略
        }
    }

    /** 业务落库后回填归属：只写 biz_type/biz_id，不覆盖已有归属 */
    public void bind(String fileUrl, String bizType, Long bizId) {
        String storedName = storedNameOf(fileUrl);
        if (storedName == null || bizType == null || bizId == null) {
            return;
        }
        FileAsset asset = findByStoredName(storedName);
        if (asset == null) {
            log.debug("文件归属回填跳过：未登记的文件 url={}", fileUrl);
            return;
        }
        if (asset.getBizType() != null) {
            return;
        }
        fileAssetMapper.update(null, new LambdaUpdateWrapper<FileAsset>()
                .eq(FileAsset::getId, asset.getId())
                .isNull(FileAsset::getBizType)
                .set(FileAsset::getBizType, bizType)
                .set(FileAsset::getBizId, bizId));
    }

    public FileAsset findByStoredName(String storedName) {
        if (storedName == null || storedName.isBlank()) {
            return null;
        }
        return fileAssetMapper.selectOne(new LambdaQueryWrapper<FileAsset>()
                .eq(FileAsset::getStoredName, storedName)
                .last("LIMIT 1"));
    }

    /**
     * 判断当前用户能否读取该文件。
     * 无归属记录时打印 WARN 并仅放行管理端，避免上线后历史附件被一刀切 403。
     */
    public boolean canRead(String storedName, LoginUser user) {
        if (user == null) {
            return false;
        }
        FileAsset asset = findByStoredName(storedName);
        if (asset == null) {
            log.warn("读取未登记归属的文件，仅管理端放行: storedName={}, userId={}", storedName, user.getUserId());
            return isAdmin(user.getRoleCode());
        }
        if (isAdmin(user.getRoleCode())) {
            return true;
        }
        if (Objects.equals(asset.getOwnerUserId(), user.getUserId())) {
            return true;
        }
        String bizType = asset.getBizType();
        if (bizType == null) {
            return false;
        }
        if (BIZ_TEACHER_AVATAR.equals(bizType)) {
            return canReadTeacherAvatar(asset, user);
        }
        if ("TEACHER".equals(user.getRoleCode())) {
            return canTeacherRead(asset, user.getUserId());
        }
        if ("PARENT".equals(user.getRoleCode())) {
            return canParentRead(asset, user.getUserId());
        }
        return false;
    }

    /**
     * 教师头像：本人可读；家长仅在教师「在职且开启对外展示」时可读。
     * 这样管理端关闭展示后，历史头像链接会同步失效。
     */
    private boolean canReadTeacherAvatar(FileAsset asset, LoginUser user) {
        if (asset.getBizId() == null) {
            return false;
        }
        if ("TEACHER".equals(user.getRoleCode()) && Objects.equals(asset.getBizId(), user.getUserId())) {
            return true;
        }
        if (!"PARENT".equals(user.getRoleCode())) {
            return false;
        }
        com.pzhu.eduadmin.modules.user.entity.User teacher = userMapper.selectById(asset.getBizId());
        if (teacher == null || !Integer.valueOf(1).equals(teacher.getStatus())
                || !Integer.valueOf(1).equals(teacher.getTeacherPublic())) {
            return false;
        }
        java.time.LocalDate leaveDate = teacher.getLeaveDate();
        return leaveDate == null || leaveDate.isAfter(java.time.LocalDate.now());
    }

    private boolean canTeacherRead(FileAsset asset, Long teacherId) {
        if (BIZ_HOMEWORK.equals(asset.getBizType())) {
            HomeworkSubmission submission = homeworkSubmissionMapper.selectById(asset.getBizId());
            if (submission == null) {
                return false;
            }
            Homework homework = homeworkMapper.selectById(submission.getHomeworkId());
            return homework != null && Objects.equals(homework.getTeacherId(), teacherId);
        }
        if (BIZ_CLASS_MOMENT.equals(asset.getBizType())) {
            // V21：biz_id = class_moment.id，按瞬间所在班级判定教师/家长可读
            ClassMoment moment = classMomentMapper.selectById(asset.getBizId());
            if (moment == null) {
                return false;
            }
            return Objects.equals(moment.getTeacherId(), teacherId)
                    || isTeacherOfClass(teacherId, moment.getClassId());
        }
        if (BIZ_HOMEWORK_ASSIGN.equals(asset.getBizType())) {
            Homework homework = homeworkMapper.selectById(asset.getBizId());
            return homework != null && Objects.equals(homework.getTeacherId(), teacherId);
        }
        return false;
    }

    private boolean canParentRead(FileAsset asset, Long parentUserId) {
        Long studentId = null;
        if (BIZ_HOMEWORK.equals(asset.getBizType())) {
            HomeworkSubmission submission = homeworkSubmissionMapper.selectById(asset.getBizId());
            studentId = submission != null ? submission.getStudentId() : null;
        } else if (BIZ_CERTIFICATE.equals(asset.getBizType())) {
            ExamSignup signup = examSignupMapper.selectById(asset.getBizId());
            studentId = signup != null ? signup.getStudentId() : null;
        } else if (BIZ_HOMEWORK_ASSIGN.equals(asset.getBizType())) {
            // 作业附件：家长需有子女在该课次所属班级（在读）
            Homework homework = homeworkMapper.selectById(asset.getBizId());
            if (homework == null || homework.getLessonId() == null) {
                return false;
            }
            com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson lesson =
                    scheduleLessonMapper.selectById(homework.getLessonId());
            return lesson != null && lesson.getClassId() != null
                    && isParentOfChildInClass(parentUserId, lesson.getClassId());
        } else if (BIZ_CLASS_MOMENT.equals(asset.getBizType())) {
            // V21：家长仅可读同班在读学员的「未隐藏」瞬间
            ClassMoment moment = classMomentMapper.selectById(asset.getBizId());
            if (moment == null || !Integer.valueOf(1).equals(moment.getStatus())) {
                return false;
            }
            return isParentOfChildInClass(parentUserId, moment.getClassId());
        } else if (BIZ_ENROLLMENT_CONTRACT.equals(asset.getBizType()) && enrollmentContractMapper != null) {
            // 报名合同：家长仅可读自己子女的合同附件
            com.pzhu.eduadmin.modules.enrollment.entity.EnrollmentContract contract =
                    enrollmentContractMapper.selectById(asset.getBizId());
            studentId = contract != null ? contract.getStudentId() : null;
        }
        return studentId != null && isParentOf(parentUserId, studentId);
    }

    /** 教师是否为该班级的任课教师（class_group.teacher_id） */
    private boolean isTeacherOfClass(Long teacherId, Long classId) {
        if (classId == null) {
            return false;
        }
        ClassGroup group = classGroupMapper.selectById(classId);
        return group != null && Objects.equals(group.getTeacherId(), teacherId);
    }

    private boolean isParentOf(Long parentUserId, Long studentId) {
        Long count = parentStudentMapper.selectCount(new LambdaQueryWrapper<ParentStudent>()
                .eq(ParentStudent::getParentUserId, parentUserId)
                .eq(ParentStudent::getStudentId, studentId));
        return count != null && count > 0;
    }

    /** 家长是否有子女在该班级（在读） */
    private boolean isParentOfChildInClass(Long parentUserId, Long classId) {
        if (classId == null) {
            return false;
        }
        Long count = classStudentMapper.selectCount(new LambdaQueryWrapper<ClassStudent>()
                .eq(ClassStudent::getClassId, classId)
                .eq(ClassStudent::getStatus, 1)
                .inSql(ClassStudent::getStudentId,
                        "SELECT student_id FROM parent_student WHERE parent_user_id = " + parentUserId));
        return count != null && count > 0;
    }

    private boolean isAdmin(String roleCode) {
        return "SUPER_ADMIN".equals(roleCode) || "EDU_ADMIN".equals(roleCode);
    }

    /** 从 /api/files/xxx 或 /files/xxx 中提取 storedName */
    public static String storedNameOf(String url) {
        if (url == null || url.isBlank()) {
            return null;
        }
        int idx = url.lastIndexOf('/');
        if (idx < 0 || idx == url.length() - 1) {
            return null;
        }
        String name = url.substring(idx + 1);
        return name.isBlank() ? null : name;
    }
}
