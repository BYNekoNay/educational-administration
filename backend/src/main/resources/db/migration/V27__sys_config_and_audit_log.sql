-- ============================================================
-- V27: 系统业务参数 + 操作日志审计增强
--
-- 1) sys_config：可配置业务参数（6 项，与既有硬编码默认值一致）。
-- 2) operation_log.operator_name：操作人/登录尝试账号快照。
-- 3) operation_log(target_type, target_id) 索引：按业务对象反查时间线。
--
-- 幂等：CREATE TABLE IF NOT EXISTS / INSERT IGNORE /
--       information_schema.COLUMNS + PREPARE / information_schema.STATISTICS + PREPARE。
-- ============================================================

SET NAMES utf8mb4;

-- ------------------------------------------------------------
-- 1. 系统业务参数
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `sys_config` (
  config_key VARCHAR(64) PRIMARY KEY COMMENT '参数键',
  config_value VARCHAR(255) NOT NULL COMMENT '参数值',
  value_type VARCHAR(16) NOT NULL COMMENT 'INT/DECIMAL/BOOLEAN/STRING',
  group_code VARCHAR(32) NOT NULL DEFAULT 'BUSINESS' COMMENT '参数分组',
  description VARCHAR(255) NOT NULL COMMENT '参数说明',
  editable TINYINT NOT NULL DEFAULT 1 COMMENT '1-可在线编辑，0-只读',
  operator_id BIGINT NULL COMMENT '最后修改人',
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='系统业务参数';

INSERT IGNORE INTO `sys_config`
  (config_key, config_value, value_type, group_code, description, editable)
VALUES
  ('enrollment.hold_hours', '24', 'INT', 'BUSINESS', '报名审核通过后的留位时长（小时）', 1),
  ('lesson_account.default_valid_years', '1', 'INT', 'BUSINESS', '新课时账户默认有效期（年）', 1),
  ('reminder.low_lesson_threshold', '3', 'DECIMAL', 'BUSINESS', '低课时预警阈值（节）', 1),
  ('reminder.expiry_warning_days', '7', 'INT', 'BUSINESS', '课时到期提醒提前天数（天）', 1),
  ('reminder.lesson_ahead_max_minutes', '120', 'INT', 'BUSINESS', '上课提醒最远提前分钟数', 1),
  ('reminder.lesson_ahead_min_minutes', '30', 'INT', 'BUSINESS', '上课提醒最近提前分钟数', 1);

-- ------------------------------------------------------------
-- 2. operation_log.operator_name
-- ------------------------------------------------------------
SET @ddl = (
  SELECT IF(
    EXISTS (SELECT 1 FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'operation_log'
              AND COLUMN_NAME = 'operator_name'),
    'SELECT 1',
    'ALTER TABLE operation_log ADD COLUMN operator_name VARCHAR(64) NULL COMMENT ''操作人/登录尝试账号快照'''
  )
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ------------------------------------------------------------
-- 3. operation_log(target_type, target_id)
-- ------------------------------------------------------------
SET @ddl = (
  SELECT IF(
    EXISTS (SELECT 1 FROM information_schema.STATISTICS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'operation_log'
              AND INDEX_NAME = 'idx_target'),
    'SELECT 1',
    'CREATE INDEX idx_target ON operation_log (target_type, target_id)'
  )
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
