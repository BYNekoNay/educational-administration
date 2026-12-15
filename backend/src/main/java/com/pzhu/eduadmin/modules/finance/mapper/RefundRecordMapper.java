package com.pzhu.eduadmin.modules.finance.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.pzhu.eduadmin.modules.finance.entity.RefundRecord;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

import java.math.BigDecimal;

@Mapper
public interface RefundRecordMapper extends BaseMapper<RefundRecord> {

    @Select("SELECT COALESCE(SUM(amount), 0) FROM refund_record WHERE enrollment_id = #{enrollmentId} AND status = 2 AND is_deleted = 0")
    BigDecimal sumApprovedByEnrollmentId(Long enrollmentId);

    /**
     * 该报名累计已退课时数（仅审核通过）。
     * <p>课时账户按 (student_id, course_id) 共享，同一学员同课程多次报名共用一个余额，
     * 退费必须限定在本报名自身购买 - 已退的课时范围内，否则会扣掉其他报名的课时（INC-05）。</p>
     */
    @Select("SELECT COALESCE(SUM(lesson_count), 0) FROM refund_record WHERE enrollment_id = #{enrollmentId} AND status = 2 AND is_deleted = 0")
    BigDecimal sumApprovedLessonCountByEnrollmentId(Long enrollmentId);

    /**
     * 同上，但排除指定退费单。
     * <p>审核流程里「先 CAS 置 status=2，再执行退费」，此时当前单已被计入已退课时，
     * 计算本次可退上限必须把自己排除，否则全额退费会被算成「已退完、无可退」。</p>
     */
    @Select("SELECT COALESCE(SUM(lesson_count), 0) FROM refund_record WHERE enrollment_id = #{enrollmentId} AND status = 2 AND is_deleted = 0 AND id <> #{excludeId}")
    BigDecimal sumApprovedLessonCountByEnrollmentIdExcluding(@org.apache.ibatis.annotations.Param("enrollmentId") Long enrollmentId,
                                                              @org.apache.ibatis.annotations.Param("excludeId") Long excludeId);
}
