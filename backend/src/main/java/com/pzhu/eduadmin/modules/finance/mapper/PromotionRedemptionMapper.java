package com.pzhu.eduadmin.modules.finance.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.pzhu.eduadmin.modules.finance.entity.PromotionRedemption;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface PromotionRedemptionMapper extends BaseMapper<PromotionRedemption> {

    /** 每生有效核销次数（status=1）。 */
    @Select("SELECT COUNT(*) FROM promotion_redemption " +
            "WHERE promotion_id = #{promotionId} AND student_id = #{studentId} " +
            "AND status = 1 AND is_deleted = 0")
    long countActiveByStudent(@Param("promotionId") Long promotionId,
                              @Param("studentId") Long studentId);

    /** 按缴费记录查有效核销（用于退费撤销与收据展示）。 */
    @Select("SELECT * FROM promotion_redemption WHERE payment_record_id = #{paymentId} " +
            "AND status = 1 AND is_deleted = 0 LIMIT 1")
    PromotionRedemption selectActiveByPaymentId(@Param("paymentId") Long paymentId);

    /** 退费撤销核销：仅撤销仍有效的记录。 */
    @Update("UPDATE promotion_redemption SET status = 2, revoked_at = NOW(), " +
            "revoke_reason = #{reason}, update_time = NOW() " +
            "WHERE payment_record_id = #{paymentId} AND status = 1 AND is_deleted = 0")
    int revokeByPaymentId(@Param("paymentId") Long paymentId, @Param("reason") String reason);
}
