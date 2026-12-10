-- ============================================================
-- V29: 欠费核销 + 结课考勤待补录 + 合同强约束 + 合同终止关联退费单
--
-- 1) schedule_lesson.attendance_pending：结课时考勤不全的「待补录」标记。
-- 2) enrollment_contract.refund_record_id：退费通过后终止合同并关联退费单。
-- 3) sys_config：通知外发通道、合同强约束开关（默认关闭）。
--
-- 幂等：information_schema.COLUMNS 判断 + INSERT IGNORE。
-- ============================================================

SET NAMES utf8mb4;

-- ------------------------------------------------------------
-- 1) 结课考勤待补录标记
-- ------------------------------------------------------------
SET @ddl = (
  SELECT IF(
    EXISTS (SELECT 1 FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'schedule_lesson'
              AND COLUMN_NAME = 'attendance_pending'),
    'SELECT 1',
    'ALTER TABLE schedule_lesson ADD COLUMN attendance_pending TINYINT NOT NULL DEFAULT 0 COMMENT ''结课考勤待补录：0-否 1-是'' AFTER status'
  )
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ------------------------------------------------------------
-- 1.1) 历史数据回填：仅当月已结课且仍有活跃学员无有效考勤（1-4）的课次标记待补录，
--      避免把多年前的历史课次全部标红。
-- ------------------------------------------------------------
UPDATE schedule_lesson sl
SET sl.attendance_pending = CASE WHEN EXISTS (
        SELECT 1 FROM class_student cs
        WHERE cs.class_id = sl.class_id
          AND cs.status = 1
          AND NOT EXISTS (
              SELECT 1 FROM attendance a
              WHERE a.lesson_id = sl.id
                AND a.student_id = cs.student_id
                AND a.status IN (1, 2, 3, 4)
          )
    ) THEN 1 ELSE 0 END
WHERE sl.status = 2
  AND sl.lesson_date >= DATE_FORMAT(CURDATE(), '%Y-%m-01');

-- ------------------------------------------------------------
-- 2) 合同终止关联退费单
-- ------------------------------------------------------------
SET @ddl = (  SELECT IF(
    EXISTS (SELECT 1 FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'enrollment_contract'
              AND COLUMN_NAME = 'refund_record_id'),
    'SELECT 1',
    'ALTER TABLE enrollment_contract ADD COLUMN refund_record_id BIGINT NULL COMMENT ''退费终止关联的退费单ID'' AFTER signed_time'
  )
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 合同状态扩展：1-待签署，2-已签署，3-已归档，4-已终止
ALTER TABLE enrollment_contract
  MODIFY COLUMN status TINYINT NOT NULL DEFAULT 1 COMMENT '1-待签署，2-已签署，3-已归档，4-已终止';

-- 课时流水新增来源类型：6-欠费核销
ALTER TABLE lesson_flow
  MODIFY COLUMN source_type TINYINT NOT NULL COMMENT '1-充值，2-考勤消费，3-回冲，4-退费，5-人工调整，6-欠费核销';

-- ------------------------------------------------------------
-- 3) 新增系统参数（默认关闭合同强约束）
-- ------------------------------------------------------------
INSERT IGNORE INTO `sys_config`
  (config_key, config_value, value_type, group_code, description, editable)
VALUES
  ('notification.outbound_channel', 'SMS', 'STRING', 'BUSINESS',
   '通知外发通道：NONE/SMS/WECHAT（未配置真实凭据时以 [模拟] 标注）', 1),
  ('enrollment.contract_required', 'false', 'BOOLEAN', 'BUSINESS',
   '开启后未签署报名合同禁止排课与上课', 1);
