package com.pzhu.eduadmin.modules.attendance.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.pzhu.eduadmin.modules.attendance.entity.Attendance;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDate;

@Mapper
public interface AttendanceMapper extends BaseMapper<Attendance> {

    /** 区间内有效考勤总数（按课次日期过滤，用于本月到课率）。 */
    @Select("SELECT COUNT(*) FROM attendance a JOIN schedule_lesson l ON a.lesson_id = l.id "
            + "WHERE a.is_deleted = 0 AND l.is_deleted = 0 AND a.status IN (1,2,3,4) "
            + "AND l.lesson_date BETWEEN #{start} AND #{end}")
    long countEffectiveInRange(@Param("start") LocalDate start, @Param("end") LocalDate end);

    /** 区间内到课（到课+迟到）总数。 */
    @Select("SELECT COUNT(*) FROM attendance a JOIN schedule_lesson l ON a.lesson_id = l.id "
            + "WHERE a.is_deleted = 0 AND l.is_deleted = 0 AND a.status IN (1,2) "
            + "AND l.lesson_date BETWEEN #{start} AND #{end}")
    long countAttendedInRange(@Param("start") LocalDate start, @Param("end") LocalDate end);
}
