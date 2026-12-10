-- 2026-12-10 数据一致性修复（幂等）
-- 1) 续费种子账户 16-27 只有余额、没有开通流水：补记一条「续费开通」流水。
--    仅处理「余额=总课时（未消费）且完全无流水」的账户，不重复插入。
INSERT INTO `lesson_flow` (account_id, student_id, lesson_id, source_type, source_id,
                           change_amount, change_type, before_balance, after_balance,
                           remark, create_time, update_time)
SELECT la.id, la.student_id, NULL, 1, p.id,
       la.total_lessons, 1, 0, la.total_lessons,
       CONCAT(COALESCE(p.remark, '续费'), '-开通课时流水补录'),
       COALESCE(p.pay_time, la.create_time), COALESCE(p.pay_time, la.create_time)
FROM `lesson_account` la
LEFT JOIN `payment_record` p
       ON p.id = la.id AND p.student_id = la.student_id
      AND p.course_id = la.course_id AND p.is_deleted = 0
WHERE la.id BETWEEN 16 AND 27
  AND la.is_deleted = 0
  AND la.total_lessons > 0
  AND la.remaining_lessons = la.total_lessons
  AND NOT EXISTS (SELECT 1 FROM `lesson_flow` f
                  WHERE f.account_id = la.id AND f.is_deleted = 0);

-- 2) 历史考勤 required_lessons 为 0：按已记录的 deduct_lessons 回填「应扣课时」。
--    只补 deduct>0 的历史行；请假/缺勤（deduct=0）保持 0，新写入逻辑不变。
UPDATE `attendance`
SET required_lessons = deduct_lessons
WHERE is_deleted = 0
  AND required_lessons = 0
  AND deduct_lessons > 0;
