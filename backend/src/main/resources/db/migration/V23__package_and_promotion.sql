-- ============================================================
-- V23: 阶梯课时包 + 优惠券/满减折扣 + 统一计价引擎（B1）
--
-- 1) course_package：课程阶梯课时包（购买课时/包价/固定赠课）
-- 2) promotion：优惠券/促销（满减/折扣/活动赠课）
-- 3) promotion_redemption：缴费核销记录（一缴费一核销）
-- 4) payment_record 幂等扩展：原价/优惠/赠课/套餐/券/单价/biz_no/version
-- 5) 菜单与权限播种（menu:pricing，财务管理分组）
--
-- 财务不变量（代码层保证）：
--   payment_record.amount       = 实付金额
--   payment_record.lesson_count = 授予总课时（购买 + 套餐赠课 + 活动赠课）
--   payment_record.bonus_lessons 仅作展示/审计快照
--
-- 幂等：CREATE TABLE IF NOT EXISTS / information_schema 判定 /
-- INSERT IGNORE / COUNT(permission_code)+PREPARE，全部可重复执行。
-- ============================================================

SET NAMES utf8mb4;

-- ------------------------------------------------------------
-- 1. 阶梯课时包
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `course_package` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  course_id BIGINT NOT NULL COMMENT '课程ID',
  name VARCHAR(50) NOT NULL DEFAULT '' COMMENT '套餐名称',
  lesson_count DECIMAL(6,2) NOT NULL COMMENT '购买课时（不含赠课）',
  price DECIMAL(10,2) NOT NULL COMMENT '套餐价格',
  gift_lessons DECIMAL(6,2) NOT NULL DEFAULT 0 COMMENT '包内固定赠课',
  status TINYINT NOT NULL DEFAULT 1 COMMENT '1-在售，0-停售',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  UNIQUE KEY uk_course_lessons (course_id, lesson_count)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='阶梯课时包';

-- ------------------------------------------------------------
-- 2. 优惠券 / 促销
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `promotion` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  code VARCHAR(32) NOT NULL COMMENT '优惠码',
  name VARCHAR(50) NOT NULL COMMENT '优惠券名称',
  type TINYINT NOT NULL COMMENT '1-满减，2-折扣，3-活动赠课',
  discount_amount DECIMAL(10,2) NULL COMMENT '满减金额（type=1）',
  discount_rate DECIMAL(4,2) NULL COMMENT '折扣系数（type=2，如0.85）',
  bonus_lessons DECIMAL(6,2) NULL COMMENT '赠送课时（type=3）',
  min_amount DECIMAL(10,2) NOT NULL DEFAULT 0 COMMENT '最低消费金额',
  valid_from DATETIME NOT NULL COMMENT '生效时间',
  valid_to DATETIME NOT NULL COMMENT '失效时间',
  total_quota INT NULL COMMENT '总配额；NULL=不限量，0=不可用',
  per_student_limit INT NOT NULL DEFAULT 1 COMMENT '每学员限领次数',
  used_count INT NOT NULL DEFAULT 0 COMMENT '已核销次数',
  quota_return_on_refund TINYINT NOT NULL DEFAULT 0 COMMENT '退费是否回退配额：1-回退（仅课时未消耗），0-不回退',
  status TINYINT NOT NULL DEFAULT 1 COMMENT '1-启用，0-停用',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  UNIQUE KEY uk_promotion_code (code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='优惠券与促销活动';

-- ------------------------------------------------------------
-- 3. 优惠核销（一笔缴费最多一条有效核销）
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `promotion_redemption` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  promotion_id BIGINT NOT NULL COMMENT '优惠券ID',
  payment_record_id BIGINT NOT NULL COMMENT '缴费记录ID',
  student_id BIGINT NOT NULL COMMENT '学员ID',
  promotion_code VARCHAR(32) NOT NULL COMMENT '核销时优惠码快照',
  discount_amount DECIMAL(10,2) NOT NULL DEFAULT 0 COMMENT '本券抵扣金额',
  bonus_lessons DECIMAL(6,2) NOT NULL DEFAULT 0 COMMENT '本券赠送课时',
  status TINYINT NOT NULL DEFAULT 1 COMMENT '1-有效，2-已撤销',
  revoked_at DATETIME NULL COMMENT '撤销时间',
  revoke_reason VARCHAR(200) NULL COMMENT '撤销原因',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  UNIQUE KEY uk_redemption_payment (payment_record_id),
  INDEX idx_promo_student (promotion_id, student_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='优惠核销记录';

-- ------------------------------------------------------------
-- 4. payment_record：8 列 + 1 唯一索引（各列独立块，避免整条 ALTER 被跳过）
-- ------------------------------------------------------------
SET @ddl = (
  SELECT IF(
    EXISTS (SELECT 1 FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'payment_record'
              AND COLUMN_NAME = 'original_amount'),
    'SELECT 1',
    'ALTER TABLE payment_record ADD COLUMN original_amount DECIMAL(10,2) NULL COMMENT ''优惠前原价（计价快照）'''
  )
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl = (
  SELECT IF(
    EXISTS (SELECT 1 FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'payment_record'
              AND COLUMN_NAME = 'discount_amount'),
    'SELECT 1',
    'ALTER TABLE payment_record ADD COLUMN discount_amount DECIMAL(10,2) NOT NULL DEFAULT 0 COMMENT ''优惠合计（套餐+券）'''
  )
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl = (
  SELECT IF(
    EXISTS (SELECT 1 FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'payment_record'
              AND COLUMN_NAME = 'bonus_lessons'),
    'SELECT 1',
    'ALTER TABLE payment_record ADD COLUMN bonus_lessons DECIMAL(6,2) NOT NULL DEFAULT 0 COMMENT ''赠送课时快照（含套餐/活动赠课）'''
  )
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl = (
  SELECT IF(
    EXISTS (SELECT 1 FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'payment_record'
              AND COLUMN_NAME = 'package_id'),
    'SELECT 1',
    'ALTER TABLE payment_record ADD COLUMN package_id BIGINT NULL COMMENT ''购买使用的阶梯课时包ID'''
  )
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl = (
  SELECT IF(
    EXISTS (SELECT 1 FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'payment_record'
              AND COLUMN_NAME = 'promotion_id'),
    'SELECT 1',
    'ALTER TABLE payment_record ADD COLUMN promotion_id BIGINT NULL COMMENT ''使用的优惠券ID'''
  )
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl = (
  SELECT IF(
    EXISTS (SELECT 1 FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'payment_record'
              AND COLUMN_NAME = 'unit_price'),
    'SELECT 1',
    'ALTER TABLE payment_record ADD COLUMN unit_price DECIMAL(10,2) NULL COMMENT ''折后单价快照（计价引擎输出，4位转2位）'''
  )
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl = (
  SELECT IF(
    EXISTS (SELECT 1 FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'payment_record'
              AND COLUMN_NAME = 'biz_no'),
    'SELECT 1',
    'ALTER TABLE payment_record ADD COLUMN biz_no VARCHAR(64) NULL COMMENT ''客户端幂等键，防双击重复扣款'''
  )
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl = (
  SELECT IF(
    EXISTS (SELECT 1 FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'payment_record'
              AND COLUMN_NAME = 'version'),
    'SELECT 1',
    'ALTER TABLE payment_record ADD COLUMN version INT NOT NULL DEFAULT 0 COMMENT ''乐观锁版本号（替代秒级 update_time）'''
  )
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl = (
  SELECT IF(
    EXISTS (SELECT 1 FROM information_schema.STATISTICS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'payment_record'
              AND INDEX_NAME = 'uk_payment_biz_no'),
    'SELECT 1',
    'CREATE UNIQUE INDEX uk_payment_biz_no ON payment_record (biz_no)'
  )
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ------------------------------------------------------------
-- 5. 菜单与权限（permission -> sys_menu -> role_permission）
-- ------------------------------------------------------------
INSERT IGNORE INTO permission (permission_code, path, type)
VALUES ('menu:pricing', '/finance/pricing', 1);

SET @menu_exists := (
  SELECT COUNT(*) FROM sys_menu WHERE permission_code = 'menu:pricing'
);
SET @ddl := (
  SELECT IF(
    @menu_exists > 0,
    'SELECT 1',
    'INSERT INTO sys_menu (parent_id, menu_name, icon, path, permission_code, sort_order) VALUES (4, ''套餐与优惠'', ''Money'', ''/finance/pricing'', ''menu:pricing'', 6)'
  )
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

INSERT IGNORE INTO role_permission (role_code, permission_code) VALUES
  ('SUPER_ADMIN', 'menu:pricing'),
  ('FINANCE', 'menu:pricing');
