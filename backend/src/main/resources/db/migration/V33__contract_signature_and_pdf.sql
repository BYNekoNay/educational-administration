-- ============================================================
-- V33: 电子合同签署信息与签署 PDF 归档
--
-- 1) enrollment_contract 增加合同版本、签署人、签署 IP/UA、签署 PDF 地址。
-- 2) 签署人由家长端「阅读并签署」写入；PDF 生成后回填 signed_pdf_url。
--
-- 幂等：information_schema.COLUMNS 判断。
-- ============================================================

SET NAMES utf8mb4;

SET @ddl = (
  SELECT IF(
    EXISTS (SELECT 1 FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'enrollment_contract'
              AND COLUMN_NAME = 'contract_version'),
    'SELECT 1',
    'ALTER TABLE enrollment_contract ADD COLUMN contract_version VARCHAR(32) NULL COMMENT ''合同版本'' AFTER refund_record_id'
  )
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl = (
  SELECT IF(
    EXISTS (SELECT 1 FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'enrollment_contract'
              AND COLUMN_NAME = 'signer_id'),
    'SELECT 1',
    'ALTER TABLE enrollment_contract ADD COLUMN signer_id BIGINT NULL COMMENT ''签署人用户ID'' AFTER contract_version'
  )
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl = (
  SELECT IF(
    EXISTS (SELECT 1 FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'enrollment_contract'
              AND COLUMN_NAME = 'signer_name'),
    'SELECT 1',
    'ALTER TABLE enrollment_contract ADD COLUMN signer_name VARCHAR(50) NULL COMMENT ''签署人姓名'' AFTER signer_id'
  )
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl = (
  SELECT IF(
    EXISTS (SELECT 1 FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'enrollment_contract'
              AND COLUMN_NAME = 'sign_ip'),
    'SELECT 1',
    'ALTER TABLE enrollment_contract ADD COLUMN sign_ip VARCHAR(64) NULL COMMENT ''签署IP'' AFTER signer_name'
  )
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl = (
  SELECT IF(
    EXISTS (SELECT 1 FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'enrollment_contract'
              AND COLUMN_NAME = 'sign_user_agent'),
    'SELECT 1',
    'ALTER TABLE enrollment_contract ADD COLUMN sign_user_agent VARCHAR(255) NULL COMMENT ''签署客户端UA'' AFTER sign_ip'
  )
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl = (
  SELECT IF(
    EXISTS (SELECT 1 FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'enrollment_contract'
              AND COLUMN_NAME = 'signed_pdf_url'),
    'SELECT 1',
    'ALTER TABLE enrollment_contract ADD COLUMN signed_pdf_url VARCHAR(255) NULL COMMENT ''签署归档PDF地址'' AFTER sign_user_agent'
  )
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
