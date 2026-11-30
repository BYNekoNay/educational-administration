-- V20: 安全底座（E1 权限码配套 + E2 文件归属）
--
-- 1) file_asset：受保护文件的归属登记表。上传时登记 owner，业务落库后回填
--    biz_type/biz_id；下载时据此做行级鉴权（此前 GET /api/files/{name}
--    仅校验登录，任意登录用户拿到文件名即可下载）。
-- 2) 本迁移不新增权限码（沿用现有 24 个 menu:*），因此无需 permission 种子。
--
-- 幂等约束：CREATE TABLE IF NOT EXISTS（索引随表创建，避免重复执行时
-- CREATE INDEX 报 Duplicate key name）。

CREATE TABLE IF NOT EXISTS `file_asset` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  stored_name VARCHAR(100) NOT NULL COMMENT '落盘文件名（32位hex.ext），与上传返回的 URL 末段一致',
  original_name VARCHAR(255) COMMENT '上传时的原始文件名',
  content_type VARCHAR(100) COMMENT '上传时的 Content-Type',
  file_size BIGINT COMMENT '文件字节数',
  owner_user_id BIGINT NOT NULL COMMENT '上传人用户ID',
  biz_type VARCHAR(40) NULL COMMENT '业务类型：HOMEWORK_SUBMISSION/EXAM_CERTIFICATE/CLASS_MOMENT',
  biz_id BIGINT NULL COMMENT '业务主键（提交ID/报名ID/瞬间ID）',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  UNIQUE KEY uk_stored_name (stored_name),
  INDEX idx_biz (biz_type, biz_id),
  INDEX idx_owner (owner_user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='受保护文件归属';
