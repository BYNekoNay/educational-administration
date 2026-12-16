-- V42 批次 J：考级成绩补录天数参数（与 sql/migrate_v42_batch_j.sql 幂等一致）

INSERT IGNORE INTO sys_config
    (config_key, config_value, value_type, group_code, description, editable)
VALUES
    ('exam.result_backfill_days', '90', 'INT', 'BUSINESS', '考级考试日期之后仍允许录分/发证的天数（0=只允许考试当天，超出仍需开启 exam.backfill_allowed）', 1);

UPDATE sys_config
SET description = '是否允许对考试日期已过期的考级项目补录报名/成绩/发证（默认关闭）'
WHERE config_key = 'exam.backfill_allowed';