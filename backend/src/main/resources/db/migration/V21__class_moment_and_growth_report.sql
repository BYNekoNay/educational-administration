-- V21: 课堂瞬间 + 阶段成长报告（B2）
--
-- 1) class_moment：教师发布的课堂瞬间（正文 + 最多 9 张图）。
--    client_token 为客户端生成的幂等键（防连点重复发布），唯一键兜底。
-- 2) student_growth_report：按「学员 + 周期类型 + 周期开始日」唯一的阶段报告。
--    uk_student_period 不含 is_deleted，删除后重建需先恢复历史行（仓库通用约定）。
-- 3) learning_record 补 (student_id, create_time) 索引，供成长报告按周期扫描学情。
--
-- 幂等约束：建表用 CREATE TABLE IF NOT EXISTS；加索引前先查
-- information_schema.STATISTICS，避免重复执行时 Duplicate key name。

CREATE TABLE IF NOT EXISTS `class_moment` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  class_id BIGINT NOT NULL COMMENT '班级ID',
  lesson_id BIGINT NULL COMMENT '关联课次ID（可空：非课次场景）',
  teacher_id BIGINT NOT NULL COMMENT '发布教师用户ID',
  content VARCHAR(500) COMMENT '瞬间正文',
  image_urls VARCHAR(2000) COMMENT '图片路径 JSON 数组（最多 9 张，复用 /api/files/upload）',
  client_token VARCHAR(64) NULL COMMENT '客户端幂等键（防连点重复发布）',
  status TINYINT NOT NULL DEFAULT 1 COMMENT '1-正常，2-隐藏',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  UNIQUE KEY uk_client_token (client_token),
  INDEX idx_class_time (class_id, create_time),
  INDEX idx_lesson (lesson_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='课堂瞬间';

CREATE TABLE IF NOT EXISTS `student_growth_report` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  student_id BIGINT NOT NULL COMMENT '学员ID',
  period_type TINYINT NOT NULL COMMENT '1-月度，2-学期',
  period_start DATE NOT NULL COMMENT '统计周期开始日',
  period_end DATE NOT NULL COMMENT '统计周期结束日',
  stats_json TEXT COMMENT '统计快照 JSON（出勤/实消课时/证书/学情标签/作业三分类）',
  teacher_comment VARCHAR(1000) COMMENT '教师总评',
  teacher_id BIGINT NULL COMMENT '撰写/归属教师用户ID',
  status TINYINT NOT NULL DEFAULT 1 COMMENT '1-草稿，2-已发布',
  version INT NOT NULL DEFAULT 1 COMMENT '统计快照版本（重算 +1，CAS 乐观锁）',
  published_at DATETIME NULL COMMENT '发布时间',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  UNIQUE KEY uk_student_period (student_id, period_type, period_start)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='阶段成长报告';

SET @has_lr_student_time := (
  SELECT COUNT(*) FROM information_schema.STATISTICS
  WHERE TABLE_SCHEMA = DATABASE()
    AND TABLE_NAME = 'learning_record'
    AND INDEX_NAME = 'idx_student_time'
);
SET @lr_student_time_sql := IF(@has_lr_student_time = 0,
  'ALTER TABLE `learning_record` ADD INDEX `idx_student_time` (`student_id`, `create_time`)',
  'SELECT 1');
PREPARE lr_student_time_stmt FROM @lr_student_time_sql;
EXECUTE lr_student_time_stmt;
DEALLOCATE PREPARE lr_student_time_stmt;
