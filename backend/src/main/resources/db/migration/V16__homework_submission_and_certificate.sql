-- ============================================================
-- V16: 作业提交批改 + 考级发证时间
--   1) 新增 homework_submission 作业提交批改表
--      - 唯一键 uk_homework_student (homework_id, student_id)：一名学员对一份作业只有一条提交记录，
--        再次提交走 UPDATE 覆盖（已批改的记录由服务层拒绝覆盖）
--      - status 语义：0-未提交不落库（以"无记录"表达，教师端名册左连接推导），
--        1-已提交待批改，2-已批改
--      - score VARCHAR(20)：兼容分数（95）与等级（A / B+）
--   2) exam_signup 增加 certificate_issued_at 发证时间
--      - certificate_no / certificate_file_url / status(3-已发证) V6 之前已存在，直接复用
--
-- 幂等策略同 V10/V11：ALTER TABLE 隐式提交，中途失败重跑不能因
-- "Duplicate column name / Duplicate key name / Table already exists" 卡死。
-- ============================================================

-- 1) homework_submission 新表（IF NOT EXISTS 幂等）
CREATE TABLE IF NOT EXISTS `homework_submission` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  homework_id BIGINT NOT NULL COMMENT '作业ID',
  student_id BIGINT NOT NULL COMMENT '学员ID',
  parent_user_id BIGINT NOT NULL COMMENT '提交家长用户ID',
  content VARCHAR(1000) COMMENT '提交内容',
  attachment_urls VARCHAR(2000) COMMENT '附件路径 JSON 数组（复用 /api/files/upload）',
  status TINYINT NOT NULL DEFAULT 1 COMMENT '1-已提交待批改，2-已批改（0-未提交不落库，以无记录表达）',
  score VARCHAR(20) COMMENT '评分或等级（95 / A / B+）',
  teacher_comment VARCHAR(500) COMMENT '教师批改评语',
  reviewer_teacher_id BIGINT COMMENT '批改教师用户ID',
  submitted_at DATETIME COMMENT '最近提交时间',
  reviewed_at DATETIME COMMENT '批改时间',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  UNIQUE KEY uk_homework_student (homework_id, student_id),
  INDEX idx_student_status (student_id, status),
  INDEX idx_homework_status (homework_id, status),
  INDEX idx_reviewer (reviewer_teacher_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='作业提交与批改';

-- 2) exam_signup.certificate_issued_at（幂等添加）
SET @ddl = (
  SELECT IF(
    EXISTS (
      SELECT 1 FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'exam_signup'
        AND COLUMN_NAME = 'certificate_issued_at'
    ),
    'SELECT 1',
    'ALTER TABLE exam_signup ADD COLUMN certificate_issued_at DATETIME NULL COMMENT ''发证时间'' AFTER certificate_file_url'
  )
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
