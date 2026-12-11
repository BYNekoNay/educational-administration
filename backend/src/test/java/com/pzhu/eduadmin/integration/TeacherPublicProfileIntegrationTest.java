package com.pzhu.eduadmin.integration;

import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.modules.course.entity.ClassGroup;
import com.pzhu.eduadmin.modules.course.entity.Course;
import com.pzhu.eduadmin.modules.enrollment.dto.ParentClassVO;
import com.pzhu.eduadmin.modules.user.dto.ParentTeacherProfileVO;
import com.pzhu.eduadmin.modules.user.dto.TeacherDetailVO;
import com.pzhu.eduadmin.modules.user.dto.TeacherProfileUpdateRequest;
import com.pzhu.eduadmin.modules.user.entity.User;
import com.pzhu.eduadmin.modules.user.service.TeacherAdminService;
import com.pzhu.eduadmin.modules.user.service.TeacherPublicProfileService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 教师公开档案：管理端保存 → 家长端可见性 → 关闭展示后不可见。
 */
@DisplayName("教师公开档案")
class TeacherPublicProfileIntegrationTest extends IntegrationTestSupport {

    @Autowired
    private TeacherAdminService teacherAdminService;

    @Autowired
    private TeacherPublicProfileService teacherPublicProfileService;

    @Test
    @DisplayName("管理端保存档案后可回读，空字段可清空")
    void updateProfilePersistsAndCanClear() {
        Long teacherId = givenTeacher("教师A", 1);

        TeacherProfileUpdateRequest request = new TeacherProfileUpdateRequest();
        request.setBio("十年少儿美术教学经验");
        request.setYears(10);
        request.setEducation("中央美术学院 本科");
        request.setQualification("高级中学教师资格证");
        request.setStyle("鼓励式教学");
        request.setHonors("市级优秀指导教师");
        request.setPublicVisible(true);

        TeacherDetailVO detail = teacherAdminService.updateProfile(teacherId, request);
        assertThat(detail.getTeacherBio()).isEqualTo("十年少儿美术教学经验");
        assertThat(detail.getTeacherYears()).isEqualTo(10);
        assertThat(detail.getTeacherEducation()).isEqualTo("中央美术学院 本科");
        assertThat(detail.getTeacherPublic()).isEqualTo(1);

        TeacherProfileUpdateRequest clear = new TeacherProfileUpdateRequest();
        clear.setPublicVisible(false);
        TeacherDetailVO cleared = teacherAdminService.updateProfile(teacherId, clear);
        assertThat(cleared.getTeacherBio()).isNull();
        assertThat(cleared.getTeacherYears()).isNull();
        assertThat(cleared.getTeacherPublic()).isZero();
    }

    @Test
    @DisplayName("仅在职且开启展示的教师对家长可见")
    void publicProfileVisibility() {
        Long teacherId = givenTeacher("教师B", 1);
        enablePublic(teacherId, "擅长儿童创意画");

        ParentTeacherProfileVO profile = teacherPublicProfileService.getPublicProfile(teacherId);
        assertThat(profile.getRealName()).isEqualTo("教师B");
        assertThat(profile.getBio()).isEqualTo("擅长儿童创意画");

        // 关闭展示 → 404
        enablePublic(teacherId, null, 0);
        assertThatThrownBy(() -> teacherPublicProfileService.getPublicProfile(teacherId))
                .isInstanceOf(BusinessException.class);

        // 重新开启，但离职日已到 → 404
        enablePublic(teacherId, "擅长儿童创意画", 1);
        jdbcTemplate.update("UPDATE user SET leave_date = ? WHERE id = ?", LocalDate.now().minusDays(1), teacherId);
        assertThatThrownBy(() -> teacherPublicProfileService.getPublicProfile(teacherId))
                .isInstanceOf(BusinessException.class);

        // 停用账号 → 404
        jdbcTemplate.update("UPDATE user SET leave_date = NULL, status = 0 WHERE id = ?", teacherId);
        assertThatThrownBy(() -> teacherPublicProfileService.getPublicProfile(teacherId))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("报名班级列表只对公开教师附带档案字段")
    void classListCarriesPublicTeacherProfileOnly() {
        Long teacherId = givenTeacher("教师C", 1);
        enablePublic(teacherId, "擅长素描与色彩");

        Course course = givenCourse("少儿美术", 24, "3600");
        ClassGroup classGroup = new ClassGroup();
        classGroup.setCourseId(course.getId());
        classGroup.setClassName("幼儿美术一班");
        classGroup.setTeacherId(teacherId);
        classGroup.setMaxStudentCount(10);
        classGroup.setStartDate(LocalDate.now());
        classGroup.setStatus(1);
        classGroupMapper.insert(classGroup);

        List<ParentClassVO> classes = enrollmentService.listParentCourseClasses(course.getId());
        assertThat(classes).hasSize(1);
        ParentClassVO vo = classes.get(0);
        assertThat(vo.getTeacherPublic()).isTrue();
        assertThat(vo.getTeacherBio()).isEqualTo("擅长素描与色彩");

        enablePublic(teacherId, null, 0);
        ParentClassVO hidden = enrollmentService.listParentCourseClasses(course.getId()).get(0);
        assertThat(hidden.getTeacherPublic()).isFalse();
        assertThat(hidden.getTeacherBio()).isNull();
        assertThat(hidden.getTeacherName()).isEqualTo("教师C");
    }

    // ==================== 夹具 ====================

    private Long givenTeacher(String realName, int status) {
        User teacher = new User();
        teacher.setUsername("teacher-" + System.nanoTime());
        teacher.setPassword("integration-test-placeholder");
        teacher.setRealName(realName);
        teacher.setRoleCode("TEACHER");
        teacher.setStatus(status);
        userMapper.insert(teacher);
        return teacher.getId();
    }

    private void enablePublic(Long teacherId, String bio) {
        enablePublic(teacherId, bio, 1);
    }

    private void enablePublic(Long teacherId, String bio, int publicFlag) {
        TeacherProfileUpdateRequest request = new TeacherProfileUpdateRequest();
        request.setBio(bio);
        request.setPublicVisible(publicFlag == 1);
        teacherAdminService.updateProfile(teacherId, request);
    }
}
