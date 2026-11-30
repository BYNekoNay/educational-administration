-- ============================================================
-- V22: 教师请假与批量代课改派（B3）
--
-- 1) 新建教师请假表 teacher_leave（独立表，绝不复用家长/学员请假表
--    leave_request —— 后者被 AttendanceServiceImpl 以 .ne(status, 3)
--    反选"请假即不扣课时"，混入教师请假会导致课时核算口径错乱）。
-- 2) schedule_adjust_request 幂等扩展两列：
--      target_teacher_id —— 指定代课教师（null=原教师调课）
--      leave_id          —— 关联教师请假单
-- 3) 幂等播种「教师请假」菜单与权限（不硬编码 sys_menu.id，
--    沿用 V10 的 COUNT(permission_code) + PREPARE 范式）。
-- 4) 补齐 teacher_course 双师映射（INSERT IGNORE），避免候选代课
--    教师池为空（原 12 门课有 10 门仅 1 名教师）。
--
-- 幂等约束：CREATE TABLE IF NOT EXISTS / information_schema 判定 /
-- INSERT IGNORE，全部可重复执行。
-- ============================================================

SET NAMES utf8mb4;

-- ------------------------------------------------------------
-- 1. 教师请假
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `teacher_leave` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  teacher_id BIGINT NOT NULL COMMENT '请假教师用户ID',
  start_date DATE NOT NULL COMMENT '请假开始日期',
  end_date DATE NOT NULL COMMENT '请假结束日期',
  reason VARCHAR(500) NOT NULL COMMENT '请假原因',
  status TINYINT NOT NULL DEFAULT 1 COMMENT '1-待审核，2-全部已安排，3-已驳回，4-部分已安排，5-已关闭',
  snapshot_lesson_ids VARCHAR(1000) NULL COMMENT '提交时受影响课次ID快照（逗号分隔，仅展示）',
  total_lesson_count INT NOT NULL DEFAULT 0 COMMENT '请假时段内受影响课次数',
  resolved_lesson_count INT NOT NULL DEFAULT 0 COMMENT '已安排代课的课次数',
  auditor_id BIGINT NULL COMMENT '审批教务用户ID',
  audit_remark VARCHAR(500) NULL COMMENT '审批备注',
  last_resolved_at DATETIME NULL COMMENT '最近一次完成安排的时间',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  INDEX idx_teacher_status (teacher_id, status),
  INDEX idx_date_range (start_date, end_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='教师请假';

-- ------------------------------------------------------------
-- 2. schedule_adjust_request：两列（各写独立块，避免整条 ALTER 被跳过）
-- ------------------------------------------------------------

SET @ddl = (
  SELECT IF(
    EXISTS (
      SELECT 1 FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'schedule_adjust_request'
        AND COLUMN_NAME = 'target_teacher_id'
    ),
    'SELECT 1',
    'ALTER TABLE schedule_adjust_request ADD COLUMN target_teacher_id BIGINT NULL COMMENT ''指定代课教师；null=原教师调课'''
  )
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl = (
  SELECT IF(
    EXISTS (
      SELECT 1 FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'schedule_adjust_request'
        AND COLUMN_NAME = 'leave_id'
    ),
    'SELECT 1',
    'ALTER TABLE schedule_adjust_request ADD COLUMN leave_id BIGINT NULL COMMENT ''关联教师请假单ID'''
  )
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ------------------------------------------------------------
-- 3. 菜单与权限种子（permission -> sys_menu -> role_permission）
-- ------------------------------------------------------------
INSERT IGNORE INTO permission (permission_code, path, type)
VALUES ('menu:teacher-leave', '/edu/teacher-leaves', 1);

SET @menu_exists := (
  SELECT COUNT(*) FROM sys_menu WHERE permission_code = 'menu:teacher-leave'
);
SET @ddl := (
  SELECT IF(
    @menu_exists > 0,
    'SELECT 1',
    'INSERT INTO sys_menu (parent_id, menu_name, icon, path, permission_code, sort_order) VALUES (3, ''教师请假'', ''User'', ''/edu/teacher-leaves'', ''menu:teacher-leave'', 13)'
  )
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 硬约束：必须同时给 SUPER_ADMIN 与 EDU_ADMIN 授权，否则菜单可见但接口 403
INSERT IGNORE INTO role_permission (role_code, permission_code) VALUES
  ('SUPER_ADMIN', 'menu:teacher-leave'),
  ('EDU_ADMIN', 'menu:teacher-leave');

-- ------------------------------------------------------------
-- 4. 教师可授课程双师映射（每门课至少 2 名在职教师）
--    现有 6 位教师按相邻学科互补，保证 12 门课候选池非空。
-- ------------------------------------------------------------
INSERT IGNORE INTO teacher_course (user_id, course_id) VALUES
  (16, 1),   -- 周老师(书法) → 少儿美术启蒙：造型基础互补
  (16, 11),  -- 周老师 → 素描基础
  (4, 4),    -- 张老师(美术) → 硬笔书法
  (4, 8),    -- 张老师 → 软笔书法
  (17, 2),   -- 孙老师(声乐) → 钢琴基础：乐理共通
  (18, 3),   -- 郑老师(主持) → 中国舞：舞台表演互补
  (18, 7),   -- 郑老师 → 芭蕾舞基础
  (17, 10);  -- 孙老师 → 少儿主持：发声训练共通
