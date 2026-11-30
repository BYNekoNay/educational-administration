-- ============================================================
-- V24: 财务日结/月结对账 + 续费转化追踪（B4）
--
-- 1) refund_record.audit_time：退费审核时间（收付实现制对账基准），
--    历史已审记录用 update_time 回填；建 (status, audit_time) 索引。
-- 2) notification (type, related_id, create_time) 复合索引：
--    支撑课时到期提醒 → 续费转化查询，避免全表扫描。
-- 3) 菜单与权限播种：menu:finance-report（财务管理分组）。
--
-- 幂等：information_schema 判定 + PREPARE、INSERT IGNORE、
-- COUNT(permission_code)+PREPARE，全部可重复执行。
-- ============================================================

SET NAMES utf8mb4;

-- ------------------------------------------------------------
-- 1. refund_record.audit_time
-- ------------------------------------------------------------
SET @ddl = (
  SELECT IF(
    EXISTS (SELECT 1 FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'refund_record'
              AND COLUMN_NAME = 'audit_time'),
    'SELECT 1',
    'ALTER TABLE refund_record ADD COLUMN audit_time DATETIME NULL COMMENT ''退费审核时间（收付实现制对账基准）'''
  )
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 历史已审记录回填（仅补 NULL，不覆盖已写入的审核时间）
UPDATE refund_record
SET audit_time = update_time
WHERE status IN (2, 3) AND audit_time IS NULL;

SET @ddl = (
  SELECT IF(
    EXISTS (SELECT 1 FROM information_schema.STATISTICS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'refund_record'
              AND INDEX_NAME = 'idx_refund_status_audit_time'),
    'SELECT 1',
    'CREATE INDEX idx_refund_status_audit_time ON refund_record (status, audit_time)'
  )
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ------------------------------------------------------------
-- 2. notification (type, related_id, create_time) 复合索引
-- ------------------------------------------------------------
SET @ddl = (
  SELECT IF(
    EXISTS (SELECT 1 FROM information_schema.STATISTICS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'notification'
              AND INDEX_NAME = 'idx_type_related_time'),
    'SELECT 1',
    'CREATE INDEX idx_type_related_time ON notification (type, related_id, create_time)'
  )
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ------------------------------------------------------------
-- 3. 菜单与权限（permission -> sys_menu -> role_permission）
-- ------------------------------------------------------------
INSERT IGNORE INTO permission (permission_code, path, type)
VALUES ('menu:finance-report', '/finance/reconciliation', 1);

SET @menu_exists := (
  SELECT COUNT(*) FROM sys_menu WHERE permission_code = 'menu:finance-report'
);
SET @ddl := (
  SELECT IF(
    @menu_exists > 0,
    'SELECT 1',
    'INSERT INTO sys_menu (parent_id, menu_name, icon, path, permission_code, sort_order) VALUES (4, ''财务对账'', ''DataAnalysis'', ''/finance/reconciliation'', ''menu:finance-report'', 7)'
  )
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

INSERT IGNORE INTO role_permission (role_code, permission_code) VALUES
  ('SUPER_ADMIN', 'menu:finance-report'),
  ('FINANCE', 'menu:finance-report');
