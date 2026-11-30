-- ============================================================
-- V18: 学员停课/复课与转班异动 + 请假补课预约
--   1) student 增加 suspended_at（停课时间；status 口径 1-在读，2-停课，4-已退班）
--      不 MODIFY status 列注释：大表重建风险，字典口径统一维护在 sql/schema.sql（沿 V11 教训）
--   2) 新增 student_status_log 异动日志表
--   3) 新增 makeup_lesson 补课安排表
--      防重复预约：UNIQUE (leave_request_id, status) —— 同一请假同时最多 1 条
--      「待补课(status=0)」记录（DB 硬约束）；完成/取消后允许再次安排（新 0 行与历史 1/2 行不冲突）
--
-- 幂等策略同 V10~V17：information_schema 守卫，重跑不报 Duplicate。
-- ============================================================

-- 1) student.suspended_at
SET @ddl = (
  SELECT IF(
    EXISTS (
      SELECT 1 FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'student'
        AND COLUMN_NAME = 'suspended_at'
    ),
    'SELECT 1',
    'ALTER TABLE student ADD COLUMN suspended_at DATETIME NULL COMMENT ''停课时间（status=2 时有值）'' AFTER status'
  )
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 2) student_status_log
CREATE TABLE IF NOT EXISTS `student_status_log` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  student_id BIGINT NOT NULL COMMENT '学员ID',
  change_type TINYINT NOT NULL COMMENT '1-停课，2-复课，3-转班',
  from_status TINYINT COMMENT '变更前学员状态',
  to_status TINYINT COMMENT '变更后学员状态',
  from_class_id BIGINT COMMENT '转班：原班级',
  to_class_id BIGINT COMMENT '转班：目标班级',
  suspend_start_date DATE COMMENT '停课开始日期',
  suspend_end_date DATE COMMENT '停课结束日期（复课日）',
  extended_days INT COMMENT '复课课时有效期顺延天数',
  reason VARCHAR(255) COMMENT '异动原因',
  operator_id BIGINT COMMENT '操作人',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  INDEX idx_student_created (student_id, created_at),
  INDEX idx_change_type (change_type)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='学员异动日志';

-- 3) makeup_lesson
CREATE TABLE IF NOT EXISTS `makeup_lesson` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  leave_request_id BIGINT NOT NULL COMMENT '关联已批准的请假记录',
  student_id BIGINT NOT NULL COMMENT '学员ID',
  course_id BIGINT NOT NULL COMMENT '课程ID',
  original_schedule_id BIGINT COMMENT '原请假课次（可空：请假未关联具体课次）',
  target_schedule_id BIGINT NOT NULL COMMENT '插班补课的目标课次',
  status TINYINT NOT NULL DEFAULT 0 COMMENT '0-已预约待补课，1-已完成补课，2-已取消',
  remark VARCHAR(255),
  operator_id BIGINT COMMENT '安排人',
  completed_at DATETIME COMMENT '补课完成时间',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  UNIQUE KEY uk_leave_active (leave_request_id, status),
  INDEX idx_student_status (student_id, status),
  INDEX idx_target_schedule (target_schedule_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='补课安排';
