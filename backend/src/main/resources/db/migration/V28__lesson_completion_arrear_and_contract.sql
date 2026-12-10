-- ============================================================
-- V28: 课次结课闭环 + 欠费落账 + 报名合同归档
--
-- 1) attendance 增加 required_lessons / arrear_lessons（应扣/欠费课时）。
-- 2) enrollment_contract 报名合同/协议归档表。
-- 3) 统一历史考勤消费流水口径：change_type=2 / source_type=2，
--    source_id 回填为 attendance.id（P2 课消统计按流水口径）。
-- 4) 清理种子/历史中「缺勤(status=4)却 deduct_lessons>0」的矛盾考勤：
--    先归还已扣课时，再删除对应消费流水，最后把 deduct_lessons 置 0。
--
-- 幂等：information_schema 判断 + CREATE TABLE IF NOT EXISTS。
-- ============================================================

SET NAMES utf8mb4;

-- ------------------------------------------------------------
-- 1. attendance 应扣/欠费字段
-- ------------------------------------------------------------
SET @ddl = (
  SELECT IF(
    EXISTS (SELECT 1 FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'attendance'
              AND COLUMN_NAME = 'required_lessons'),
    'SELECT 1',
    'ALTER TABLE attendance ADD COLUMN required_lessons DECIMAL(6,2) NOT NULL DEFAULT 0 COMMENT ''应扣课时'' AFTER deduct_lessons'
  )
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl = (
  SELECT IF(
    EXISTS (SELECT 1 FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'attendance'
              AND COLUMN_NAME = 'arrear_lessons'),
    'SELECT 1',
    'ALTER TABLE attendance ADD COLUMN arrear_lessons DECIMAL(6,2) NOT NULL DEFAULT 0 COMMENT ''欠费课时'' AFTER required_lessons'
  )
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ------------------------------------------------------------
-- 2. 报名合同/协议归档
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `enrollment_contract` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  enrollment_id BIGINT NOT NULL,
  student_id BIGINT NOT NULL,
  file_url VARCHAR(255) NOT NULL COMMENT '受保护文件地址 /api/files/{storedName}',
  file_name VARCHAR(255),
  status TINYINT NOT NULL DEFAULT 1 COMMENT '1-待签署，2-已签署，3-已归档',
  remark VARCHAR(255),
  uploader_id BIGINT,
  signed_time DATETIME,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  INDEX idx_contract_enrollment (enrollment_id, is_deleted),
  INDEX idx_contract_student (student_id, is_deleted)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='报名合同/协议归档';

-- ------------------------------------------------------------
-- 3. 统一历史考勤消费流水口径
-- ------------------------------------------------------------
UPDATE lesson_flow
SET source_type = 2
WHERE change_type = 2
  AND source_type = 3
  AND remark LIKE '考勤扣减%';

UPDATE lesson_flow lf
JOIN attendance a ON a.lesson_id = lf.lesson_id AND a.student_id = lf.student_id
SET lf.source_id = a.id
WHERE lf.change_type = 2
  AND lf.source_type = 2
  AND lf.remark LIKE '考勤扣减%';

-- ------------------------------------------------------------
-- 4. 清理「缺勤却扣课时」矛盾记录（先备份后由运维执行亦可重复运行）
-- ------------------------------------------------------------
DROP TEMPORARY TABLE IF EXISTS tmp_absent_deduct;
CREATE TEMPORARY TABLE tmp_absent_deduct AS
SELECT lf.account_id AS account_id, SUM(-lf.change_amount) AS restore_amount
FROM lesson_flow lf
JOIN attendance a ON a.lesson_id = lf.lesson_id AND a.student_id = lf.student_id
WHERE a.status = 4
  AND a.deduct_lessons > 0
  AND lf.change_type = 2
  AND lf.change_amount < 0
GROUP BY lf.account_id;

UPDATE lesson_account la
JOIN tmp_absent_deduct t ON t.account_id = la.id
SET la.remaining_lessons = la.remaining_lessons + t.restore_amount,
    la.version = la.version + 1;

DELETE lf
FROM lesson_flow lf
JOIN attendance a ON a.lesson_id = lf.lesson_id AND a.student_id = lf.student_id
WHERE a.status = 4
  AND a.deduct_lessons > 0
  AND lf.change_type = 2
  AND lf.change_amount < 0;

UPDATE attendance
SET deduct_lessons = 0,
    required_lessons = 0,
    arrear_lessons = 0
WHERE status = 4
  AND deduct_lessons > 0;

DROP TEMPORARY TABLE IF EXISTS tmp_absent_deduct;
