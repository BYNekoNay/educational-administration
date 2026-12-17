-- V43 批次：收敛 V41 存量脏数据（与 sql/migrate_v41_*.sql 中一次性 UPDATE 幂等一致）
-- 说明：V41 迁移只包含 DDL 与 sys_config 种子，未包含两个手工收敛脚本中的存量 UPDATE。
-- 本脚本可重复执行：每次仅命中仍处于异常状态的记录，已收敛记录不会再被修改。

-- 0) 同步 V41 写入的旧描述（与 schema.sql 一致；不改历史 V41/V42 迁移避免线上 checksum 变化）
UPDATE sys_config
SET description = '是否允许对超出录分窗口/已过期考试日期的考级项目补录报名、成绩与发证（默认关闭）'
WHERE config_key = 'exam.backfill_allowed'
  AND description <> '是否允许对超出录分窗口/已过期考试日期的考级项目补录报名、成绩与发证（默认关闭）';

-- 1) 超时未审核的待审核报名（>7 天）→ 5 已失效，释放名额
UPDATE enrollment e
SET e.status = 5,
    e.audit_remark = CONCAT(IFNULL(e.audit_remark, ''),
                            IF(IFNULL(e.audit_remark, '') = '', '', ' | '),
                            '存量收敛：超过 7 天未审核，系统批量关闭并释放名额'),
    e.update_time = NOW()
WHERE e.is_deleted = 0
  AND e.status = 1
  AND e.create_time < DATE_SUB(NOW(), INTERVAL 7 DAY);

-- 2) 已作废证书仍挂文件 URL 的记录 → 清空文件地址
UPDATE exam_signup
SET certificate_file_url = NULL,
    update_time = NOW()
WHERE is_deleted = 0
  AND certificate_status = 2
  AND certificate_file_url IS NOT NULL
  AND certificate_file_url <> '';

-- 3) 越界数字作业评分 → NULL（视为未评分；非数字/等级文案保留）
UPDATE homework_submission
SET score = NULL,
    update_time = NOW()
WHERE is_deleted = 0
  AND score IS NOT NULL
  AND TRIM(score) <> ''
  AND TRIM(score) REGEXP '^-?[0-9]+([.][0-9]+)?$'
  AND (CAST(TRIM(score) AS DECIMAL(10, 2)) < 0 OR CAST(TRIM(score) AS DECIMAL(10, 2)) > 100);

-- 4) 关联课次已结束或已过期的待审调课申请 → 4 已失效
UPDATE schedule_adjust_request r
JOIN schedule_lesson l ON l.id = r.lesson_id
SET r.status = 4,
    r.audit_remark = '课次已结束，历史待审申请批量失效（V43）'
WHERE r.status = 1 AND r.is_deleted = 0 AND l.is_deleted = 0 AND (l.status = 2 OR l.lesson_date < CURDATE());

-- 5) 关联课次已结束或已过期的待审家长请假 → 5 已失效
UPDATE leave_request lr
JOIN schedule_lesson l ON l.id = lr.schedule_id
SET lr.status = 5,
    lr.audit_remark = '课次已结束，历史待审请假批量失效（V43）'
WHERE lr.status = 1 AND l.is_deleted = 0 AND (l.status = 2 OR l.lesson_date < CURDATE());

-- 6) 无关联课次的待审请假（按上课日期兜底）→ 5 已失效
UPDATE leave_request
SET status = 5,
    audit_remark = '上课日期已过，历史待审请假批量失效（V43）'
WHERE status = 1 AND schedule_id IS NULL AND lesson_date < CURDATE();