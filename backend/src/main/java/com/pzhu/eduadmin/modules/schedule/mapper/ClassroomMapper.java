package com.pzhu.eduadmin.modules.schedule.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.pzhu.eduadmin.modules.schedule.entity.Classroom;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface ClassroomMapper extends BaseMapper<Classroom> {

    /**
     * 行锁读取教室（INC-35）：教室预约的并发互斥靠它串行化，
     * 单纯「先查重叠再插入、插入后再数一次」在 REPEATABLE READ 下两个事务互相看不见对方的新行，
     * 后置校验形同虚设。
     */
    @Select("SELECT * FROM classroom WHERE id = #{id} AND is_deleted = 0 FOR UPDATE")
    Classroom selectByIdForUpdate(@Param("id") Long id);
}
