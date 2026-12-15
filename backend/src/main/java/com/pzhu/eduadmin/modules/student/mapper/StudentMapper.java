package com.pzhu.eduadmin.modules.student.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.pzhu.eduadmin.modules.student.entity.Student;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.Collection;
import java.util.List;
import java.util.Map;

@Mapper
public interface StudentMapper extends BaseMapper<Student> {

    /**
     * 绕过 @TableLogic 批量查询学员姓名（含已逻辑删除的学员）。
     *
     * <p>用途：历史流水/历史退费/历史考勤等场景需要按 student_id 关联出当时姓名，
     * 学员可能被退课/退费后软删（is_deleted=1），若走 selectBatchIds 会被拦截器过滤掉，
     * 导致历史记录显示空姓名。这里用 @Select + Map<String,Object> 返回类型，让
     * LogicDeleteInnerInterceptor 解析不到 TableInfo，不会追加 is_deleted=0 条件。</p>
     *
     * <p>返回结果：[{id:1, name:"刘小小"}, {id:2, name:"陈朵朵"}, ...]（含已软删学员）</p>
     */
    @Select("<script>SELECT id, name FROM student WHERE id IN <foreach collection='ids' item='id' open='(' separator=',' close=')'>#{id}</foreach></script>")
    List<Map<String, Object>> selectNamesByIdsIncludeDeleted(@Param("ids") Collection<Long> ids);

    /**
     * 绕过 @TableLogic 按姓名模糊匹配学员 ID（含已逻辑删除的学员）。
     *
     * <p>用途：财务列表的关键词搜索。列表本身用 {@code *IncludeDeleted} 通道显示
     * 已软删学员的姓名，因此搜索也必须同口径——否则会出现"列表显示得出来、
     * 搜索却搜不到"的隐蔽不一致（比完全不搜索更难发现）。</p>
     *
     * <p>同样以 @Select + Map 返回，让 LogicDeleteInnerInterceptor 解析不到
     * TableInfo，不会追加 is_deleted=0 条件。名称经 #{name} 参数化，无注入风险。</p>
     */
    @Select("SELECT id, name FROM student WHERE name LIKE CONCAT('%', #{name}, '%')")
    List<Map<String, Object>> selectIdsByNameLikeIncludeDeleted(@Param("name") String name);

    /** 学员可用剩余课时合计（只统计未过期账户，与考勤扣课时口径一致） */
    @Select("<script>SELECT student_id, SUM(remaining_lessons) AS amount FROM lesson_account "
            + "WHERE is_deleted = 0 AND (expire_date IS NULL OR expire_date &gt;= CURDATE()) AND student_id IN "
            + "<foreach collection='ids' item='id' open='(' separator=',' close=')'>#{id}</foreach> "
            + "GROUP BY student_id</script>")
    List<Map<String, Object>> selectRemainingLessonsByStudentIds(@Param("ids") Collection<Long> ids);

    /**
     * 学员剩余课时按课程拆分（INC-52）：用于列表「剩余课时」列的 hover 明细。
     * 口径与 {@link #selectRemainingLessonsByStudentIds} 完全一致（未过期账户 + 软删过滤），
     * 保证明细求和 = 列表合计。
     */
    @Select("<script>SELECT a.student_id AS student_id, a.course_id AS course_id, "
            + "COALESCE(c.name, CONCAT('课程#', a.course_id)) AS course_name, "
            + "SUM(a.remaining_lessons) AS amount FROM lesson_account a "
            + "LEFT JOIN course c ON c.id = a.course_id AND c.is_deleted = 0 "
            + "WHERE a.is_deleted = 0 AND (a.expire_date IS NULL OR a.expire_date &gt;= CURDATE()) AND a.student_id IN "
            + "<foreach collection='ids' item='id' open='(' separator=',' close=')'>#{id}</foreach> "
            + "GROUP BY a.student_id, a.course_id, c.name "
            + "ORDER BY a.student_id, a.course_id</script>")
    List<Map<String, Object>> selectRemainingByCourse(@Param("ids") Collection<Long> ids);

    /** 学员欠费课时合计（attendance.arrear_lessons>0 按学员聚合） */
    @Select("<script>SELECT student_id, SUM(arrear_lessons) AS amount FROM attendance "
            + "WHERE is_deleted = 0 AND arrear_lessons &gt; 0 AND student_id IN "
            + "<foreach collection='ids' item='id' open='(' separator=',' close=')'>#{id}</foreach> "
            + "GROUP BY student_id</script>")
    List<Map<String, Object>> selectArrearsByStudentIds(@Param("ids") Collection<Long> ids);

    /** 学员最近一次考勤课次日期（attendance -> schedule_lesson.lesson_date 取 MAX） */
    @Select("<script>SELECT a.student_id AS student_id, MAX(l.lesson_date) AS lesson_date "
            + "FROM attendance a JOIN schedule_lesson l ON a.lesson_id = l.id "
            + "WHERE a.is_deleted = 0 AND l.is_deleted = 0 AND a.student_id IN "
            + "<foreach collection='ids' item='id' open='(' separator=',' close=')'>#{id}</foreach> "
            + "GROUP BY a.student_id</script>")
    List<Map<String, Object>> selectLastLessonDatesByStudentIds(@Param("ids") Collection<Long> ids);

    /** 学员报名合同记录（按 id 倒序，调用方取每个学员最新一条） */
    @Select("<script>SELECT student_id, status FROM enrollment_contract "
            + "WHERE is_deleted = 0 AND student_id IN "
            + "<foreach collection='ids' item='id' open='(' separator=',' close=')'>#{id}</foreach> "
            + "ORDER BY id DESC</script>")
    List<Map<String, Object>> selectContractsByStudentIds(@Param("ids") Collection<Long> ids);
}
