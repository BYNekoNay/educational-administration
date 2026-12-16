package com.pzhu.eduadmin.modules.finance.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.pzhu.eduadmin.modules.finance.entity.CoursePackage;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface CoursePackageMapper extends BaseMapper<CoursePackage> {

    /** 历史收据等审计场景需要读取已软删套餐名称，绕过 @TableLogic 过滤。 */
    @Select("SELECT * FROM course_package WHERE id = #{id} LIMIT 1")
    CoursePackage selectByIdIncludeDeleted(@Param("id") Long id);
}
