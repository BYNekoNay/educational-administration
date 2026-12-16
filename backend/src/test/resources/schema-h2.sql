-- ============================================================
-- 集成测试建表脚本（H2，MODE=MySQL）
-- 仅覆盖集成测试涉及的表；字段结构与 sql/schema.sql 保持一致，
-- 去掉 MySQL 专属语法（ENGINE / CHARSET / COMMENT / ON UPDATE CURRENT_TIMESTAMP）。
-- 由 application-test.yml 的 spring.sql.init 在测试上下文启动时执行。
-- ============================================================

DROP TABLE IF EXISTS user;
CREATE TABLE user (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  username VARCHAR(50) NOT NULL UNIQUE,
  password VARCHAR(100) NOT NULL,
  real_name VARCHAR(50) NOT NULL,
  phone VARCHAR(20),
  role_code VARCHAR(30) NOT NULL,
  status TINYINT NOT NULL DEFAULT 1,
  last_login_time DATETIME,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  version INT NOT NULL DEFAULT 0,
  must_change_password TINYINT NOT NULL DEFAULT 0,
  hire_date DATE,
  leave_date DATE,
  teacher_bio VARCHAR(1000),
  teacher_avatar_url VARCHAR(255),
  teacher_years INT,
  teacher_education VARCHAR(100),
  teacher_qualification VARCHAR(200),
  teacher_style VARCHAR(500),
  teacher_honors VARCHAR(500),
  teacher_public TINYINT NOT NULL DEFAULT 0
);

DROP TABLE IF EXISTS student;
CREATE TABLE student (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  name VARCHAR(50) NOT NULL,
  gender TINYINT,
  birthday DATE,
  school VARCHAR(100),
  contact_phone VARCHAR(20),
  status TINYINT NOT NULL DEFAULT 1,
  suspended_at DATETIME,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0
);

DROP TABLE IF EXISTS parent_student;
CREATE TABLE parent_student (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  parent_user_id BIGINT NOT NULL,
  student_id BIGINT NOT NULL,
  relation VARCHAR(20),
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  CONSTRAINT uk_parent_student UNIQUE (parent_user_id, student_id)
);

DROP TABLE IF EXISTS course;
CREATE TABLE course (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  name VARCHAR(100) NOT NULL,
  category VARCHAR(50),
  total_lessons INT NOT NULL,
  lesson_duration INT NOT NULL,
  price DECIMAL(10,2) NOT NULL,
  status TINYINT NOT NULL DEFAULT 1,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0
);

DROP TABLE IF EXISTS class_group;
CREATE TABLE class_group (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  course_id BIGINT NOT NULL,
  class_name VARCHAR(100) NOT NULL,
  teacher_id BIGINT NOT NULL,
  class_type TINYINT NOT NULL DEFAULT 2,
  max_student_count INT NOT NULL,
  start_date DATE,
  status TINYINT NOT NULL DEFAULT 1,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0
);

DROP TABLE IF EXISTS class_student;
CREATE TABLE class_student (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  class_id BIGINT NOT NULL,
  student_id BIGINT NOT NULL,
  join_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  status TINYINT NOT NULL DEFAULT 1,
  leave_time DATETIME,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  CONSTRAINT uk_class_student UNIQUE (class_id, student_id)
);

DROP TABLE IF EXISTS enrollment;
CREATE TABLE enrollment (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  student_id BIGINT NOT NULL,
  parent_user_id BIGINT NOT NULL,
  course_id BIGINT NOT NULL,
  class_id BIGINT,
  status TINYINT NOT NULL DEFAULT 1,
  auditor_id BIGINT,
  audit_remark VARCHAR(255),
  hold_expire_time DATETIME,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0
);

DROP TABLE IF EXISTS classroom;
CREATE TABLE classroom (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  name VARCHAR(50) NOT NULL,
  capacity INT NOT NULL,
  campus VARCHAR(50),
  status TINYINT NOT NULL DEFAULT 1,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0
);

DROP TABLE IF EXISTS schedule_lesson;
CREATE TABLE schedule_lesson (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  class_id BIGINT NOT NULL,
  teacher_id BIGINT NOT NULL,
  classroom_id BIGINT NOT NULL,
  lesson_date DATE NOT NULL,
  start_time TIME NOT NULL,
  end_time TIME NOT NULL,
  status TINYINT NOT NULL DEFAULT 1,
  complete_time DATETIME,
  attendance_pending TINYINT NOT NULL DEFAULT 0,
  source_lesson_id BIGINT,
  period_id BIGINT,
  period_count INT DEFAULT 1,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0
);

DROP TABLE IF EXISTS attendance;
CREATE TABLE attendance (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  lesson_id BIGINT NOT NULL,
  student_id BIGINT NOT NULL,
  status TINYINT NOT NULL,
  deduct_lessons DECIMAL(6,2) NOT NULL DEFAULT 0,
  required_lessons DECIMAL(6,2) NOT NULL DEFAULT 0,
  arrear_lessons DECIMAL(6,2) NOT NULL DEFAULT 0,
  check_time DATETIME,
  remark VARCHAR(255),
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  CONSTRAINT uk_attendance_lesson_student UNIQUE (lesson_id, student_id)
);

DROP TABLE IF EXISTS lesson_account;
CREATE TABLE lesson_account (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  student_id BIGINT NOT NULL,
  course_id BIGINT NOT NULL,
  total_lessons DECIMAL(6,2) NOT NULL DEFAULT 0,
  remaining_lessons DECIMAL(6,2) NOT NULL DEFAULT 0 CHECK (remaining_lessons >= 0),
  expire_date DATE,
  version INT NOT NULL DEFAULT 0,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  CONSTRAINT uk_lesson_account_student_course UNIQUE (student_id, course_id),
  CONSTRAINT chk_lesson_remaining_le_total CHECK (remaining_lessons <= total_lessons)
);

DROP TABLE IF EXISTS lesson_flow;
CREATE TABLE lesson_flow (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  account_id BIGINT NOT NULL,
  student_id BIGINT NOT NULL,
  lesson_id BIGINT,
  source_type TINYINT NOT NULL,
  source_id BIGINT,
  change_amount DECIMAL(6,2) NOT NULL,
  change_type TINYINT NOT NULL,
  before_balance DECIMAL(6,2) NOT NULL,
  after_balance DECIMAL(6,2) NOT NULL,
  remark VARCHAR(255),
  biz_no VARCHAR(64),
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  CONSTRAINT uk_lesson_flow_biz_no UNIQUE (biz_no)
);

DROP TABLE IF EXISTS payment_record;
CREATE TABLE payment_record (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  enrollment_id BIGINT NOT NULL,
  student_id BIGINT NOT NULL,
  course_id BIGINT NOT NULL,
  lesson_count DECIMAL(6,2) NOT NULL,
  amount DECIMAL(10,2) NOT NULL,
  original_amount DECIMAL(10,2),
  discount_amount DECIMAL(10,2) NOT NULL DEFAULT 0,
  bonus_lessons DECIMAL(6,2) NOT NULL DEFAULT 0,
  package_id BIGINT,
  promotion_id BIGINT,
  unit_price DECIMAL(10,2),
  biz_no VARCHAR(64),
  version INT NOT NULL DEFAULT 0,
  pay_type TINYINT NOT NULL,
  receipt_no VARCHAR(64),
  pay_category TINYINT NOT NULL DEFAULT 1,
  pay_time DATETIME NOT NULL,
  operator_id BIGINT,
  operator_role VARCHAR(30),
  remark VARCHAR(255),
  status TINYINT NOT NULL DEFAULT 1,
  void_reason VARCHAR(200),
  void_time DATETIME,
  void_operator_id BIGINT,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  CONSTRAINT uk_payment_receipt_no UNIQUE (receipt_no),
  CONSTRAINT uk_payment_biz_no UNIQUE (biz_no)
);

-- pending_enrollment_id：与生产库一致的计算列，保证"同一报名仅一条待审核退费"
DROP TABLE IF EXISTS refund_record;
CREATE TABLE refund_record (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  student_id BIGINT NOT NULL,
  payment_record_id BIGINT NOT NULL,
  enrollment_id BIGINT NOT NULL,
  applicant_id BIGINT NOT NULL,
  applicant_role VARCHAR(30) NOT NULL,
  auditor_id BIGINT,
  amount DECIMAL(10,2) NOT NULL,
  lesson_count DECIMAL(6,2) NOT NULL,
  status TINYINT NOT NULL DEFAULT 1,
  audit_remark VARCHAR(255),
  audit_time DATETIME,
  withdraw_snapshot VARCHAR(2000),
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  pending_enrollment_id BIGINT GENERATED ALWAYS AS (
    CASE WHEN status = 1 AND is_deleted = 0 THEN enrollment_id ELSE NULL END
  ),
  CONSTRAINT uk_refund_pending_enrollment UNIQUE (pending_enrollment_id)
);
CREATE INDEX IF NOT EXISTS idx_refund_status_audit_time ON refund_record (status, audit_time);

DROP TABLE IF EXISTS room_booking;
CREATE TABLE room_booking (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  classroom_id BIGINT NOT NULL,
  start_time DATETIME NOT NULL,
  end_time DATETIME NOT NULL,
  purpose VARCHAR(100),
  applicant_id BIGINT NOT NULL,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0
);

DROP TABLE IF EXISTS enrollment_contract;
CREATE TABLE enrollment_contract (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  enrollment_id BIGINT NOT NULL,
  student_id BIGINT NOT NULL,
  file_url VARCHAR(255) NOT NULL,
  file_name VARCHAR(255),
  status TINYINT NOT NULL DEFAULT 1,
  remark VARCHAR(255),
  uploader_id BIGINT,
  signed_time DATETIME,
  refund_record_id BIGINT,
  contract_version VARCHAR(32),
  signer_id BIGINT,
  signer_name VARCHAR(50),
  sign_ip VARCHAR(64),
  sign_user_agent VARCHAR(255),
  signed_pdf_url VARCHAR(255),
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0
);

DROP TABLE IF EXISTS salary_rule;
CREATE TABLE salary_rule (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  teacher_id BIGINT NOT NULL,
  course_id BIGINT NOT NULL,
  lesson_unit_price DECIMAL(10,2) NOT NULL,
  substitute_rate DECIMAL(4,2) NOT NULL DEFAULT 1.00,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0
  -- INC-99：与生产 schema.sql 保持一致，(teacher_id, course_id) 不再建物理唯一约束，
  -- 否则已逻辑删除的规则会永久阻塞同一教师同一课程重建规则。唯一性由应用层保证。
);
CREATE INDEX idx_teacher_course ON salary_rule (teacher_id, course_id);

DROP TABLE IF EXISTS teacher_salary;
CREATE TABLE teacher_salary (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  teacher_id BIGINT NOT NULL,
  salary_month VARCHAR(7) NOT NULL,
  lesson_count DECIMAL(6,2) NOT NULL DEFAULT 0,
  substitute_count DECIMAL(6,2) NOT NULL DEFAULT 0,
  base_amount DECIMAL(10,2) NOT NULL DEFAULT 0,
  substitute_amount DECIMAL(10,2) NOT NULL DEFAULT 0,
  bonus_amount DECIMAL(10,2) NOT NULL DEFAULT 0,
  total_amount DECIMAL(10,2) NOT NULL DEFAULT 0,
  status TINYINT NOT NULL DEFAULT 1,
  calc_snapshot_time DATETIME NOT NULL,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  CONSTRAINT uk_teacher_month UNIQUE (teacher_id, salary_month)
);

DROP TABLE IF EXISTS salary_adjustment;
CREATE TABLE salary_adjustment (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  teacher_salary_id BIGINT NOT NULL,
  adjust_amount DECIMAL(10,2) NOT NULL,
  reason VARCHAR(255) NOT NULL,
  operator_id BIGINT NOT NULL,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0
);

DROP TABLE IF EXISTS exam_level;
CREATE TABLE exam_level (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  name VARCHAR(100) NOT NULL,
  level_name VARCHAR(50) NOT NULL,
  exam_date DATE,
  fee DECIMAL(10,2) NOT NULL DEFAULT 0,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0
);

DROP TABLE IF EXISTS exam_signup;
CREATE TABLE exam_signup (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  exam_id BIGINT NOT NULL,
  student_id BIGINT NOT NULL,
  score DECIMAL(6,2),
  certificate_no VARCHAR(60),
  certificate_file_url VARCHAR(255),
  certificate_issued_at DATETIME,
  status TINYINT NOT NULL DEFAULT 1,
  certificate_status TINYINT,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  CONSTRAINT uk_exam_student UNIQUE (exam_id, student_id),
  CONSTRAINT uk_certificate_no UNIQUE (certificate_no)
);

DROP TABLE IF EXISTS period;
CREATE TABLE period (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  name VARCHAR(10) NOT NULL,
  slot_order INT NOT NULL,
  start_time TIME NOT NULL,
  end_time TIME NOT NULL,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);

DROP TABLE IF EXISTS schedule_lock;
CREATE TABLE schedule_lock (
  id TINYINT PRIMARY KEY,
  lock_name VARCHAR(50) NOT NULL UNIQUE
);
INSERT INTO schedule_lock (id, lock_name) VALUES (1, 'auto_schedule');

DROP TABLE IF EXISTS operation_log;
CREATE TABLE operation_log (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  operator_id BIGINT NOT NULL,
  operator_name VARCHAR(64),
  module VARCHAR(50) NOT NULL,
  operation VARCHAR(100) NOT NULL,
  ip VARCHAR(50),
  target_type VARCHAR(30),
  target_id BIGINT,
  hit_count INT NOT NULL DEFAULT 1,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_target ON operation_log (target_type, target_id);

-- ===== V27: 系统业务参数 =====
DROP TABLE IF EXISTS sys_config;
CREATE TABLE sys_config (
  config_key VARCHAR(64) PRIMARY KEY,
  config_value VARCHAR(255) NOT NULL,
  value_type VARCHAR(16) NOT NULL,
  group_code VARCHAR(32) NOT NULL DEFAULT 'BUSINESS',
  description VARCHAR(255) NOT NULL,
  editable TINYINT NOT NULL DEFAULT 1,
  operator_id BIGINT,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);
MERGE INTO sys_config (config_key, config_value, value_type, group_code, description, editable) KEY(config_key) VALUES
  ('enrollment.hold_hours', '24', 'INT', 'BUSINESS', '报名审核通过后的留位时长（小时）', 1),
  ('enrollment.pending_expire_days', '7', 'INT', 'BUSINESS', '待审核报名超过多少天自动关闭并释放名额（0=不自动关闭）', 1),
  ('exam.backfill_allowed', 'false', 'BOOLEAN', 'BUSINESS', '是否允许对考试日期已过期的考级项目补录报名/成绩/发证（默认关闭）', 1),
  ('lesson_account.default_valid_years', '1', 'INT', 'BUSINESS', '新课时账户默认有效期（年）', 1),
  ('reminder.low_lesson_threshold', '3', 'DECIMAL', 'BUSINESS', '低课时预警阈值（节）', 1),
  ('reminder.expiry_warning_days', '7', 'INT', 'BUSINESS', '课时到期提醒提前天数（天）', 1),
  ('reminder.lesson_ahead_max_minutes', '120', 'INT', 'BUSINESS', '上课提醒最远提前分钟数', 1),
  ('reminder.lesson_ahead_min_minutes', '30', 'INT', 'BUSINESS', '上课提醒最近提前分钟数', 1),
  ('notification.outbound_channel', 'SMS', 'STRING', 'BUSINESS', '通知外发通道：NONE/SMS/WECHAT（未配置真实凭据时以 [模拟] 标注）', 1),
  ('enrollment.contract_required', 'false', 'BOOLEAN', 'BUSINESS', '开启后未签署报名合同禁止排课与上课', 1);

-- 批次 E/G/H 新增的业务开关，与 sql/schema.sql 的种子保持一致
MERGE INTO sys_config (config_key, config_value, value_type, group_code, description, editable) KEY(config_key) VALUES
  ('refund.self_audit_allowed', '0', 'BOOLEAN', 'FINANCE', '是否允许退费申请人与审核人为同一人（生产保持0，仅单人机构/演示环境放开）', 1),
  ('user.force_disable_teacher', 'false', 'BOOLEAN', 'SECURITY', '是否允许超级管理员跳过交接守卫强制停用在职教师（默认关闭）', 1),
  ('contract.version', 'v1.0', 'STRING', 'BUSINESS', '报名合同模板版本号，家长端签署时展示并写入合同记录', 1);

DROP TABLE IF EXISTS notification;
CREATE TABLE notification (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  user_id BIGINT NOT NULL,
  type VARCHAR(32) NOT NULL,
  title VARCHAR(200) NOT NULL,
  content VARCHAR(500),
  related_id BIGINT,
  dedupe_key VARCHAR(160) NULL,
  is_read TINYINT NOT NULL DEFAULT 0,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT uk_notification_dedupe UNIQUE (dedupe_key)
);
CREATE INDEX IF NOT EXISTS idx_notification_type_related_time ON notification (type, related_id, create_time);


-- ===== V18: 学员异动日志 + 补课安排（与 sql/schema.sql 对齐） =====
DROP TABLE IF EXISTS student_status_log;
CREATE TABLE student_status_log (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  student_id BIGINT NOT NULL,
  change_type TINYINT NOT NULL,
  from_status TINYINT,
  to_status TINYINT,
  from_class_id BIGINT,
  to_class_id BIGINT,
  suspend_start_date DATE,
  suspend_end_date DATE,
  extended_days INT,
  reason VARCHAR(255),
  operator_id BIGINT,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_student_created ON student_status_log (student_id, created_at);
CREATE INDEX idx_change_type ON student_status_log (change_type);

DROP TABLE IF EXISTS leave_request;
CREATE TABLE leave_request (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  student_id BIGINT NOT NULL,
  parent_user_id BIGINT NOT NULL,
  lesson_date DATE NOT NULL,
  schedule_id BIGINT,
  reason VARCHAR(255),
  status TINYINT NOT NULL DEFAULT 1,
  audit_user_id BIGINT,
  audit_remark VARCHAR(255),
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_leave_request_student ON leave_request (student_id);
CREATE INDEX IF NOT EXISTS idx_leave_request_status ON leave_request (status);

DROP TABLE IF EXISTS makeup_lesson;
CREATE TABLE makeup_lesson (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  leave_request_id BIGINT NOT NULL,
  student_id BIGINT NOT NULL,
  course_id BIGINT NOT NULL,
  original_schedule_id BIGINT,
  target_schedule_id BIGINT NOT NULL,
  status TINYINT NOT NULL DEFAULT 0,
  remark VARCHAR(255),
  operator_id BIGINT,
  completed_at DATETIME,
  completed_by BIGINT,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT uk_leave_active UNIQUE (leave_request_id, status)
);
CREATE INDEX idx_student_status ON makeup_lesson (student_id, status);
CREATE INDEX idx_target_schedule ON makeup_lesson (target_schedule_id);

-- ===== V26: 风险跟进历史流水 =====
DROP TABLE IF EXISTS student_risk_followup_log;
CREATE TABLE student_risk_followup_log (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  student_id BIGINT NOT NULL,
  risk_level VARCHAR(16),
  risk_score INT,
  follow_up_status TINYINT NOT NULL,
  result_type VARCHAR(32),
  remark VARCHAR(500),
  operator_id BIGINT NOT NULL,
  next_follow_up_at DATETIME,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_student_created ON student_risk_followup_log (student_id, create_time);
CREATE INDEX IF NOT EXISTS idx_result_created ON student_risk_followup_log (result_type, create_time);

-- ===== V19: 潜客线索 / 跟进记录 / 试听预约（与 sql/schema.sql 对齐） =====
DROP TABLE IF EXISTS lead_info;
CREATE TABLE lead_info (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  student_name VARCHAR(50) NOT NULL,
  parent_name VARCHAR(50),
  parent_phone VARCHAR(20) NOT NULL,
  age_or_grade VARCHAR(30),
  interested_course_id BIGINT,
  source_channel TINYINT NOT NULL DEFAULT 4,
  status TINYINT NOT NULL DEFAULT 0,
  advisor_user_id BIGINT,
  next_follow_up_at DATETIME,
  converted_student_id BIGINT,
  converted_enrollment_id BIGINT,
  remark VARCHAR(255),
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_lead_status ON lead_info (status);
CREATE INDEX idx_lead_phone ON lead_info (parent_phone);
CREATE INDEX idx_lead_advisor ON lead_info (advisor_user_id);
CREATE INDEX idx_lead_channel ON lead_info (source_channel);
CREATE INDEX IF NOT EXISTS idx_status_next_follow ON lead_info (status, next_follow_up_at);

DROP TABLE IF EXISTS lead_follow_up;
CREATE TABLE lead_follow_up (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  lead_id BIGINT NOT NULL,
  operator_id BIGINT,
  follow_method TINYINT NOT NULL DEFAULT 1,
  content VARCHAR(500) NOT NULL,
  next_follow_up_at DATETIME,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_followup_lead ON lead_follow_up (lead_id);

DROP TABLE IF EXISTS trial_booking;
CREATE TABLE trial_booking (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  lead_id BIGINT,
  parent_user_id BIGINT,
  student_name VARCHAR(50) NOT NULL,
  parent_name VARCHAR(50),
  parent_phone VARCHAR(20) NOT NULL,
  course_id BIGINT NOT NULL,
  schedule_id BIGINT,
  preferred_date DATE,
  status TINYINT NOT NULL DEFAULT 0,
  feedback VARCHAR(255),
  operator_id BIGINT,
  checked_in_at DATETIME,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_trial_lead ON trial_booking (lead_id);
CREATE INDEX idx_trial_parent ON trial_booking (parent_user_id);
CREATE INDEX idx_trial_status ON trial_booking (status);

-- ===== V20: 安全底座（权限码校验 + 文件归属）=====
-- 集成/拦截器测试需要真实的 permission / role_permission 数据，否则权限码校验一律拒绝。
CREATE TABLE IF NOT EXISTS permission (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  permission_code VARCHAR(60) NOT NULL UNIQUE,
  path VARCHAR(100),
  type TINYINT NOT NULL DEFAULT 1,
  -- INC-134：与 sql/schema.sql 对齐。实体带 @TableLogic(is_deleted) 与自动填充的
  -- create_time/update_time，缺列会让涉及权限的写路径在 H2 直接报错，只能整段走 mock。
  create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  update_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS role_permission (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  role_code VARCHAR(30) NOT NULL,
  permission_code VARCHAR(60) NOT NULL,
  create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  update_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  UNIQUE (role_code, permission_code)
);

-- INC-134：以下 5 张表在 schema.sql 中存在但 H2 建库脚本长期缺席，
-- 且 notice / sys_menu / student_risk_followup 都是仍在活跃使用的表，
-- 导致「菜单与权限种子缺失」这类缺陷在测试体系里根本没有拦截点。

CREATE TABLE IF NOT EXISTS role (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  role_code VARCHAR(30) NOT NULL UNIQUE,
  role_name VARCHAR(50) NOT NULL,
  create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  update_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS sys_menu (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  parent_id BIGINT NOT NULL DEFAULT 0,
  menu_name VARCHAR(50) NOT NULL,
  icon VARCHAR(50),
  path VARCHAR(200),
  permission_code VARCHAR(60),
  sort_order INT NOT NULL DEFAULT 0,
  visible TINYINT NOT NULL DEFAULT 1,
  create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  update_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS notice (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  title VARCHAR(200) NOT NULL,
  content VARCHAR(2000),
  receiver_type VARCHAR(30) NOT NULL,
  receiver_id BIGINT,
  notice_type TINYINT NOT NULL DEFAULT 1,
  publish_time TIMESTAMP,
  create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  update_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS statistics_snapshot (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  stat_date DATE NOT NULL,
  stat_type VARCHAR(50) NOT NULL,
  stat_value DECIMAL(14,2),
  extra_json VARCHAR(2000),
  create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  UNIQUE (stat_date, stat_type)
);

CREATE TABLE IF NOT EXISTS student_risk_followup (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  student_id BIGINT NOT NULL,
  status TINYINT NOT NULL DEFAULT 0,
  remark VARCHAR(255),
  operator_id BIGINT,
  followup_time TIMESTAMP,
  create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  update_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT uk_h2_risk_followup_student UNIQUE (student_id)
);

CREATE TABLE IF NOT EXISTS file_asset (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  stored_name VARCHAR(100) NOT NULL,
  original_name VARCHAR(255),
  content_type VARCHAR(100),
  file_size BIGINT,
  owner_user_id BIGINT NOT NULL,
  biz_type VARCHAR(40),
  biz_id BIGINT,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  CONSTRAINT uk_file_asset_stored_name UNIQUE (stored_name)
);
CREATE INDEX IF NOT EXISTS idx_file_asset_biz ON file_asset (biz_type, biz_id);
CREATE INDEX IF NOT EXISTS idx_file_asset_owner ON file_asset (owner_user_id);

-- 最小权限种子：覆盖 5 个角色的典型页面权限码
MERGE INTO permission (permission_code, path, type) KEY(permission_code) VALUES
  ('menu:dashboard', '/admin/dashboard', 1),
  ('menu:user', '/admin/users', 1),
  ('menu:role', '/admin/roles', 1),
  ('menu:menu', '/admin/menus', 1),
  ('menu:organization', '/admin/organization', 1),
  ('menu:log', '/admin/logs', 1),
  ('menu:notice', '/admin/notices', 1),
  ('menu:student', '/edu/students', 1),
  ('menu:course', '/edu/courses', 1),
  ('menu:class', '/edu/classes', 1),
  ('menu:enrollment', '/edu/enrollments', 1),
  ('menu:schedule', '/edu/schedules', 1),
  ('menu:big-schedule', '/edu/big-schedule', 1),
  ('menu:adjust', '/edu/adjust-audit', 1),
  ('menu:classroom', '/edu/classrooms', 1),
  ('menu:attendance', '/edu/attendances', 1),
  ('menu:exam', '/edu/exams', 1),
  ('menu:teacher', '/edu/teachers', 1),
  ('menu:lead-trial', '/edu/lead-trial', 1),
  ('menu:payment', '/finance/payments', 1),
  ('menu:refund', '/finance/refunds', 1),
  ('menu:lesson-account', '/finance/lesson-accounts', 1),
  ('menu:lesson-flow', '/finance/lesson-flows', 1),
  ('menu:salary', '/finance/salaries', 1);

MERGE INTO role_permission (role_code, permission_code) KEY(role_code, permission_code) VALUES
  ('SUPER_ADMIN', 'menu:dashboard'), ('SUPER_ADMIN', 'menu:user'), ('SUPER_ADMIN', 'menu:role'),
  ('SUPER_ADMIN', 'menu:menu'), ('SUPER_ADMIN', 'menu:organization'), ('SUPER_ADMIN', 'menu:log'),
  ('SUPER_ADMIN', 'menu:notice'), ('SUPER_ADMIN', 'menu:student'), ('SUPER_ADMIN', 'menu:course'),
  ('SUPER_ADMIN', 'menu:class'), ('SUPER_ADMIN', 'menu:enrollment'), ('SUPER_ADMIN', 'menu:schedule'),
  ('SUPER_ADMIN', 'menu:big-schedule'), ('SUPER_ADMIN', 'menu:adjust'), ('SUPER_ADMIN', 'menu:classroom'),
  ('SUPER_ADMIN', 'menu:attendance'), ('SUPER_ADMIN', 'menu:exam'), ('SUPER_ADMIN', 'menu:teacher'),
  ('SUPER_ADMIN', 'menu:lead-trial'), ('SUPER_ADMIN', 'menu:payment'), ('SUPER_ADMIN', 'menu:refund'),
  ('SUPER_ADMIN', 'menu:lesson-account'), ('SUPER_ADMIN', 'menu:lesson-flow'), ('SUPER_ADMIN', 'menu:salary'),
  ('EDU_ADMIN', 'menu:dashboard'), ('EDU_ADMIN', 'menu:notice'), ('EDU_ADMIN', 'menu:student'),
  ('EDU_ADMIN', 'menu:course'), ('EDU_ADMIN', 'menu:class'), ('EDU_ADMIN', 'menu:enrollment'),
  ('EDU_ADMIN', 'menu:schedule'), ('EDU_ADMIN', 'menu:big-schedule'), ('EDU_ADMIN', 'menu:adjust'),
  ('EDU_ADMIN', 'menu:classroom'), ('EDU_ADMIN', 'menu:attendance'), ('EDU_ADMIN', 'menu:exam'),
  ('EDU_ADMIN', 'menu:teacher'), ('EDU_ADMIN', 'menu:lead-trial'),
  ('FINANCE', 'menu:dashboard'), ('FINANCE', 'menu:payment'), ('FINANCE', 'menu:refund'),
  ('FINANCE', 'menu:lesson-account'), ('FINANCE', 'menu:lesson-flow'), ('FINANCE', 'menu:salary'),
  ('TEACHER', 'menu:dashboard'),
  ('PARENT', 'menu:dashboard');

-- ===== V21: 课堂瞬间 + 阶段成长报告 =====
CREATE TABLE IF NOT EXISTS class_moment (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  class_id BIGINT NOT NULL,
  lesson_id BIGINT NULL,
  teacher_id BIGINT NOT NULL,
  content VARCHAR(500),
  image_urls VARCHAR(2000),
  client_token VARCHAR(64) NULL,
  status TINYINT NOT NULL DEFAULT 1,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  CONSTRAINT uk_class_moment_client_token UNIQUE (client_token)
);
CREATE INDEX IF NOT EXISTS idx_class_moment_class_time ON class_moment (class_id, create_time);
CREATE INDEX IF NOT EXISTS idx_class_moment_lesson ON class_moment (lesson_id);

CREATE TABLE IF NOT EXISTS student_growth_report (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  student_id BIGINT NOT NULL,
  period_type TINYINT NOT NULL,
  period_start DATE NOT NULL,
  period_end DATE NOT NULL,
  stats_json CLOB,
  teacher_comment VARCHAR(1000),
  teacher_id BIGINT NULL,
  status TINYINT NOT NULL DEFAULT 1,
  version INT NOT NULL DEFAULT 1,
  published_at DATETIME NULL,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  CONSTRAINT uk_growth_student_period UNIQUE (student_id, period_type, period_start)
);

-- ===== V37: 作业截止时间 =====
DROP TABLE IF EXISTS homework;
CREATE TABLE homework (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  lesson_id BIGINT NOT NULL,
  teacher_id BIGINT NOT NULL,
  content VARCHAR(1000),
  attachment_url VARCHAR(255),
  deadline DATETIME,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0
);

CREATE INDEX IF NOT EXISTS idx_homework_lesson ON homework (lesson_id);

-- 作业提交与批改（家长端分页/提交状态填充依赖；镜像 sql/schema.sql）
CREATE TABLE IF NOT EXISTS homework_submission (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  homework_id BIGINT NOT NULL,
  student_id BIGINT NOT NULL,
  parent_user_id BIGINT NOT NULL,
  content VARCHAR(1000),
  attachment_urls VARCHAR(2000),
  status TINYINT NOT NULL DEFAULT 1,
  score VARCHAR(20),
  teacher_comment VARCHAR(500),
  reviewer_teacher_id BIGINT,
  submitted_at DATETIME,
  reviewed_at DATETIME,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  CONSTRAINT uk_homework_student UNIQUE (homework_id, student_id)
);
CREATE INDEX IF NOT EXISTS idx_submission_student_status ON homework_submission (student_id, status);
CREATE INDEX IF NOT EXISTS idx_submission_homework_status ON homework_submission (homework_id, status);

-- learning_record 进入 H2 基线（V21 起成长报告按学员+时间扫描学情；此前集成测试未用到该表）
CREATE TABLE IF NOT EXISTS learning_record (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  lesson_id BIGINT NOT NULL,
  student_id BIGINT NOT NULL,
  teacher_comment VARCHAR(500),
  growth_tag VARCHAR(100),
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  CONSTRAINT uk_lr_lesson_student UNIQUE (lesson_id, student_id)
);

-- H2 索引名为 schema 全局唯一，不能与 lesson_flow.idx_student_time 重名
CREATE INDEX IF NOT EXISTS idx_lr_student_time ON learning_record (student_id, create_time);

-- ===== V22: 教师请假与批量代课 =====
CREATE TABLE IF NOT EXISTS schedule_adjust_request (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  lesson_id BIGINT NOT NULL,
  applicant_id BIGINT NOT NULL,
  reason VARCHAR(255),
  expect_time DATETIME,
  target_teacher_id BIGINT NULL,
  leave_id BIGINT NULL,
  status TINYINT NOT NULL DEFAULT 1,
  auditor_id BIGINT,
  audit_remark VARCHAR(255),
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_adjust_lesson ON schedule_adjust_request (lesson_id);
CREATE INDEX IF NOT EXISTS idx_adjust_status ON schedule_adjust_request (status);

CREATE TABLE IF NOT EXISTS teacher_course (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  user_id BIGINT NOT NULL,
  course_id BIGINT NOT NULL,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  CONSTRAINT uk_teacher_course_user_course UNIQUE (user_id, course_id)
);

CREATE TABLE IF NOT EXISTS teacher_leave (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  teacher_id BIGINT NOT NULL,
  start_date DATE NOT NULL,
  end_date DATE NOT NULL,
  reason VARCHAR(500) NOT NULL,
  status TINYINT NOT NULL DEFAULT 1,
  snapshot_lesson_ids VARCHAR(1000) NULL,
  total_lesson_count INT NOT NULL DEFAULT 0,
  resolved_lesson_count INT NOT NULL DEFAULT 0,
  auditor_id BIGINT NULL,
  audit_remark VARCHAR(500) NULL,
  last_resolved_at DATETIME NULL,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_teacher_leave_teacher_status ON teacher_leave (teacher_id, status);
CREATE INDEX IF NOT EXISTS idx_teacher_leave_date_range ON teacher_leave (start_date, end_date);

-- V22：教师请假菜单权限码 + 角色授权（SUPER_ADMIN / EDU_ADMIN）
MERGE INTO permission (permission_code, path, type) KEY(permission_code) VALUES
  ('menu:teacher-leave', '/edu/teacher-leaves', 1);

MERGE INTO role_permission (role_code, permission_code) KEY(role_code, permission_code) VALUES
  ('SUPER_ADMIN', 'menu:teacher-leave'),
  ('EDU_ADMIN', 'menu:teacher-leave');

-- ===== V23: 阶梯课时包 + 优惠券 + 统一计价 =====
CREATE TABLE IF NOT EXISTS course_package (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  course_id BIGINT NOT NULL,
  name VARCHAR(50) NOT NULL DEFAULT '',
  lesson_count DECIMAL(6,2) NOT NULL,
  price DECIMAL(10,2) NOT NULL,
  gift_lessons DECIMAL(6,2) NOT NULL DEFAULT 0,
  status TINYINT NOT NULL DEFAULT 1,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  CONSTRAINT uk_course_package_course_lessons UNIQUE (course_id, lesson_count)
);

CREATE TABLE IF NOT EXISTS promotion (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  code VARCHAR(32) NOT NULL,
  name VARCHAR(50) NOT NULL,
  type TINYINT NOT NULL,
  discount_amount DECIMAL(10,2),
  discount_rate DECIMAL(4,2),
  bonus_lessons DECIMAL(6,2),
  min_amount DECIMAL(10,2) NOT NULL DEFAULT 0,
  valid_from DATETIME NOT NULL,
  valid_to DATETIME NOT NULL,
  total_quota INT,
  per_student_limit INT NOT NULL DEFAULT 1,
  used_count INT NOT NULL DEFAULT 0,
  quota_return_on_refund TINYINT NOT NULL DEFAULT 0,
  status TINYINT NOT NULL DEFAULT 1,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  CONSTRAINT uk_promotion_code UNIQUE (code)
);

CREATE TABLE IF NOT EXISTS promotion_redemption (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  promotion_id BIGINT NOT NULL,
  payment_record_id BIGINT NOT NULL,
  student_id BIGINT NOT NULL,
  promotion_code VARCHAR(32) NOT NULL,
  discount_amount DECIMAL(10,2) NOT NULL DEFAULT 0,
  bonus_lessons DECIMAL(6,2) NOT NULL DEFAULT 0,
  status TINYINT NOT NULL DEFAULT 1,
  revoked_at DATETIME,
  revoke_reason VARCHAR(200),
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  CONSTRAINT uk_redemption_payment UNIQUE (payment_record_id)
);
CREATE INDEX IF NOT EXISTS idx_redemption_promo_student ON promotion_redemption (promotion_id, student_id);

MERGE INTO permission (permission_code, path, type) KEY(permission_code) VALUES
  ('menu:pricing', '/finance/pricing', 1);

MERGE INTO role_permission (role_code, permission_code) KEY(role_code, permission_code) VALUES
  ('SUPER_ADMIN', 'menu:pricing'),
  ('FINANCE', 'menu:pricing');

-- ===== V24: 财务对账（退费审核时间 + 报表权限）=====
MERGE INTO permission (permission_code, path, type) KEY(permission_code) VALUES
  ('menu:finance-report', '/finance/reconciliation', 1);

MERGE INTO role_permission (role_code, permission_code) KEY(role_code, permission_code) VALUES
  ('SUPER_ADMIN', 'menu:finance-report'),
  ('FINANCE', 'menu:finance-report');

-- ===== V26: 教学成果中心 =====
MERGE INTO permission (permission_code, path, type) KEY(permission_code) VALUES
  ('menu:teaching-hub', '/edu/teaching-hub', 1);

MERGE INTO role_permission (role_code, permission_code) KEY(role_code, permission_code) VALUES
  ('SUPER_ADMIN', 'menu:teaching-hub'),
  ('EDU_ADMIN', 'menu:teaching-hub');

-- ===== V34: 排课模板 =====
DROP TABLE IF EXISTS schedule_template_item;
DROP TABLE IF EXISTS schedule_template;
CREATE TABLE schedule_template (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  template_name VARCHAR(100) NOT NULL,
  class_id BIGINT NOT NULL,
  status TINYINT NOT NULL DEFAULT 1,
  remark VARCHAR(255),
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0
);

CREATE TABLE schedule_template_item (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  template_id BIGINT NOT NULL,
  weekday TINYINT NOT NULL,
  period_id BIGINT,
  period_count INT NOT NULL DEFAULT 1,
  start_time TIME NOT NULL,
  end_time TIME NOT NULL,
  teacher_id BIGINT NOT NULL,
  classroom_id BIGINT,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0
);

MERGE INTO permission (permission_code, path, type) KEY(permission_code) VALUES
  ('menu:schedule-template', '/edu/schedule-templates', 1);

-- ===== V35: 家长评价与课表分享 =====
DROP TABLE IF EXISTS lesson_evaluation;
DROP TABLE IF EXISTS schedule_share;
CREATE TABLE lesson_evaluation (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  evaluation_type TINYINT NOT NULL,
  parent_user_id BIGINT NOT NULL,
  student_id BIGINT NOT NULL,
  lesson_id BIGINT,
  course_id BIGINT,
  teacher_id BIGINT,
  rating TINYINT NOT NULL,
  content VARCHAR(500),
  reply VARCHAR(500),
  reply_by BIGINT,
  reply_time DATETIME,
  status TINYINT NOT NULL DEFAULT 1,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  UNIQUE (parent_user_id, student_id, lesson_id)
);

CREATE TABLE schedule_share (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  token VARCHAR(64) NOT NULL UNIQUE,
  parent_user_id BIGINT NOT NULL,
  student_id BIGINT NOT NULL,
  expire_time DATETIME NOT NULL,
  status TINYINT NOT NULL DEFAULT 1,
  view_count INT NOT NULL DEFAULT 0,
  last_view_time DATETIME,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0
);

MERGE INTO permission (permission_code, path, type) KEY(permission_code) VALUES
  ('menu:evaluation', '/edu/evaluations', 1);

-- ===== 机构信息（合同 PDF） =====
DROP TABLE IF EXISTS organization;
CREATE TABLE organization (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  org_name VARCHAR(100) NOT NULL,
  campus VARCHAR(100),
  contact_phone VARCHAR(20),
  address VARCHAR(255),
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);
