-- ============================================================================
-- V42 批次 J（P1：权限缓存失效 + 考级过期口径）线上收敛脚本
-- 目标库：edu_admin（MySQL 8）
-- 幂等：可重复执行
--
-- 本批次只有 INC-148 需要落数据层：新增「考后录分/发证窗口天数」参数。
-- INC-147（删菜单回收权限后失效鉴权缓存）是纯代码修复，不需要 DDL/种子。
-- ============================================================================

-- 1. exam.result_backfill_days 种子（与 sql/schema.sql 的新增项一一对应）
INSERT INTO sys_config (config_key, config_value, value_type, group_code, description, editable)
SELECT 'exam.result_backfill_days', '90', 'INT', 'BUSINESS',
       '考级考试日期之后仍允许录分/发证的天数（0=只允许考试当天，超出仍需开启 exam.backfill_allowed）', 1
WHERE NOT EXISTS (SELECT 1 FROM sys_config WHERE config_key = 'exam.result_backfill_days');

-- 2. 口径说明同步：exam.backfill_allowed 现在只兜「超出窗口的补录」
UPDATE sys_config
SET description = '是否允许对超出录分窗口/已过期考试日期的考级项目补录报名、成绩与发证（默认关闭）'
WHERE config_key = 'exam.backfill_allowed'
  AND description <> '是否允许对超出录分窗口/已过期考试日期的考级项目补录报名、成绩与发证（默认关闭）';

-- 3. 收敛核对：确认两个键都在位
SELECT config_key, config_value, description
FROM sys_config
WHERE config_key IN ('exam.backfill_allowed', 'exam.result_backfill_days');
