-- ============================================================
-- V26: 教学成果中心 + 风险跟进历史流水
--
-- 1) lead_info(status, next_follow_up_at) 复合索引：支撑到期回访待办。
-- 2) student_risk_followup_log：风险跟进历史流水（结果归因 + 下次回访）。
-- 3) menu:teaching-hub 菜单与权限播种（教务管理分组，icon=Reading）。
--
-- 幂等：information_schema 判定 + PREPARE / CREATE TABLE IF NOT EXISTS /
--       INSERT IGNORE / COUNT(permission_code)+PREPARE。
-- ============================================================

SET NAMES utf8mb4;

-- ------------------------------------------------------------
-- 1. lead_info 复合索引
-- ------------------------------------------------------------
SET @ddl = (
  SELECT IF(
    EXISTS (SELECT 1 FROM information_schema.STATISTICS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'lead_info'
              AND INDEX_NAME = 'idx_status_next_follow'),
    'SELECT 1',
    'CREATE INDEX idx_status_next_follow ON lead_info (status, next_follow_up_at)'
  )
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ------------------------------------------------------------
-- 2. 风险跟进历史流水
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `student_risk_followup_log` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  student_id BIGINT NOT NULL COMMENT '学员ID',
  risk_level VARCHAR(16) NULL COMMENT '跟进时风险档位快照 HIGH/MEDIUM/LOW',
  risk_score INT NULL COMMENT '跟进时风险分快照',
  follow_up_status TINYINT NOT NULL COMMENT '0-待跟进，1-已跟进，2-暂不跟进',
  result_type VARCHAR(32) NULL COMMENT 'RENEWED/OBSERVING/TRANSFERRED/REFUNDED/LOST/OTHER',
  remark VARCHAR(500) NULL COMMENT '跟进备注',
  operator_id BIGINT NOT NULL COMMENT '操作人ID',
  next_follow_up_at DATETIME NULL COMMENT '下次回访时间',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  INDEX idx_student_created (student_id, create_time),
  INDEX idx_result_created (result_type, create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='风险跟进历史流水';

-- 若表已存在但索引缺失，补建索引（仍保持幂等）
SET @ddl = (
  SELECT IF(
    EXISTS (SELECT 1 FROM information_schema.STATISTICS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'student_risk_followup_log'
              AND INDEX_NAME = 'idx_student_created'),
    'SELECT 1',
    'CREATE INDEX idx_student_created ON student_risk_followup_log (student_id, create_time)'
  )
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl = (
  SELECT IF(
    EXISTS (SELECT 1 FROM information_schema.STATISTICS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'student_risk_followup_log'
              AND INDEX_NAME = 'idx_result_created'),
    'SELECT 1',
    'CREATE INDEX idx_result_created ON student_risk_followup_log (result_type, create_time)'
  )
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ------------------------------------------------------------
-- 3. 菜单与权限（严格沿用 V10 范式：permission -> sys_menu -> role_permission）
-- ------------------------------------------------------------
INSERT IGNORE INTO permission (permission_code, path, type)
VALUES ('menu:teaching-hub', '/edu/teaching-hub', 1);

SET @menu_exists := (
  SELECT COUNT(*) FROM sys_menu WHERE permission_code = 'menu:teaching-hub'
);
SET @ddl := (
  SELECT IF(
    @menu_exists > 0,
    'SELECT 1',
    'INSERT INTO sys_menu (parent_id, menu_name, icon, path, permission_code, sort_order) VALUES (3, ''教学成果中心'', ''Reading'', ''/edu/teaching-hub'', ''menu:teaching-hub'', 14)'
  )
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

INSERT IGNORE INTO role_permission (role_code, permission_code) VALUES
  ('SUPER_ADMIN', 'menu:teaching-hub'),
  ('EDU_ADMIN', 'menu:teaching-hub');
