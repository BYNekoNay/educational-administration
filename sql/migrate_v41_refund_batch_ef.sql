-- =============================================================
-- V41：批次 E / 批次 F 修复涉及的存量库变更
-- 对应 Flyway 迁移：backend/src/main/resources/db/migration/V41__batch_ef_i.sql
--   INC-72  refund_record 新增 withdraw_snapshot（退班前状态快照，驳回时精确回滚）
--   INC-99  salary_rule 的 uk_teacher_course 唯一键降级为普通索引
--           （唯一键把软删行也算进去，导致「删掉规则后再也建不回来」）
--   计划§10 新增 sys_config 参数 refund.self_audit_allowed（默认 0）
--   INC-84  schedule_adjust_request / leave_request 状态枚举扩「已失效」并收敛存量死单
-- 手工执行，幂等（列/索引/配置已存在则跳过）。
-- 测试环境按部署流程直接重置数据库，无需执行本脚本。
-- =============================================================

-- ---------- 通用幂等过程 ----------
DROP PROCEDURE IF EXISTS pz_add_column_if_absent;
DROP PROCEDURE IF EXISTS pz_drop_index_if_present;
DROP PROCEDURE IF EXISTS pz_create_index_if_absent;

DELIMITER $$
CREATE PROCEDURE pz_add_column_if_absent(
    IN p_table VARCHAR(64), IN p_column VARCHAR(64), IN p_ddl TEXT)
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = DATABASE() AND table_name = p_table AND column_name = p_column
    ) THEN
        SET @ddl = p_ddl;
        PREPARE stmt FROM @ddl;
        EXECUTE stmt;
        DEALLOCATE PREPARE stmt;
    END IF;
END$$

CREATE PROCEDURE pz_drop_index_if_present(
    IN p_table VARCHAR(64), IN p_index VARCHAR(64))
BEGIN
    IF EXISTS (
        SELECT 1 FROM information_schema.statistics
        WHERE table_schema = DATABASE() AND table_name = p_table AND index_name = p_index
    ) THEN
        SET @ddl = CONCAT('ALTER TABLE `', p_table, '` DROP INDEX `', p_index, '`');
        PREPARE stmt FROM @ddl;
        EXECUTE stmt;
        DEALLOCATE PREPARE stmt;
    END IF;
END$$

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

-- ---------- 1) INC-72：退费单退班快照 ----------
CALL pz_add_column_if_absent('refund_record', 'withdraw_snapshot',
    'ALTER TABLE refund_record ADD COLUMN withdraw_snapshot TEXT NULL COMMENT ''退班前状态快照JSON：{studentStatus,classStudentIds,enrollments:[{id,status}]}，退费被全部驳回时据此精确回滚''');

-- ---------- 2) INC-99：薪资规则唯一键降级 ----------
-- 2.1 执行前查重：同一 teacher+course 存在多条未删规则说明历史脏数据，先人工确认保留哪条
SELECT teacher_id, course_id, COUNT(*) AS cnt
FROM salary_rule
WHERE is_deleted = 0
GROUP BY teacher_id, course_id
HAVING COUNT(*) > 1;

-- 2.2 去掉唯一键，改建普通索引
CALL pz_drop_index_if_present('salary_rule', 'uk_teacher_course');
CALL pz_create_index_if_absent('salary_rule', 'idx_teacher_course',
    'ALTER TABLE salary_rule ADD INDEX idx_teacher_course (teacher_id, course_id)');

-- ---------- 3) 计划§10：退费同人自审开关（默认关闭） ----------
INSERT INTO sys_config (config_key, config_value, value_type, group_code, description, editable)
SELECT 'refund.self_audit_allowed', '0', 'BOOLEAN', 'FINANCE',
       '是否允许退费申请人与审核人为同一人（生产保持0，仅单人机构/演示环境放开）', 1
WHERE NOT EXISTS (SELECT 1 FROM sys_config WHERE config_key = 'refund.self_audit_allowed');

-- ---------- 4) INC-84：申请单状态枚举扩「已失效」 ----------
ALTER TABLE schedule_adjust_request
    MODIFY COLUMN status TINYINT NOT NULL DEFAULT 1
    COMMENT '1-待审核，2-已通过，3-已驳回，4-已失效（课次结束自动关闭，INC-84）';

ALTER TABLE leave_request
    MODIFY COLUMN status TINYINT NOT NULL DEFAULT 1
    COMMENT '1-待审核，2-已通过，3-已拒绝，4-已撤回（家长撤回/退班自动撤回），5-已失效（课次结束自动关闭，INC-84）';

-- 4.1 存量死单收敛：课次已结束或其上课日期已过的待审申请置为已失效
UPDATE schedule_adjust_request r
JOIN schedule_lesson l ON l.id = r.lesson_id
SET r.status = 4,
    r.audit_remark = '课次已结束，历史待审申请批量失效（V41）'
WHERE r.status = 1 AND l.is_deleted = 0 AND (l.status = 2 OR l.lesson_date < CURDATE());

UPDATE leave_request lr
JOIN schedule_lesson l ON l.id = lr.schedule_id
SET lr.status = 5,
    lr.audit_remark = '课次已结束，历史待审请假批量失效（V41）'
WHERE lr.status = 1 AND l.is_deleted = 0 AND (l.status = 2 OR l.lesson_date < CURDATE());

-- 4.2 无关联课次的待审请假（按上课日期兜底）
UPDATE leave_request
SET status = 5,
    audit_remark = '上课日期已过，历史待审请假批量失效（V41）'
WHERE status = 1 AND schedule_id IS NULL AND lesson_date < CURDATE();

-- ---------- 5) 校验 ----------
SHOW COLUMNS FROM refund_record LIKE 'withdraw_snapshot';
SHOW INDEX FROM salary_rule WHERE Key_name IN ('uk_teacher_course', 'idx_teacher_course');
SELECT config_key, config_value FROM sys_config WHERE config_key = 'refund.self_audit_allowed';
SELECT status, COUNT(*) AS cnt FROM schedule_adjust_request GROUP BY status;
SELECT status, COUNT(*) AS cnt FROM leave_request GROUP BY status;

-- ---------- 6) 清理临时过程 ----------
DROP PROCEDURE IF EXISTS pz_add_column_if_absent;
DROP PROCEDURE IF EXISTS pz_drop_index_if_present;
DROP PROCEDURE IF EXISTS pz_create_index_if_absent;
