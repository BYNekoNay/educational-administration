-- =============================================================
-- V40：考级报名/证书编号唯一约束（INC-24 收口）
-- 对应代码：ExamServiceImpl 已有应用层查重，这里补数据库层兜底，
-- 防并发下"同一考试同一学员重复报名 / 证书编号重复"。
-- 手工执行，幂等（已存在索引则跳过）。执行前先跑第 1 步的查重 SQL。
-- =============================================================

-- 1) 执行前查重：两条都必须为空，否则先清理重复数据再建索引
--    1.1 同一考试同一学员多条报名
SELECT exam_id, student_id, COUNT(*) AS cnt
FROM exam_signup
WHERE is_deleted = 0
GROUP BY exam_id, student_id
HAVING COUNT(*) > 1;

--    1.2 证书编号重复
SELECT certificate_no, COUNT(*) AS cnt
FROM exam_signup
WHERE is_deleted = 0 AND certificate_no IS NOT NULL AND certificate_no <> ''
GROUP BY certificate_no
HAVING COUNT(*) > 1;

-- 2) 建索引（幂等：已存在则跳过）
DROP PROCEDURE IF EXISTS pz_create_index_if_absent;
DELIMITER $$
CREATE PROCEDURE pz_create_index_if_absent(
    IN p_table VARCHAR(64), IN p_index VARCHAR(64), IN p_ddl TEXT)
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.statistics
        WHERE table_schema = DATABASE() AND table_name = p_table AND index_name = p_index
    ) THEN
        SET @ddl = p_ddl;
        PREPARE stmt FROM @ddl;
        EXECUTE stmt;
        DEALLOCATE PREPARE stmt;
    END IF;
END$$
DELIMITER ;

CALL pz_create_index_if_absent('exam_signup', 'uk_exam_student',
    'ALTER TABLE exam_signup ADD UNIQUE KEY uk_exam_student (exam_id, student_id)');
CALL pz_create_index_if_absent('exam_signup', 'uk_certificate_no',
    'ALTER TABLE exam_signup ADD UNIQUE KEY uk_certificate_no (certificate_no)');

DROP PROCEDURE IF EXISTS pz_create_index_if_absent;

-- 3) 校验
SHOW INDEX FROM exam_signup WHERE Key_name IN ('uk_exam_student', 'uk_certificate_no');