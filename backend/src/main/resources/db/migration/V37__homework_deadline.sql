-- ============================================================
-- V37: 作业截止时间
--   homework 增加 deadline DATETIME NULL
--   - 可为空：不强制所有作业都有截止时间
--   - 业务层在创建/更新提交时校验不得早于当前时间
--
-- 幂等策略同 V16/V28：ALTER TABLE 隐式提交，先查 information_schema
-- 再决定是否执行，重复执行不会因 "Duplicate column name" 失败。
-- ============================================================

SET @ddl = (
  SELECT IF(
    EXISTS (
      SELECT 1 FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'homework'
        AND COLUMN_NAME = 'deadline'
    ),
    'SELECT 1',
    'ALTER TABLE homework ADD COLUMN deadline DATETIME NULL COMMENT ''作业截止时间'' AFTER attachment_url'
  )
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
