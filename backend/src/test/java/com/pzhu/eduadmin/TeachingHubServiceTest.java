package com.pzhu.eduadmin;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.pzhu.eduadmin.modules.course.entity.ClassGroup;
import com.pzhu.eduadmin.modules.course.entity.ClassStudent;
import com.pzhu.eduadmin.modules.course.entity.Course;
import com.pzhu.eduadmin.modules.course.mapper.ClassGroupMapper;
import com.pzhu.eduadmin.modules.course.mapper.ClassStudentMapper;
import com.pzhu.eduadmin.modules.course.mapper.CourseMapper;
import com.pzhu.eduadmin.modules.learning.dto.TeachingHomeworkVO;
import com.pzhu.eduadmin.modules.learning.entity.ClassMoment;
import com.pzhu.eduadmin.modules.learning.entity.Homework;
import com.pzhu.eduadmin.modules.learning.entity.HomeworkSubmission;
import com.pzhu.eduadmin.modules.learning.entity.StudentGrowthReport;
import com.pzhu.eduadmin.modules.learning.mapper.ClassMomentMapper;
import com.pzhu.eduadmin.modules.learning.mapper.HomeworkMapper;
import com.pzhu.eduadmin.modules.learning.mapper.HomeworkSubmissionMapper;
import com.pzhu.eduadmin.modules.learning.mapper.StudentGrowthReportMapper;
import com.pzhu.eduadmin.modules.learning.service.TeachingHubServiceImpl;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;
import com.pzhu.eduadmin.modules.schedule.mapper.ScheduleLessonMapper;
import com.pzhu.eduadmin.modules.statistics.service.OperationLogService;
import com.pzhu.eduadmin.modules.student.entity.Student;
import com.pzhu.eduadmin.modules.student.mapper.StudentMapper;
import com.pzhu.eduadmin.modules.user.entity.User;
import com.pzhu.eduadmin.modules.user.mapper.UserMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * V26：教学成果中心（作业聚合 / 瞬间下架 / 成长报告分页）。
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("教学成果中心")
class TeachingHubServiceTest {

    @Mock private HomeworkMapper homeworkMapper;
    @Mock private HomeworkSubmissionMapper submissionMapper;
    @Mock private ScheduleLessonMapper scheduleLessonMapper;
    @Mock private ClassGroupMapper classGroupMapper;
    @Mock private ClassStudentMapper classStudentMapper;
    @Mock private CourseMapper courseMapper;
    @Mock private UserMapper userMapper;
    @Mock private ClassMomentMapper classMomentMapper;
    @Mock private StudentGrowthReportMapper growthReportMapper;
    @Mock private StudentMapper studentMapper;
    @Mock private OperationLogService operationLogService;

    @InjectMocks private TeachingHubServiceImpl service;

    @BeforeAll
    static void initLambdaCache() {
        MybatisConfiguration cfg = new MybatisConfiguration();
        MapperBuilderAssistant asst = new MapperBuilderAssistant(cfg, "");
        TableInfoHelper.initTableInfo(asst, Homework.class);
        TableInfoHelper.initTableInfo(asst, HomeworkSubmission.class);
        TableInfoHelper.initTableInfo(asst, ScheduleLesson.class);
        TableInfoHelper.initTableInfo(asst, ClassGroup.class);
        TableInfoHelper.initTableInfo(asst, ClassStudent.class);
        TableInfoHelper.initTableInfo(asst, Course.class);
        TableInfoHelper.initTableInfo(asst, User.class);
        TableInfoHelper.initTableInfo(asst, ClassMoment.class);
        TableInfoHelper.initTableInfo(asst, StudentGrowthReport.class);
        TableInfoHelper.initTableInfo(asst, Student.class);
    }

    @Test
    @DisplayName("作业巡检：批量聚合应交/已交/待批/已批与提交率")
    void pageHomeworks_aggregates() {
        Homework homework = new Homework();
        homework.setId(1L);
        homework.setLessonId(10L);
        homework.setTeacherId(2L);
        homework.setContent("练习曲");
        Page<Homework> page = new Page<>(1, 10);
        page.setRecords(List.of(homework));
        when(homeworkMapper.selectPage(any(Page.class), any())).thenReturn(page);

        ScheduleLesson lesson = new ScheduleLesson();
        lesson.setId(10L);
        lesson.setClassId(20L);
        when(scheduleLessonMapper.selectBatchIds(anyCollection())).thenReturn(List.of(lesson));
        ClassGroup group = new ClassGroup();
        group.setId(20L);
        group.setClassName("钢琴A班");
        group.setCourseId(30L);
        when(classGroupMapper.selectBatchIds(anyCollection())).thenReturn(List.of(group));
        Course course = new Course();
        course.setId(30L);
        course.setName("钢琴");
        when(courseMapper.selectBatchIds(anyCollection())).thenReturn(List.of(course));
        User teacher = new User();
        teacher.setId(2L);
        teacher.setRealName("张老师");
        when(userMapper.selectBatchIds(anyCollection())).thenReturn(List.of(teacher));
        when(classStudentMapper.selectList(any())).thenReturn(List.of(
                student(1L, 20L), student(2L, 20L), student(3L, 20L)));
        HomeworkSubmission s1 = submission(1L, 1);
        HomeworkSubmission s2 = submission(1L, 2);
        when(submissionMapper.selectList(any())).thenReturn(List.of(s1, s2));

        Page<TeachingHomeworkVO> result = service.pageHomeworks(1, 10, null, null, null, null);

        TeachingHomeworkVO vo = result.getRecords().get(0);
        assertThat(vo.getExpectedCount()).isEqualTo(3);
        assertThat(vo.getSubmittedCount()).isEqualTo(2);
        assertThat(vo.getPendingReviewCount()).isEqualTo(1);
        assertThat(vo.getReviewedCount()).isEqualTo(1);
        assertThat(vo.getSubmitRate()).isEqualTo(66.7);
        assertThat(vo.getClassName()).isEqualTo("钢琴A班");
        assertThat(vo.getTeacherName()).isEqualTo("张老师");
    }

    @Test
    @DisplayName("课堂瞬间下架：置 status=2 并写操作日志")
    void hideMoment_success() {
        ClassMoment moment = new ClassMoment();
        moment.setId(5L);
        moment.setStatus(1);
        when(classMomentMapper.selectById(5L)).thenReturn(moment);
        when(classMomentMapper.updateById(any(ClassMoment.class))).thenReturn(1);

        service.hideMoment(5L, 2L);

        assertThat(moment.getStatus()).isEqualTo(2);
        verify(operationLogService).log(any(), any(), any(), any());
    }

    @Test
    @DisplayName("成长报告：分页返回并回填学员姓名")
    void pageGrowthReports_fillsStudentName() {
        StudentGrowthReport report = new StudentGrowthReport();
        report.setId(7L);
        report.setStudentId(5L);
        report.setStatus(2);
        report.setPeriodType(1);
        Page<StudentGrowthReport> page = new Page<>(1, 10);
        page.setRecords(List.of(report));
        when(growthReportMapper.selectPage(any(Page.class), any())).thenReturn(page);
        Student student = new Student();
        student.setId(5L);
        student.setName("刘小小");
        when(studentMapper.selectBatchIds(anyCollection())).thenReturn(List.of(student));

        Page<StudentGrowthReport> result = service.pageGrowthReports(1, 10, 2, 1, null, null);

        assertThat(result.getRecords()).hasSize(1);
        assertThat(result.getRecords().get(0).getStudentName()).isEqualTo("刘小小");
    }

    private ClassStudent student(long studentId, long classId) {
        ClassStudent cs = new ClassStudent();
        cs.setStudentId(studentId);
        cs.setClassId(classId);
        cs.setStatus(1);
        return cs;
    }

    private HomeworkSubmission submission(long homeworkId, int status) {
        HomeworkSubmission s = new HomeworkSubmission();
        s.setHomeworkId(homeworkId);
        s.setStatus(status);
        return s;
    }
}
