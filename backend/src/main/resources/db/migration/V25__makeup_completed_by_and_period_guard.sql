-- ============================================================
-- V25: 补课完成审计 + 排课时段引用保护配套
--
-- 1) makeup_lesson.completed_by：记录完成补课的操作人（教师/教务 ID），
--    与 operator_id（安排人）区分，便于课后审计。
--
-- 幂等：information_schema.COLUMNS 判定 + PREPARE，可重复执行。
-- ============================================================

SET NAMES utf8mb4;

SET @ddl = (
  SELECT IF(
    EXISTS (SELECT 1 FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'makeup_lesson'
              AND COLUMN_NAME = 'completed_by'),
    'SELECT 1',
    'ALTER TABLE makeup_lesson ADD COLUMN completed_by BIGINT NULL COMMENT ''完成补课操作人（教师/教务ID）'''
  )
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
