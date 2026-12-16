-- ============================================================================
-- V41 批次 I（主数据守卫 / 校验 / 缓存 / 配置）对应的线上收敛脚本
-- 目标库：edu_admin（MySQL 8）
-- 幂等：可重复执行
--
-- 本批次的代码修复大多不需要 DDL，只有两类需要落到数据层：
--   1) 新增三个业务开关的 sys_config 种子；
--   2) 把历史上「已永久失效的待审核报名」一次性收敛为终态，释放名额。
--
-- 关于 enrollment 状态 7（INC-71 家长撤回）：status 列本就是 TINYINT，无需改表；
-- 本脚本只把「超时未审核」的记录收敛为 5-已失效，家长主动撤回由接口写入 7。
-- ============================================================================

-- ---------------------------------------------------------------------------
-- 1. sys_config 业务开关种子（与 sql/schema.sql 的新增项一一对应）
-- ---------------------------------------------------------------------------

INSERT INTO sys_config (config_key, config_value, value_type, group_code, description, editable)
SELECT 'enrollment.pending_expire_days', '7', 'INT', 'BUSINESS',
       '待审核报名超过多少天自动关闭并释放名额（0=不自动关闭）', 1
WHERE NOT EXISTS (SELECT 1 FROM sys_config WHERE config_key = 'enrollment.pending_expire_days');

INSERT INTO sys_config (config_key, config_value, value_type, group_code, description, editable)
SELECT 'exam.backfill_allowed', 'false', 'BOOLEAN', 'BUSINESS',
       '是否允许对考试日期已过期的考级项目补录报名/成绩/发证（默认关闭）', 1
WHERE NOT EXISTS (SELECT 1 FROM sys_config WHERE config_key = 'exam.backfill_allowed');

INSERT INTO sys_config (config_key, config_value, value_type, group_code, description, editable)
SELECT 'user.force_disable_teacher', 'false', 'BOOLEAN', 'SECURITY',
       '是否允许超级管理员跳过交接守卫强制停用在职教师（默认关闭，须先改派课次与班级）', 1
WHERE NOT EXISTS (SELECT 1 FROM sys_config WHERE config_key = 'user.force_disable_teacher');

INSERT INTO sys_config (config_key, config_value, value_type, group_code, description, editable)
SELECT 'contract.version', 'v1.0', 'STRING', 'BUSINESS',
       '报名合同模板版本号，家长端签署时展示并写入合同记录', 1
WHERE NOT EXISTS (SELECT 1 FROM sys_config WHERE config_key = 'contract.version');

-- ---------------------------------------------------------------------------
-- 2. 一次性收敛：超时未审核的报名
--
-- 为什么要收敛：status=1 的报名在系统里既按 occupied_student_count 占着班级名额
-- （统计口径为 status in (1,2)），又因「不可重复报名」校验（notIn(4,5,6,7)）
-- 把该学员永久锁在这门课之外。机构历史数据里这类「提交完就没人管」的申请通常不少，
-- 新加的定时任务只会处理创建时间在阈值之后的记录，存量必须先清一次，
-- 否则上线当天名额仍是满的、学员仍报不进去。
-- 阈值与代码默认值保持一致（7 天），且只处理 status=1，不动其它任何状态。
-- ---------------------------------------------------------------------------

UPDATE enrollment e
SET e.status = 5,
    e.audit_remark = CONCAT(IFNULL(e.audit_remark, ''),
                            IF(IFNULL(e.audit_remark, '') = '', '', ' | '),
                            '存量收敛：超过 7 天未审核，系统批量关闭并释放名额'),
    e.update_time = NOW()
WHERE e.is_deleted = 0
  AND e.status = 1
  AND e.create_time < DATE_SUB(NOW(), INTERVAL 7 DAY);

-- ---------------------------------------------------------------------------
-- 3. 一次性收敛：撤销发证后仍挂着证书文件的报名（INC-139/140 的历史脏数据）
--
-- certificate_status=2 表示证书已作废，家长端应当 410 且不再展示文件。
-- 但撤销动作上线前产生的记录里，文件 URL 可能仍留在库中（旧实现清不掉，
-- 因为 MyBatis-Plus 默认的 NOT_NULL 更新策略会跳过 null 字段）。
-- 这里显式清空，避免作废证书仍可被直链下载。
-- ---------------------------------------------------------------------------

UPDATE exam_signup
SET certificate_file_url = NULL,
    update_time = NOW()
WHERE is_deleted = 0
  AND certificate_status = 2
  AND certificate_file_url IS NOT NULL
  AND certificate_file_url <> '';

-- ---------------------------------------------------------------------------
-- 4. 一次性收敛：作业评分中的脏值（INC-90）
--
-- 新校验只拦后续写入，历史脏数据（999 / -5 / 101 / 乱码）仍会展示给家长。
-- 这里把明显越界的数字评分清成 NULL（视为「未评分」），等级文案一律保留。
-- 注意：score 是自由文本列，因此只处理「能当数字解析」的值。
-- ---------------------------------------------------------------------------

UPDATE homework_submission
SET score = NULL,
    update_time = NOW()
WHERE is_deleted = 0
  AND score IS NOT NULL
  AND TRIM(score) <> ''
  AND TRIM(score) REGEXP '^-?[0-9]+([.][0-9]+)?$'
  AND (CAST(TRIM(score) AS DECIMAL(10, 2)) < 0 OR CAST(TRIM(score) AS DECIMAL(10, 2)) > 100);

-- ---------------------------------------------------------------------------
-- 5. 校验输出（执行后人工核对）
-- ---------------------------------------------------------------------------

SELECT '待审核报名剩余（应为 0 或接近 0）' AS check_item, COUNT(*) AS cnt
FROM enrollment WHERE is_deleted = 0 AND status = 1 AND create_time < DATE_SUB(NOW(), INTERVAL 7 DAY)
UNION ALL
SELECT '作废证书仍带文件URL', COUNT(*)
FROM exam_signup WHERE is_deleted = 0 AND certificate_status = 2 AND certificate_file_url IS NOT NULL AND certificate_file_url <> ''
UNION ALL
SELECT '越界数字评分剩余', COUNT(*)
FROM homework_submission WHERE is_deleted = 0 AND score IS NOT NULL AND TRIM(score) <> ''
  AND TRIM(score) REGEXP '^-?[0-9]+([.][0-9]+)?$'
  AND (CAST(TRIM(score) AS DECIMAL(10, 2)) < 0 OR CAST(TRIM(score) AS DECIMAL(10, 2)) > 100)
UNION ALL
SELECT '新增开关已就位（应为 4）', COUNT(*)
FROM sys_config WHERE config_key IN ('enrollment.pending_expire_days', 'exam.backfill_allowed',
                                     'user.force_disable_teacher', 'contract.version');
