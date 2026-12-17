-- ============================================================================
-- V43 存量数据收敛（与 Flyway V43__converge_v41_stock_data.sql 幂等一致）
-- 将 V41 之前遗留的报名/证书/评分/调课/请假脏数据一次性收敛到当前代码口径。
-- 目标库：edu_admin（MySQL 8）；可重复执行。
-- ============================================================================

-- 0) 同步 V41 写入的旧描述（不改历史 V41/V42 迁移，避免 Flyway checksum 变化）
UPDATE sys_config
SET description = '是否允许对超出录分窗口/已过期考试日期的考级项目补录报名、成绩与发证（默认关闭）'
WHERE config_key = 'exam.backfill_allowed'
  AND description <> '是否允许对超出录分窗口/已过期考试日期的考级项目补录报名、成绩与发证（默认关闭）';

-- 1) 超过 7 天未审核的待审核报名 → 5 已失效
UPDATE enrollment e
SET e.status = 5,
    e.audit_remark = CONCAT(IFNULL(e.audit_remark, ''),
                            IF(IFNULL(e.audit_remark, '') = '', '', ' | '),
                            '存量收敛：超过 7 天未审核，系统批量关闭并释放名额'),
    e.update_time = NOW()
WHERE e.is_deleted = 0
  AND e.status = 1
  AND e.create_time < DATE_SUB(NOW(), INTERVAL 7 DAY);

-- 2) 已作废证书仍挂文件 URL → 清空
UPDATE exam_signup
SET certificate_file_url = NULL,
    update_time = NOW()
WHERE is_deleted = 0
  AND certificate_status = 2
  AND certificate_file_url IS NOT NULL
  AND certificate_file_url <> '';

-- 3) 越界数字作业评分 → NULL
UPDATE homework_submission
SET score = NULL,
    update_time = NOW()
WHERE is_deleted = 0
  AND score IS NOT NULL
  AND TRIM(score) <> ''
  AND TRIM(score) REGEXP '^-?[0-9]+([.][0-9]+)?$'
  AND (CAST(TRIM(score) AS DECIMAL(10, 2)) < 0 OR CAST(TRIM(score) AS DECIMAL(10, 2)) > 100);

-- 4) 关联课次结束/过期的待审调课 → 4 已失效
UPDATE schedule_adjust_request r
JOIN schedule_lesson l ON l.id = r.lesson_id
SET r.status = 4,
    r.audit_remark = '课次已结束，历史待审申请批量失效（V43）'
WHERE r.status = 1 AND r.is_deleted = 0 AND l.is_deleted = 0 AND (l.status = 2 OR l.lesson_date < CURDATE());

-- 5) 关联课次结束/过期的待审请假 → 5 已失效
UPDATE leave_request lr
JOIN schedule_lesson l ON l.id = lr.schedule_id
SET lr.status = 5,
    lr.audit_remark = '课次已结束，历史待审请假批量失效（V43）'
WHERE lr.status = 1 AND l.is_deleted = 0 AND (l.status = 2 OR l.lesson_date < CURDATE());

-- 6) 无关联课次的过期待审请假 → 5 已失效
UPDATE leave_request
SET status = 5,
    audit_remark = '上课日期已过，历史待审请假批量失效（V43）'
WHERE status = 1 AND schedule_id IS NULL AND lesson_date < CURDATE();

-- 校验：以下计数应全部为 0
SELECT '超7天待审报名' AS check_item, COUNT(*) AS cnt
FROM enrollment WHERE is_deleted = 0 AND status = 1 AND create_time < DATE_SUB(NOW(), INTERVAL 7 DAY)
UNION ALL
SELECT '作废证书带文件', COUNT(*)
FROM exam_signup WHERE is_deleted = 0 AND certificate_status = 2 AND certificate_file_url IS NOT NULL AND certificate_file_url <> ''
UNION ALL
SELECT '越界数字评分', COUNT(*)
FROM homework_submission WHERE is_deleted = 0 AND score IS NOT NULL AND TRIM(score) <> ''
  AND TRIM(score) REGEXP '^-?[0-9]+([.][0-9]+)?$'
  AND (CAST(TRIM(score) AS DECIMAL(10, 2)) < 0 OR CAST(TRIM(score) AS DECIMAL(10, 2)) > 100);