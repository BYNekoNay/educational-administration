package com.pzhu.eduadmin.modules.learning.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.pzhu.eduadmin.modules.learning.entity.LearningRecord;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface LearningRecordMapper extends BaseMapper<LearningRecord> {

    /**
     * 批量插入学情记录（单条 SQL，消除逐条 insert 的 N+1 往返）。
     * 自定义 SQL 不经过 MyBatis-Plus 自动填充，故显式写入时间与逻辑删除位。
     */
    @Insert("<script>INSERT INTO learning_record " +
            "(lesson_id, student_id, teacher_comment, growth_tag, create_time, update_time, is_deleted) VALUES " +
            "<foreach collection='list' item='r' separator=','>" +
            "(#{r.lessonId}, #{r.studentId}, #{r.teacherComment}, #{r.growthTag}, NOW(), NOW(), 0)" +
            "</foreach></script>")
    int batchInsert(@Param("list") List<LearningRecord> list);
}
