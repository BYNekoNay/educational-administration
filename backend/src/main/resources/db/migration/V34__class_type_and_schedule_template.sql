-- ============================================================
-- V34: 班型（1对1/小班/大班）与排课模板
--
-- 1) class_group.class_type：1-1对1，2-小班，3-大班。
--    1对1 班型的有效容量恒为 1，报名入班/转班统一校验。
-- 2) schedule_template / schedule_template_item：每周固定节次模板，
--    按周/月批量生成课次时复用既有 5 维冲突检测。
-- 3) 管理端菜单与权限。
--
-- 幂等：information_schema / CREATE TABLE IF NOT EXISTS / INSERT IGNORE。
-- ============================================================

SET NAMES utf8mb4;

SET @ddl = (
  SELECT IF(
    EXISTS (SELECT 1 FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'class_group'
              AND COLUMN_NAME = 'class_type'),
    'SELECT 1',
    'ALTER TABLE class_group ADD COLUMN class_type TINYINT NOT NULL DEFAULT 2 COMMENT ''1-1对1，2-小班，3-大班'' AFTER teacher_id'
  )
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

CREATE TABLE IF NOT EXISTS `schedule_template` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  template_name VARCHAR(100) NOT NULL COMMENT '模板名称',
  class_id BIGINT NOT NULL COMMENT '班级ID',
  status TINYINT NOT NULL DEFAULT 1 COMMENT '1-启用，0-停用',
  remark VARCHAR(255),
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  INDEX idx_template_class (class_id, is_deleted),
  INDEX idx_template_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='排课模板';

CREATE TABLE IF NOT EXISTS `schedule_template_item` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  template_id BIGINT NOT NULL COMMENT '模板ID',
  weekday TINYINT NOT NULL COMMENT '星期：1-周一...7-周日',
  period_id BIGINT NULL COMMENT '节次时段ID，可空',
  period_count INT NOT NULL DEFAULT 1 COMMENT '连堂数',
  start_time TIME NOT NULL COMMENT '开始时间',
  end_time TIME NOT NULL COMMENT '结束时间',
  teacher_id BIGINT NOT NULL COMMENT '教师ID',
  classroom_id BIGINT NULL COMMENT '教室ID',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  INDEX idx_template_item (template_id, is_deleted)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='排课模板固定节次';

-- 菜单与权限（permission -> sys_menu -> role_permission）
INSERT IGNORE INTO permission (permission_code, path, type)
VALUES ('menu:schedule-template', '/edu/schedule-templates', 1);

SET @menu_exists := (
  SELECT COUNT(*) FROM sys_menu WHERE permission_code = 'menu:schedule-template'
);
SET @ddl := (
  SELECT IF(
    @menu_exists > 0,
    'SELECT 1',
    'INSERT INTO sys_menu (parent_id, menu_name, icon, path, permission_code, sort_order) VALUES (3, ''排课模板'', ''Calendar'', ''/edu/schedule-templates'', ''menu:schedule-template'', 16)'
  )
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

INSERT IGNORE INTO role_permission (role_code, permission_code) VALUES
  ('SUPER_ADMIN', 'menu:schedule-template'),
  ('EDU_ADMIN', 'menu:schedule-template');
