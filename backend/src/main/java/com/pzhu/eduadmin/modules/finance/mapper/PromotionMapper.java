package com.pzhu.eduadmin.modules.finance.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.pzhu.eduadmin.modules.finance.entity.Promotion;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface PromotionMapper extends BaseMapper<Promotion> {

    /**
     * 锁定优惠券行（事务内 FOR UPDATE）。
     * 核销前先锁行，串行化同一张券的并发领取，再叠加条件更新做配额兜底。
     */
    @Select("SELECT * FROM promotion WHERE id = #{id} AND is_deleted = 0 FOR UPDATE")
    Promotion selectByIdForUpdate(@Param("id") Long id);

    /**
     * 原子占用一次配额：仅当券仍启用且未超总量时成功。
     * total_quota 为 NULL 表示不限量。
     */
    @Update("UPDATE promotion SET used_count = used_count + 1, update_time = NOW() " +
            "WHERE id = #{id} AND is_deleted = 0 AND status = 1 " +
            "AND (total_quota IS NULL OR used_count < total_quota)")
    int incrementUsedCount(@Param("id") Long id);

    /** 退费回退配额（仅 quota_return_on_refund=1 且课时未消耗时由服务层调用）。 */
    @Update("UPDATE promotion SET used_count = used_count - 1, update_time = NOW() " +
            "WHERE id = #{id} AND is_deleted = 0 AND used_count > 0")
    int decrementUsedCount(@Param("id") Long id);
}
