package com.pzhu.eduadmin.modules.learning.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.pzhu.eduadmin.modules.learning.entity.StudentGrowthReport;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDate;

@Mapper
public interface StudentGrowthReportMapper extends BaseMapper<StudentGrowthReport> {

    /**
     * 按唯一键查询（含逻辑删除行）：uk_student_period 不含 is_deleted，
     * 重建同一周期报告前必须先看历史行并恢复，否则唯一键冲突。
     */
    @Select("SELECT * FROM student_growth_report "
            + "WHERE student_id = #{studentId} AND period_type = #{periodType} "
            + "AND period_start = #{periodStart} LIMIT 1")
    StudentGrowthReport selectByPeriodIncludeDeleted(@Param("studentId") Long studentId,
                                                     @Param("periodType") Integer periodType,
                                                     @Param("periodStart") LocalDate periodStart);

    /** 恢复逻辑删除行（复用唯一键，避免物理删除重建） */
    @Update("UPDATE student_growth_report SET is_deleted = 0 WHERE id = #{id}")
    int restoreDeleted(@Param("id") Long id);
}
