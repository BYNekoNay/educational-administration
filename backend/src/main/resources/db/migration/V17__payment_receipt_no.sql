-- ============================================================
-- V17: 电子缴费收据编号
--   1) payment_record 增加 receipt_no（电子收据编号，RCPT-00000001 风格，唯一）
--   2) payment_record 增加 pay_category（1-新报，2-续费），历史按 remark 前缀回填
--   3) 历史已支付记录统一回填 RCPT- + 8 位流水号（LPAD(id)），幂等（IS NULL 守卫）
--
-- 幂等策略同 V10/V11/V16：ALTER/索引用 information_schema 守卫，
-- 回填 UPDATE 用 receipt_no IS NULL 守卫，重跑不因 Duplicate 报错卡死。
-- ============================================================

-- 1) receipt_no 列
SET @ddl = (
  SELECT IF(
    EXISTS (
      SELECT 1 FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'payment_record'
        AND COLUMN_NAME = 'receipt_no'
    ),
    'SELECT 1',
    'ALTER TABLE payment_record ADD COLUMN receipt_no VARCHAR(64) NULL COMMENT ''电子收据编号（RCPT-8位流水）'' AFTER pay_type'
  )
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 2) pay_category 列
SET @ddl = (
  SELECT IF(
    EXISTS (
      SELECT 1 FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'payment_record'
        AND COLUMN_NAME = 'pay_category'
    ),
    'SELECT 1',
    'ALTER TABLE payment_record ADD COLUMN pay_category TINYINT NOT NULL DEFAULT 1 COMMENT ''1-新报，2-续费'' AFTER receipt_no'
  )
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 3) 历史回填：编号唯一（id 唯一 → RCPT-XXXXXXXX 唯一）；remark 以"续费"开头的历史记录归类为续费
UPDATE payment_record
SET receipt_no = CONCAT('RCPT-', LPAD(id, 8, '0')),
    pay_category = IF(remark LIKE '续费%', 2, 1)
WHERE receipt_no IS NULL;

-- 4) 唯一索引
SET @ddl = (
  SELECT IF(
    EXISTS (
      SELECT 1 FROM information_schema.STATISTICS
      WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'payment_record'
        AND INDEX_NAME = 'uk_payment_receipt_no'
    ),
    'SELECT 1',
    'CREATE UNIQUE INDEX uk_payment_receipt_no ON payment_record (receipt_no)'
  )
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
