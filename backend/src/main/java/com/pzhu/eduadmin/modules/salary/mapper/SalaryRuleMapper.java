package com.pzhu.eduadmin.modules.salary.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.pzhu.eduadmin.modules.salary.entity.SalaryRule;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface SalaryRuleMapper extends BaseMapper<SalaryRule> {

    /**
     * INC-99：查出某教师某课程下已被逻辑删除的薪资规则（最近一次删除的）。
     * MyBatis-Plus 的逻辑删除会自动给常规查询加 is_deleted = 0，这里必须用原生 SQL 绕过，
     * 否则「删掉规则 → 想重建同一教师同一课程」永远建不回来。
     */
    @Select("SELECT * FROM salary_rule WHERE teacher_id = #{teacherId} AND course_id = #{courseId} "
            + "AND is_deleted = 1 ORDER BY update_time DESC, id DESC LIMIT 1")
    SalaryRule selectSoftDeleted(@Param("teacherId") Long teacherId, @Param("courseId") Long courseId);

    /**
     * INC-99：复活被逻辑删除的规则并覆盖费率参数。
     * 走原生 UPDATE 是因为 updateById 同样会被逻辑删除条件过滤掉。
     */
    @Update("UPDATE salary_rule SET is_deleted = 0, lesson_unit_price = #{price}, "
            + "substitute_rate = #{rate}, update_time = NOW() WHERE id = #{id} AND is_deleted = 1")
    int reviveWithParams(@Param("id") Long id,
                         @Param("price") java.math.BigDecimal price,
                         @Param("rate") java.math.BigDecimal rate);
}
