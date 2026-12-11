-- ============================================================
-- V36: 教师公开档案（家长报名前查看教师介绍）
--
-- user 表新增 8 列：
--   teacher_bio            简介
--   teacher_avatar_url     头像（复用 /api/files 受保护文件）
--   teacher_years          教龄（年）
--   teacher_education      学历
--   teacher_qualification  资质/证书
--   teacher_style          教学风格
--   teacher_honors         荣誉
--   teacher_public         是否对外展示（1-展示，0-不展示，默认 0）
--
-- 幂等：MySQL ALTER TABLE 隐式提交、无法回滚，逐列 EXISTS 判断。
-- ============================================================

SET NAMES utf8mb4;

SET @ddl = (
  SELECT IF(
    EXISTS (
      SELECT 1 FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'user'
        AND COLUMN_NAME = 'teacher_bio'
    ),
    'SELECT 1',
    'ALTER TABLE `user` ADD COLUMN teacher_bio VARCHAR(1000) NULL COMMENT ''教师简介（家长可见）'''
  )
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl = (
  SELECT IF(
    EXISTS (
      SELECT 1 FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'user'
        AND COLUMN_NAME = 'teacher_avatar_url'
    ),
    'SELECT 1',
    'ALTER TABLE `user` ADD COLUMN teacher_avatar_url VARCHAR(255) NULL COMMENT ''教师头像（/api/files 受保护文件地址）'''
  )
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl = (
  SELECT IF(
    EXISTS (
      SELECT 1 FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'user'
        AND COLUMN_NAME = 'teacher_years'
    ),
    'SELECT 1',
    'ALTER TABLE `user` ADD COLUMN teacher_years INT NULL COMMENT ''教龄（年）'''
  )
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl = (
  SELECT IF(
    EXISTS (
      SELECT 1 FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'user'
        AND COLUMN_NAME = 'teacher_education'
    ),
    'SELECT 1',
    'ALTER TABLE `user` ADD COLUMN teacher_education VARCHAR(100) NULL COMMENT ''学历'''
  )
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl = (
  SELECT IF(
    EXISTS (
      SELECT 1 FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'user'
        AND COLUMN_NAME = 'teacher_qualification'
    ),
    'SELECT 1',
    'ALTER TABLE `user` ADD COLUMN teacher_qualification VARCHAR(200) NULL COMMENT ''资质/证书'''
  )
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl = (
  SELECT IF(
    EXISTS (
      SELECT 1 FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'user'
        AND COLUMN_NAME = 'teacher_style'
    ),
    'SELECT 1',
    'ALTER TABLE `user` ADD COLUMN teacher_style VARCHAR(500) NULL COMMENT ''教学风格'''
  )
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl = (
  SELECT IF(
    EXISTS (
      SELECT 1 FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'user'
        AND COLUMN_NAME = 'teacher_honors'
    ),
    'SELECT 1',
    'ALTER TABLE `user` ADD COLUMN teacher_honors VARCHAR(500) NULL COMMENT ''荣誉'''
  )
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl = (
  SELECT IF(
    EXISTS (
      SELECT 1 FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'user'
        AND COLUMN_NAME = 'teacher_public'
    ),
    'SELECT 1',
    'ALTER TABLE `user` ADD COLUMN teacher_public TINYINT NOT NULL DEFAULT 0 COMMENT ''1-对外展示，0-不展示'''
  )
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
