-- V41 批次 E/F/I：退费快照字段、薪资规则索引与系统参数（与 sql/migrate_v41_*.sql 幂等一致）

SET @pz_exists := (
    SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'refund_record' AND column_name = 'withdraw_snapshot'
);
SET @pz_ddl := IF(@pz_exists = 0,
    'ALTER TABLE refund_record ADD COLUMN withdraw_snapshot TEXT NULL COMMENT ''退费撤销快照（JSON，记录恢复缴费/课时/名额所需信息）''',
    'SELECT 1');
PREPARE pz_stmt FROM @pz_ddl;
EXECUTE pz_stmt;
DEALLOCATE PREPARE pz_stmt;

SET @pz_exists := (
    SELECT COUNT(*) FROM information_schema.statistics
    WHERE table_schema = DATABASE() AND table_name = 'salary_rule' AND index_name = 'uk_teacher_course'
);
SET @pz_ddl := IF(@pz_exists > 0,
    'ALTER TABLE salary_rule DROP INDEX uk_teacher_course',
    'SELECT 1');
PREPARE pz_stmt FROM @pz_ddl;
EXECUTE pz_stmt;
DEALLOCATE PREPARE pz_stmt;

SET @pz_exists := (
    SELECT COUNT(*) FROM information_schema.statistics
    WHERE table_schema = DATABASE() AND table_name = 'salary_rule' AND index_name = 'idx_teacher_course'
);
SET @pz_ddl := IF(@pz_exists = 0,
    'ALTER TABLE salary_rule ADD INDEX idx_teacher_course (teacher_id, course_id)',
    'SELECT 1');
PREPARE pz_stmt FROM @pz_ddl;
EXECUTE pz_stmt;
DEALLOCATE PREPARE pz_stmt;

INSERT IGNORE INTO sys_config
    (config_key, config_value, value_type, group_code, description, editable)
VALUES
    ('enrollment.pending_expire_days', '7', 'INT', 'BUSINESS', '待审核报名超过多少天自动关闭并释放名额（0=不自动关闭）', 1),
    ('exam.backfill_allowed', 'false', 'BOOLEAN', 'BUSINESS', '是否允许对考试日期已过期的考级项目补录报名/成绩/发证（默认关闭）', 1),
    ('user.force_disable_teacher', 'false', 'BOOLEAN', 'SECURITY', '是否允许超级管理员跳过交接守卫强制停用在职教师（默认关闭，须先改派课次与班级）', 1),
    ('contract.version', 'v1.0', 'STRING', 'BUSINESS', '报名合同模板版本号，家长端签署时展示并写入合同记录', 1),
    ('refund.self_audit_allowed', '0', 'BOOLEAN', 'FINANCE', '是否允许退费申请人与审核人为同一人（生产保持0，仅单人机构/演示环境放开）', 1);