-- V40：考级报名/证书编号唯一约束（与 sql/migrate_v40_unique_indexes.sql 保持幂等一致）
-- 使用 information_schema + PREPARE，避免 DELIMITER / 存储过程在 Flyway 下的解析兼容问题

SET @pz_exists := (
    SELECT COUNT(*) FROM information_schema.statistics
    WHERE table_schema = DATABASE() AND table_name = 'exam_signup' AND index_name = 'uk_exam_student'
);
SET @pz_ddl := IF(@pz_exists = 0,
    'ALTER TABLE exam_signup ADD UNIQUE KEY uk_exam_student (exam_id, student_id)',
    'SELECT 1');
PREPARE pz_stmt FROM @pz_ddl;
EXECUTE pz_stmt;
DEALLOCATE PREPARE pz_stmt;

SET @pz_exists := (
    SELECT COUNT(*) FROM information_schema.statistics
    WHERE table_schema = DATABASE() AND table_name = 'exam_signup' AND index_name = 'uk_certificate_no'
);
SET @pz_ddl := IF(@pz_exists = 0,
    'ALTER TABLE exam_signup ADD UNIQUE KEY uk_certificate_no (certificate_no)',
    'SELECT 1');
PREPARE pz_stmt FROM @pz_ddl;
EXECUTE pz_stmt;
DEALLOCATE PREPARE pz_stmt;