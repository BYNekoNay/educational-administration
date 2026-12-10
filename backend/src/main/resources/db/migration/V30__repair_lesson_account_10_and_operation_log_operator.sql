-- 2026-12-09 数据一致性修复（幂等）
-- 1) lesson_account id=10 的流水链断档：原为 16→15 后直接 15→13，但业务上退费前应还有 1 次 -1。
--    补记缺失流水（source_type=5 人工调整），并把账户余额对齐到流水末值 12。
--    仅在「余额=13 且最后一条流水 after_balance=12」时触发；新初始化的库不会命中。
INSERT INTO `lesson_flow` (account_id, student_id, lesson_id, source_type, source_id,
                           change_amount, change_type, before_balance, after_balance, remark)
SELECT la.id, la.student_id, NULL, 5, NULL,
       -1.00, 4, 15.00, 14.00, '历史数据校正-补齐主持J班缺失的1课时扣减'
FROM `lesson_account` la
WHERE la.id = 10
  AND la.remaining_lessons = 13.00
  AND (SELECT f.after_balance FROM `lesson_flow` f
       WHERE f.account_id = 10 AND f.is_deleted = 0
       ORDER BY f.id DESC LIMIT 1) = 12.00
  AND NOT EXISTS (SELECT 1 FROM `lesson_flow` f2
                  WHERE f2.account_id = 10 AND f2.after_balance = 14.00 AND f2.is_deleted = 0);

UPDATE `lesson_account` la
SET la.remaining_lessons = 12.00
WHERE la.id = 10
  AND la.remaining_lessons = 13.00
  AND EXISTS (SELECT 1 FROM `lesson_flow` f
              WHERE f.account_id = 10
                AND f.remark = '历史数据校正-补齐主持J班缺失的1课时扣减'
                AND f.is_deleted = 0);

-- 2) 历史操作日志 operator_name 为空：按 operator_id 关联用户表回填，仍无对应用户则记 system。
UPDATE `operation_log` l
LEFT JOIN `user` u ON u.id = l.operator_id
SET l.operator_name = COALESCE(NULLIF(l.operator_name, ''), u.username, 'system')
WHERE l.operator_name IS NULL OR l.operator_name = '';
