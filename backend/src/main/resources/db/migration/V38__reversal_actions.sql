-- ============================================================
-- V38: 回正（撤销/作废）动作所需字段
--   1) payment_record：作废状态与作废审计信息
--   2) schedule_lesson：结课时间（撤销结课时清空）
--   3) exam_signup：证书状态（1-有效，2-已撤销；NULL 视为历史有效）
--
-- 幂等策略同 V16/V37：ALTER TABLE 隐式提交，先查 information_schema
-- 再决定是否执行，重复执行不会因 "Duplicate column name" 失败。
-- ============================================================

-- payment_record.status
SET @ddl = (
  SELECT IF(
    EXISTS (SELECT 1 FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'payment_record' AND COLUMN_NAME = 'status'),
    'SELECT 1',
    'ALTER TABLE payment_record ADD COLUMN status TINYINT NOT NULL DEFAULT 1 COMMENT ''1-正常，2-已作废'' AFTER remark'
  )
);
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- payment_record.void_reason
SET @ddl = (
  SELECT IF(
    EXISTS (SELECT 1 FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'payment_record' AND COLUMN_NAME = 'void_reason'),
    'SELECT 1',
    'ALTER TABLE payment_record ADD COLUMN void_reason VARCHAR(200) NULL COMMENT ''作废原因'' AFTER status'
  )
);
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- payment_record.void_time
SET @ddl = (
  SELECT IF(
    EXISTS (SELECT 1 FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'payment_record' AND COLUMN_NAME = 'void_time'),
    'SELECT 1',
    'ALTER TABLE payment_record ADD COLUMN void_time DATETIME NULL COMMENT ''作废时间'' AFTER void_reason'
  )
);
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- payment_record.void_operator_id
SET @ddl = (
  SELECT IF(
    EXISTS (SELECT 1 FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'payment_record' AND COLUMN_NAME = 'void_operator_id'),
    'SELECT 1',
    'ALTER TABLE payment_record ADD COLUMN void_operator_id BIGINT NULL COMMENT ''作废操作人'' AFTER void_time'
  )
);
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- schedule_lesson.complete_time
SET @ddl = (
  SELECT IF(
    EXISTS (SELECT 1 FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'schedule_lesson' AND COLUMN_NAME = 'complete_time'),
    'SELECT 1',
    'ALTER TABLE schedule_lesson ADD COLUMN complete_time DATETIME NULL COMMENT ''结课时间（撤销结课时清空）'' AFTER status'
  )
);
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- exam_signup.certificate_status
SET @ddl = (
  SELECT IF(
    EXISTS (SELECT 1 FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'exam_signup' AND COLUMN_NAME = 'certificate_status'),
    'SELECT 1',
    'ALTER TABLE exam_signup ADD COLUMN certificate_status TINYINT NULL COMMENT ''1-有效，2-已撤销；NULL 视为历史有效'' AFTER status'
  )
);
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
