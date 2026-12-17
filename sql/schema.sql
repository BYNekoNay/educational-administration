-- ============================================================
-- 艺术培训机构全流程教务管理平台 - 数据库建表脚本
-- 版本：v0.9（与 docs/10-数据库规范.md 保持一致）
-- 字符集：utf8mb4，存储引擎：InnoDB
--
-- 双轨管理说明（详见 docs/10-数据库规范.md §1.1）：
--   1) 本脚本用于"全新建库"（本地开发 / 演示环境）；
--   2) 存量与生产库使用 Flyway 版本化迁移（backend/src/main/resources/db/migration，仅 prod profile 启用）；
--   3) 新增结构变更时，先写迁移脚本，再同步进本文件，保证两轨结构一致。
-- ============================================================

CREATE DATABASE IF NOT EXISTS edu_admin DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;
USE edu_admin;

SET NAMES utf8mb4;
SET FOREIGN_KEY_CHECKS = 0;

-- ------------------------------------------------------------
-- 1. 用户与权限
-- ------------------------------------------------------------

DROP TABLE IF EXISTS `user`;
CREATE TABLE `user` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  username VARCHAR(50) NOT NULL UNIQUE,
  password VARCHAR(100) NOT NULL,
  real_name VARCHAR(50) NOT NULL,
  phone VARCHAR(20),
  role_code VARCHAR(30) NOT NULL,
  status TINYINT NOT NULL DEFAULT 1 COMMENT '1-启用，2-禁用',
  last_login_time DATETIME,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  version INT NOT NULL DEFAULT 0 COMMENT 'Token 版本号，禁用/角色变更时递增',
  must_change_password TINYINT NOT NULL DEFAULT 0 COMMENT '1-需强制修改密码（密码非本人设置）',
  hire_date DATE NULL COMMENT '入职日期（展示字段）',
  leave_date DATE NULL COMMENT '离职生效日，NULL=在职；<=今天 视为已离职',
  teacher_bio VARCHAR(1000) NULL COMMENT '教师简介（家长可见）',
  teacher_avatar_url VARCHAR(255) NULL COMMENT '教师头像（/api/files 受保护文件地址）',
  teacher_years INT NULL COMMENT '教龄（年）',
  teacher_education VARCHAR(100) NULL COMMENT '学历',
  teacher_qualification VARCHAR(200) NULL COMMENT '资质/证书',
  teacher_style VARCHAR(500) NULL COMMENT '教学风格',
  teacher_honors VARCHAR(500) NULL COMMENT '荣誉',
  teacher_public TINYINT NOT NULL DEFAULT 0 COMMENT '1-对外展示，0-不展示'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户账号';

DROP TABLE IF EXISTS `role`;
CREATE TABLE `role` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  role_code VARCHAR(30) NOT NULL UNIQUE,
  role_name VARCHAR(50) NOT NULL,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='角色';

DROP TABLE IF EXISTS `permission`;
CREATE TABLE `permission` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  permission_code VARCHAR(60) NOT NULL UNIQUE,
  path VARCHAR(100),
  type TINYINT NOT NULL COMMENT '1-菜单，2-接口',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='权限';

DROP TABLE IF EXISTS `sys_menu`;
CREATE TABLE `sys_menu` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  parent_id BIGINT NOT NULL DEFAULT 0 COMMENT '父菜单ID，0-顶级',
  menu_name VARCHAR(50) NOT NULL COMMENT '菜单名称',
  icon VARCHAR(50) COMMENT 'Element Plus图标名',
  path VARCHAR(200) COMMENT '前端路由路径',
  permission_code VARCHAR(60) COMMENT '关联权限码',
  sort_order INT NOT NULL DEFAULT 0 COMMENT '排序号',
  visible TINYINT NOT NULL DEFAULT 1 COMMENT '1-可见 0-隐藏',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='系统菜单';

DROP TABLE IF EXISTS `role_permission`;
CREATE TABLE `role_permission` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  role_code VARCHAR(30) NOT NULL,
  permission_code VARCHAR(60) NOT NULL,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  UNIQUE KEY uk_role_permission (role_code, permission_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='角色权限关联';

-- ------------------------------------------------------------
-- 2. 学员、家长、课程与班级
-- ------------------------------------------------------------

DROP TABLE IF EXISTS `student`;
CREATE TABLE `student` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  name VARCHAR(50) NOT NULL,
  gender TINYINT,
  birthday DATE,
  school VARCHAR(100),
  contact_phone VARCHAR(20),
  status TINYINT NOT NULL DEFAULT 1 COMMENT '1-在读，2-停课，4-已退班',
  suspended_at DATETIME COMMENT '停课时间（status=2 时有值）',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='学员档案';

DROP TABLE IF EXISTS `student_status_log`;
CREATE TABLE `student_status_log` (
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

DROP TABLE IF EXISTS `lead_info`;
CREATE TABLE `lead_info` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  student_name VARCHAR(50) NOT NULL COMMENT '潜客学员姓名',
  parent_name VARCHAR(50) COMMENT '家长姓名',
  parent_phone VARCHAR(20) NOT NULL COMMENT '联系电话',
  age_or_grade VARCHAR(30) COMMENT '年龄或年级',
  interested_course_id BIGINT COMMENT '意向课程',
  source_channel TINYINT NOT NULL DEFAULT 4 COMMENT '1-线上H5，2-老生转介绍，3-自然进店，4-其他',
  status TINYINT NOT NULL DEFAULT 0 COMMENT '0-新线索，1-跟进中，2-已约试听，3-已试听，4-已转化，5-已关闭',
  advisor_user_id BIGINT COMMENT '负责顾问（课程顾问/教务）',
  next_follow_up_at DATETIME COMMENT '下次跟进时间',
  converted_student_id BIGINT COMMENT '转化后正式学员ID',
  converted_enrollment_id BIGINT COMMENT '转化后报名记录ID',
  remark VARCHAR(255),
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  INDEX idx_status (status),
  INDEX idx_parent_phone (parent_phone),
  INDEX idx_advisor (advisor_user_id),
  INDEX idx_source_channel (source_channel),
  INDEX idx_status_next_follow (status, next_follow_up_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='潜客线索';

DROP TABLE IF EXISTS `lead_follow_up`;
CREATE TABLE `lead_follow_up` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  lead_id BIGINT NOT NULL COMMENT '线索ID',
  operator_id BIGINT COMMENT '跟进人',
  follow_method TINYINT NOT NULL DEFAULT 1 COMMENT '1-电话，2-微信，3-到店，4-其他',
  content VARCHAR(500) NOT NULL COMMENT '跟进内容',
  next_follow_up_at DATETIME COMMENT '下次跟进时间',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  INDEX idx_lead_id (lead_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='线索跟进记录';

DROP TABLE IF EXISTS `trial_booking`;
CREATE TABLE `trial_booking` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  lead_id BIGINT COMMENT '关联潜客线索（家长H5提交时自动创建/关联）',
  parent_user_id BIGINT COMMENT '家长H5提交时记录，可空（管理端代约）',
  student_name VARCHAR(50) NOT NULL COMMENT '试听学员姓名',
  parent_name VARCHAR(50) COMMENT '家长姓名',
  parent_phone VARCHAR(20) NOT NULL COMMENT '联系电话',
  course_id BIGINT NOT NULL COMMENT '试听课程',
  schedule_id BIGINT COMMENT '教务确认时关联的排课课次，可空',
  preferred_date DATE COMMENT '期望试听日期',
  status TINYINT NOT NULL DEFAULT 0 COMMENT '0-待确认，1-已确认，2-已到店试听，3-爽约，4-已取消',
  feedback VARCHAR(255) COMMENT '试听反馈',
  operator_id BIGINT COMMENT '教务操作人',
  checked_in_at DATETIME COMMENT '到店签到时间',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  INDEX idx_lead_id (lead_id),
  INDEX idx_parent_user_id (parent_user_id),
  INDEX idx_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='试听预约';

DROP TABLE IF EXISTS `parent_student`;
CREATE TABLE `parent_student` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  parent_user_id BIGINT NOT NULL,
  student_id BIGINT NOT NULL,
  relation VARCHAR(20) COMMENT '父/母/监护人等',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  UNIQUE KEY uk_parent_student (parent_user_id, student_id),
  INDEX idx_parent_user_id (parent_user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='家长学员关系';

DROP TABLE IF EXISTS `course`;
CREATE TABLE `course` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  name VARCHAR(100) NOT NULL,
  category VARCHAR(50),
  total_lessons INT NOT NULL,
  lesson_duration INT NOT NULL,
  price DECIMAL(10,2) NOT NULL,
  status TINYINT NOT NULL DEFAULT 1,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='课程类型/套餐';

DROP TABLE IF EXISTS `class_group`;
CREATE TABLE `class_group` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  course_id BIGINT NOT NULL,
  class_name VARCHAR(100) NOT NULL,
  teacher_id BIGINT NOT NULL,
  class_type TINYINT NOT NULL DEFAULT 2 COMMENT '1-1对1，2-小班，3-大班',
  max_student_count INT NOT NULL,
  start_date DATE,
  status TINYINT NOT NULL DEFAULT 1,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  INDEX idx_course_id (course_id),
  INDEX idx_teacher_id (teacher_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='班级';

DROP TABLE IF EXISTS `class_student`;
CREATE TABLE `class_student` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  class_id BIGINT NOT NULL,
  student_id BIGINT NOT NULL,
  join_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  status TINYINT NOT NULL DEFAULT 1 COMMENT '1-在班，2-已转出，3-已退出',
  leave_time DATETIME NULL COMMENT '转出/退出时间，用于还原历史在班状态',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  UNIQUE KEY uk_class_student (class_id, student_id),
  INDEX idx_student_status (student_id, status),
  -- M3（性能审查）：status 单独做谓词（如"在班学员"）时，idx_student_status 首列在前无法命中
  INDEX idx_class_status (class_id, status, is_deleted)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='班级学员关系';

DROP TABLE IF EXISTS `enrollment`;
CREATE TABLE `enrollment` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  student_id BIGINT NOT NULL,
  parent_user_id BIGINT NOT NULL COMMENT '报名申请人',
  course_id BIGINT NOT NULL,
  class_id BIGINT COMMENT '审核通过后确定的意向班级',
  status TINYINT NOT NULL DEFAULT 1 COMMENT '1-待审核，2-待缴费，3-已完成，4-已拒绝，5-已失效(超时释放/超期未审核自动关闭)，6-已退费，7-已撤回(家长主动撤回，INC-71)',
  auditor_id BIGINT COMMENT '审核人',
  audit_remark VARCHAR(255),
  hold_expire_time DATETIME COMMENT '待缴费留位截止时间',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  INDEX idx_student_id (student_id),
  INDEX idx_class_id (class_id),
  INDEX idx_status_hold (status, hold_expire_time),
  INDEX idx_parent_status_created (parent_user_id, status, is_deleted, create_time),
  INDEX idx_course_status_class (course_id, status, class_id, is_deleted)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='报名申请';

DROP TABLE IF EXISTS `enrollment_contract`;
CREATE TABLE `enrollment_contract` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  enrollment_id BIGINT NOT NULL,
  student_id BIGINT NOT NULL,
  file_url VARCHAR(255) NOT NULL COMMENT '受保护文件地址 /api/files/{storedName}',
  file_name VARCHAR(255),
  status TINYINT NOT NULL DEFAULT 1 COMMENT '1-待签署，2-已签署，3-已归档，4-已终止',
  remark VARCHAR(255),
  uploader_id BIGINT,
  signed_time DATETIME,
  refund_record_id BIGINT NULL COMMENT '退费终止关联的退费单ID',
  contract_version VARCHAR(32) NULL COMMENT '合同版本',
  signer_id BIGINT NULL COMMENT '签署人用户ID',
  signer_name VARCHAR(50) NULL COMMENT '签署人姓名',
  sign_ip VARCHAR(64) NULL COMMENT '签署IP',
  sign_user_agent VARCHAR(255) NULL COMMENT '签署客户端UA',
  signed_pdf_url VARCHAR(255) NULL COMMENT '签署归档PDF地址',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  INDEX idx_contract_enrollment (enrollment_id, is_deleted),
  INDEX idx_contract_student (student_id, is_deleted)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='报名合同/协议归档';

-- ------------------------------------------------------------
-- 3. 教室、课次、调课
-- ------------------------------------------------------------

DROP TABLE IF EXISTS `classroom`;
CREATE TABLE `classroom` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  name VARCHAR(50) NOT NULL,
  capacity INT NOT NULL,
  campus VARCHAR(50),
  status TINYINT NOT NULL DEFAULT 1,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='教室';

DROP TABLE IF EXISTS `room_booking`;
CREATE TABLE `room_booking` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  classroom_id BIGINT NOT NULL,
  start_time DATETIME NOT NULL,
  end_time DATETIME NOT NULL,
  purpose VARCHAR(100),
  applicant_id BIGINT NOT NULL,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  INDEX idx_classroom_time (classroom_id, start_time, end_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='教室预约（非常规占用）';

DROP TABLE IF EXISTS `period`;
CREATE TABLE `period` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  name VARCHAR(10) NOT NULL COMMENT '第1节~第10节',
  slot_order INT NOT NULL COMMENT '排序 1-10',
  start_time TIME NOT NULL,
  end_time TIME NOT NULL,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='课节时段';

DROP TABLE IF EXISTS `schedule_lesson`;
CREATE TABLE `schedule_lesson` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  class_id BIGINT NOT NULL,
  teacher_id BIGINT NOT NULL,
  classroom_id BIGINT NOT NULL,
  lesson_date DATE NOT NULL,
  start_time TIME NOT NULL,
  end_time TIME NOT NULL,
  status TINYINT NOT NULL DEFAULT 1 COMMENT '1-待上课，2-已完成，3-已取消，4-已调课',
  attendance_pending TINYINT NOT NULL DEFAULT 0 COMMENT '结课后考勤未补录标记：1-待补录',
  complete_time DATETIME NULL COMMENT '结课时间（撤销结课时清空）',
  source_lesson_id BIGINT COMMENT '调课后新课次回填原课次ID',
  period_id BIGINT COMMENT '关联时段表，null 表示自由时间模式',
  period_count INT DEFAULT 1 COMMENT '连堂数（>=1，如 90min 课=2）',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  INDEX idx_teacher_time (teacher_id, lesson_date, start_time, end_time),
  INDEX idx_classroom_time (classroom_id, lesson_date, start_time, end_time),
  INDEX idx_class_time (class_id, lesson_date, start_time, end_time),
  -- M1（性能审查）：按日期范围+状态检索课次（请假匹配、考勤日期区间）
  INDEX idx_lesson_date_status (lesson_date, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='课次';

DROP TABLE IF EXISTS `schedule_adjust_request`;
CREATE TABLE `schedule_adjust_request` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  lesson_id BIGINT NOT NULL COMMENT '原课次ID',
  applicant_id BIGINT NOT NULL COMMENT '发起教师',
  reason VARCHAR(255),
  expect_time DATETIME COMMENT '期望调整到的时间',
  target_teacher_id BIGINT NULL COMMENT '指定代课教师；null=原教师调课',
  leave_id BIGINT NULL COMMENT '关联教师请假单ID',
  status TINYINT NOT NULL DEFAULT 1 COMMENT '1-待审核，2-已通过，3-已驳回，4-已失效（课次结束自动关闭，INC-84）',
  auditor_id BIGINT,
  audit_remark VARCHAR(255),
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  INDEX idx_lesson_id (lesson_id),
  INDEX idx_status (status),
  INDEX idx_status_deleted_created (status, is_deleted, create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='调课申请';

-- ------------------------------------------------------------
-- 4. 考勤、作业与学情
-- ------------------------------------------------------------

DROP TABLE IF EXISTS `attendance`;
CREATE TABLE `attendance` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  lesson_id BIGINT NOT NULL,
  student_id BIGINT NOT NULL,
  status TINYINT NOT NULL COMMENT '1-到课，2-迟到，3-请假，4-缺勤，5-已作废',
  deduct_lessons DECIMAL(6,2) NOT NULL DEFAULT 0,
  required_lessons DECIMAL(6,2) NOT NULL DEFAULT 0 COMMENT '应扣课时',
  arrear_lessons DECIMAL(6,2) NOT NULL DEFAULT 0 COMMENT '欠费课时',
  check_time DATETIME,
  remark VARCHAR(255),
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  UNIQUE KEY uk_lesson_student (lesson_id, student_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='考勤';

DROP TABLE IF EXISTS `leave_request`;
CREATE TABLE `leave_request` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  student_id BIGINT NOT NULL,
  parent_user_id BIGINT NOT NULL,
  lesson_date DATE NOT NULL,
  schedule_id BIGINT COMMENT '关联课次ID（选填）',
  reason VARCHAR(255),
  status TINYINT NOT NULL DEFAULT 1 COMMENT '1-待审核，2-已通过，3-已拒绝，4-已撤回（家长撤回/退班自动撤回），5-已失效（课次结束自动关闭，INC-84）',
  audit_user_id BIGINT,
  audit_remark VARCHAR(255),
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  INDEX idx_student_id (student_id),
  INDEX idx_parent_user_id (parent_user_id),
  INDEX idx_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='请假申请';

DROP TABLE IF EXISTS `makeup_lesson`;
CREATE TABLE `makeup_lesson` (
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
  completed_by BIGINT NULL COMMENT '完成补课操作人（教师/教务ID）',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  UNIQUE KEY uk_leave_active (leave_request_id, status),
  INDEX idx_student_status (student_id, status),
  INDEX idx_target_schedule (target_schedule_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='补课安排';

DROP TABLE IF EXISTS `homework`;
CREATE TABLE `homework` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  lesson_id BIGINT NOT NULL,
  teacher_id BIGINT NOT NULL,
  content VARCHAR(1000),
  attachment_url VARCHAR(255),
  deadline DATETIME NULL COMMENT '作业截止时间',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  INDEX idx_lesson_id (lesson_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='课堂作业';

DROP TABLE IF EXISTS `homework_submission`;
CREATE TABLE `homework_submission` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  homework_id BIGINT NOT NULL COMMENT '作业ID',
  student_id BIGINT NOT NULL COMMENT '学员ID',
  parent_user_id BIGINT NOT NULL COMMENT '提交家长用户ID',
  content VARCHAR(1000) COMMENT '提交内容',
  attachment_urls VARCHAR(2000) COMMENT '附件路径 JSON 数组（复用 /api/files/upload）',
  status TINYINT NOT NULL DEFAULT 1 COMMENT '1-已提交待批改，2-已批改（0-未提交不落库，以无记录表达）',
  score VARCHAR(20) COMMENT '评分或等级（95 / A / B+）',
  teacher_comment VARCHAR(500) COMMENT '教师批改评语',
  reviewer_teacher_id BIGINT COMMENT '批改教师用户ID',
  submitted_at DATETIME COMMENT '最近提交时间',
  reviewed_at DATETIME COMMENT '批改时间',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  UNIQUE KEY uk_homework_student (homework_id, student_id),
  INDEX idx_student_status (student_id, status),
  INDEX idx_homework_status (homework_id, status),
  INDEX idx_reviewer (reviewer_teacher_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='作业提交与批改';

DROP TABLE IF EXISTS `learning_record`;
CREATE TABLE `learning_record` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  lesson_id BIGINT NOT NULL,
  student_id BIGINT NOT NULL,
  teacher_comment VARCHAR(500),
  growth_tag VARCHAR(100),
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  UNIQUE KEY uk_lesson_student (lesson_id, student_id),
  INDEX idx_student_time (student_id, create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='学情记录';

-- ------------------------------------------------------------
-- 5. 课时账户与流水
-- ------------------------------------------------------------

DROP TABLE IF EXISTS `lesson_account`;
CREATE TABLE `lesson_account` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  student_id BIGINT NOT NULL,
  course_id BIGINT NOT NULL,
  total_lessons DECIMAL(6,2) NOT NULL DEFAULT 0,
  remaining_lessons DECIMAL(6,2) NOT NULL DEFAULT 0 CHECK (remaining_lessons >= 0),
  expire_date DATE,
  version INT NOT NULL DEFAULT 0,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  UNIQUE KEY uk_student_course (student_id, course_id),
  CONSTRAINT chk_lesson_remaining_le_total CHECK (remaining_lessons <= total_lessons)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='课时账户';

DROP TABLE IF EXISTS `lesson_flow`;
CREATE TABLE `lesson_flow` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  account_id BIGINT NOT NULL,
  student_id BIGINT NOT NULL,
  lesson_id BIGINT,
  source_type TINYINT NOT NULL COMMENT '1-充值，2-考勤消费，3-回冲，4-退费，5-人工调整，6-欠费核销',
  source_id BIGINT,
  change_amount DECIMAL(6,2) NOT NULL,
  change_type TINYINT NOT NULL COMMENT '1-增加，2-减少，4-人工调整',
  before_balance DECIMAL(6,2) NOT NULL,
  after_balance DECIMAL(6,2) NOT NULL,
  remark VARCHAR(255),
  biz_no VARCHAR(64) COMMENT '人工调整幂等键（客户端生成），其余来源为 NULL',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  INDEX idx_student_time (student_id, create_time),
  INDEX idx_source (source_type, source_id),
  INDEX idx_account_time (account_id, create_time),
  UNIQUE KEY uk_lesson_flow_biz_no (biz_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='课时流水';

-- ------------------------------------------------------------
-- 6. 财务与薪资
-- ------------------------------------------------------------

DROP TABLE IF EXISTS `payment_record`;
CREATE TABLE `payment_record` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  enrollment_id BIGINT NOT NULL,
  student_id BIGINT NOT NULL,
  course_id BIGINT NOT NULL,
  lesson_count DECIMAL(6,2) NOT NULL COMMENT '授予总课时（购买课时+套餐赠课+活动赠课）',
  amount DECIMAL(10,2) NOT NULL COMMENT '实付金额',
  original_amount DECIMAL(10,2) NULL COMMENT '优惠前原价（V23 计价快照）',
  discount_amount DECIMAL(10,2) NOT NULL DEFAULT 0 COMMENT '优惠合计（套餐+优惠券，V23）',
  bonus_lessons DECIMAL(6,2) NOT NULL DEFAULT 0 COMMENT '赠送课时快照（套餐/活动赠课，V23）',
  package_id BIGINT NULL COMMENT '购买使用的阶梯课时包ID（V23）',
  promotion_id BIGINT NULL COMMENT '使用的优惠券ID（V23）',
  unit_price DECIMAL(10,2) NULL COMMENT '折后单价快照（V23）',
  biz_no VARCHAR(64) NULL COMMENT '客户端幂等键，防双击重复扣款（V23）',
  version INT NOT NULL DEFAULT 0 COMMENT '乐观锁版本号（V23，替代秒级 update_time）',
  pay_type TINYINT NOT NULL COMMENT '1-现金，2-模拟支付，3-其他',
  receipt_no VARCHAR(64) COMMENT '电子收据编号（RCPT-8位流水）',
  pay_category TINYINT NOT NULL DEFAULT 1 COMMENT '1-新报，2-续费',
  pay_time DATETIME NOT NULL,
  operator_id BIGINT,
  operator_role VARCHAR(30),
  remark VARCHAR(255),
  status TINYINT NOT NULL DEFAULT 1 COMMENT '1-正常，2-已作废',
  void_reason VARCHAR(200) NULL COMMENT '作废原因',
  void_time DATETIME NULL COMMENT '作废时间',
  void_operator_id BIGINT NULL COMMENT '作废操作人',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  UNIQUE KEY uk_payment_receipt_no (receipt_no),
  UNIQUE KEY uk_payment_biz_no (biz_no),
  INDEX idx_pay_time (pay_time),
  INDEX idx_student_id (student_id),
  INDEX idx_enrollment_id (enrollment_id),
  INDEX idx_enrollment_deleted_time (enrollment_id, is_deleted, pay_time),
  -- M2（性能审查）：按课程维度统计收入 / 删除前校验是否存在缴费记录
  INDEX idx_course_deleted_time (course_id, is_deleted, pay_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='收费记录';

DROP TABLE IF EXISTS `refund_record`;
CREATE TABLE `refund_record` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  student_id BIGINT NOT NULL,
  payment_record_id BIGINT NOT NULL COMMENT '关联的原缴费记录',
  enrollment_id BIGINT NOT NULL,
  applicant_id BIGINT NOT NULL COMMENT '退费申请人',
  applicant_role VARCHAR(30) NOT NULL COMMENT '申请人角色：EDU_ADMIN 或 PARENT',
  auditor_id BIGINT COMMENT '审核人，须与 applicant_id 不同',
  amount DECIMAL(10,2) NOT NULL,
  lesson_count DECIMAL(6,2) NOT NULL,
  status TINYINT NOT NULL DEFAULT 1 COMMENT '1-待审核，2-已通过，3-已拒绝，4-家长已撤回',
  audit_remark VARCHAR(255) NULL COMMENT '审核备注（驳回原因 / 通过附言）',
  audit_time DATETIME NULL COMMENT '退费审核时间（收付实现制对账基准，V24）',
  withdraw_snapshot TEXT NULL COMMENT 'INC-72：退班联动生成的退费单保存退班前状态快照(JSON)，退费全部驳回后据此把学员恢复为退班前状态',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  pending_enrollment_id BIGINT GENERATED ALWAYS AS (
    CASE WHEN status = 1 AND is_deleted = 0 THEN enrollment_id ELSE NULL END
  ) STORED,
  INDEX idx_payment_record_id (payment_record_id),
  INDEX idx_enrollment_id (enrollment_id),
  INDEX idx_status_deleted_created (status, is_deleted, create_time),
  INDEX idx_refund_status_audit_time (status, audit_time),
  INDEX idx_enrollment_status_deleted (enrollment_id, status, is_deleted),
  UNIQUE KEY uk_refund_pending_enrollment (pending_enrollment_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='退费记录';

DROP TABLE IF EXISTS `teacher_course`;
CREATE TABLE `teacher_course` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  user_id BIGINT NOT NULL COMMENT '教师用户ID',
  course_id BIGINT NOT NULL COMMENT '可授课程ID',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  UNIQUE KEY uk_user_course (user_id, course_id),
  INDEX idx_user_id (user_id),
  INDEX idx_course_id (course_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='教师可授课程关联表';

DROP TABLE IF EXISTS `salary_rule`;
CREATE TABLE `salary_rule` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  teacher_id BIGINT NOT NULL,
  course_id BIGINT NOT NULL,
  lesson_unit_price DECIMAL(10,2) NOT NULL,
  substitute_rate DECIMAL(4,2) NOT NULL DEFAULT 1.00 COMMENT '代课系数，默认(0,1]按主讲单价折算，机构可配置>1表示加成',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  -- INC-99：原为 UNIQUE KEY(teacher_id, course_id)，因不含 is_deleted，规则被逻辑删除后
  -- 物理键仍占用 → 同一教师同一课程永久无法重建规则，而核算只认在用规则，
  -- 该教师薪资便恒报「未配置薪资规则」。唯一性改由应用层保证
  -- （创建前查在用规则 + 命中已删除行则复活复用），此处降级为普通查询索引。
  KEY idx_teacher_course (teacher_id, course_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='薪资规则';

DROP TABLE IF EXISTS `teacher_salary`;
CREATE TABLE `teacher_salary` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  teacher_id BIGINT NOT NULL,
  salary_month VARCHAR(7) NOT NULL,
  lesson_count DECIMAL(6,2) NOT NULL DEFAULT 0,
  substitute_count DECIMAL(6,2) NOT NULL DEFAULT 0,
  base_amount DECIMAL(10,2) NOT NULL DEFAULT 0,
  substitute_amount DECIMAL(10,2) NOT NULL DEFAULT 0 COMMENT '代课金额',
  bonus_amount DECIMAL(10,2) NOT NULL DEFAULT 0,
  total_amount DECIMAL(10,2) NOT NULL DEFAULT 0,
  status TINYINT NOT NULL DEFAULT 1 COMMENT '1-待确认，2-已确认，3-已发放，4-已撤销',
  calc_snapshot_time DATETIME NOT NULL,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  UNIQUE KEY uk_teacher_month (teacher_id, salary_month)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='教师薪资结算';

DROP TABLE IF EXISTS `salary_adjustment`;
CREATE TABLE `salary_adjustment` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  teacher_salary_id BIGINT NOT NULL,
  adjust_amount DECIMAL(10,2) NOT NULL COMMENT '正数为补发，负数为扣回',
  reason VARCHAR(255) NOT NULL,
  operator_id BIGINT NOT NULL,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  INDEX idx_teacher_salary_id (teacher_salary_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='薪资调整记录';

-- ------------------------------------------------------------
-- 7. 考级、通知、统计与日志
-- ------------------------------------------------------------

DROP TABLE IF EXISTS `exam_level`;
CREATE TABLE `exam_level` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  name VARCHAR(100) NOT NULL,
  level_name VARCHAR(50) NOT NULL,
  exam_date DATE,
  -- INC-142：纯登记参考，不生成应收、不进 payment_record/财务报表，也不参与欠费计算。
  --          将来考级若真收费必须另走财务模块，不能直接取此字段。
  fee DECIMAL(10,2) NOT NULL DEFAULT 0 COMMENT '考级报名费（仅登记参考，不计入系统账目）',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='考级项目';

DROP TABLE IF EXISTS `exam_signup`;
CREATE TABLE `exam_signup` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  exam_id BIGINT NOT NULL,
  student_id BIGINT NOT NULL,
  score DECIMAL(6,2),
  certificate_no VARCHAR(60),
  certificate_file_url VARCHAR(255),
  certificate_issued_at DATETIME COMMENT '发证时间',
  status TINYINT NOT NULL DEFAULT 1 COMMENT '1-已报名，2-已考试，3-已发证',
  certificate_status TINYINT NULL COMMENT '1-有效，2-已撤销；NULL 视为历史有效',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  INDEX idx_exam_id (exam_id),
  INDEX idx_student_id (student_id),
  -- INC-24（V40）：同一考试下同一学员只能有一条报名；证书编号全库唯一，防并发重复发证
  UNIQUE KEY uk_exam_student (exam_id, student_id),
  UNIQUE KEY uk_certificate_no (certificate_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='考级报名';

DROP TABLE IF EXISTS `notice`;
CREATE TABLE `notice` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  title VARCHAR(200) NOT NULL,
  content VARCHAR(2000),
  receiver_type VARCHAR(30) NOT NULL COMMENT '接收范围：ALL/PARENT/TEACHER/角色代码或具体user_id列表(JSON)',
  receiver_id BIGINT COMMENT '若为定向通知，指向具体用户ID',
  notice_type TINYINT NOT NULL DEFAULT 1 COMMENT '1-公告，2-调课通知，3-上课提醒，4-课时不足提醒，5-报名留位到期提醒，6-考级通知',
  publish_time DATETIME,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  INDEX idx_receiver (receiver_type, receiver_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='通知公告';

DROP TABLE IF EXISTS `statistics_snapshot`;
CREATE TABLE `statistics_snapshot` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  stat_date DATE NOT NULL,
  stat_type VARCHAR(50) NOT NULL COMMENT '如 enrollment/attendance_rate/revenue/teacher_workload 等',
  stat_value DECIMAL(14,2),
  extra_json VARCHAR(2000) COMMENT '扩展维度数据，JSON字符串',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uk_date_type (stat_date, stat_type)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='统计快照';

DROP TABLE IF EXISTS `operation_log`;
CREATE TABLE `operation_log` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  operator_id BIGINT NOT NULL,
  operator_name VARCHAR(64) NULL COMMENT '操作人/登录尝试账号快照',
  module VARCHAR(50) NOT NULL,
  operation VARCHAR(100) NOT NULL,
  ip VARCHAR(50),
  target_type VARCHAR(30) NULL COMMENT '操作对象类型，如 STUDENT/USER',
  target_id BIGINT NULL COMMENT '操作对象ID，用于按对象反查谁看过',
  hit_count INT NOT NULL DEFAULT 1 COMMENT '同人同对象同日聚合次数',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  INDEX idx_operator_time (operator_id, create_time),
  INDEX idx_operation_target (target_type, target_id, create_time),
  INDEX idx_target (target_type, target_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='操作日志';

-- ------------------------------------------------------------
-- 8. 系统业务参数（V27）
-- ------------------------------------------------------------
DROP TABLE IF EXISTS `sys_config`;
CREATE TABLE `sys_config` (
  config_key VARCHAR(64) PRIMARY KEY COMMENT '参数键',
  config_value VARCHAR(255) NOT NULL COMMENT '参数值',
  value_type VARCHAR(16) NOT NULL COMMENT 'INT/DECIMAL/BOOLEAN/STRING',
  group_code VARCHAR(32) NOT NULL DEFAULT 'BUSINESS' COMMENT '参数分组',
  description VARCHAR(255) NOT NULL COMMENT '参数说明',
  editable TINYINT NOT NULL DEFAULT 1 COMMENT '1-可在线编辑，0-只读',
  operator_id BIGINT NULL COMMENT '最后修改人',
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='系统业务参数';

-- 幂等：data.sql 第 41 节同样播种 sys_config，若本文件与 data.sql 先后执行，
-- 普通 INSERT 会在重复键处中断整个种子导入（实测 DATA_FAIL）。统一改为 INSERT IGNORE。
INSERT IGNORE INTO `sys_config`
  (config_key, config_value, value_type, group_code, description, editable)
VALUES
  ('enrollment.hold_hours', '24', 'INT', 'BUSINESS', '报名审核通过后的留位时长（小时）', 1),
  ('enrollment.pending_expire_days', '7', 'INT', 'BUSINESS', '待审核报名超过多少天自动关闭并释放名额（0=不自动关闭）', 1),
  ('exam.backfill_allowed', 'false', 'BOOLEAN', 'BUSINESS', '是否允许对超出录分窗口/已过期考试日期的考级项目补录报名、成绩与发证（默认关闭）', 1),
  ('exam.result_backfill_days', '90', 'INT', 'BUSINESS', '考级考试日期之后仍允许录分/发证的天数（0=只允许考试当天，超出仍需开启 exam.backfill_allowed）', 1),
  ('lesson_account.default_valid_years', '1', 'INT', 'BUSINESS', '新课时账户默认有效期（年）', 1),
  ('reminder.low_lesson_threshold', '3', 'DECIMAL', 'BUSINESS', '低课时预警阈值（节）', 1),
  ('reminder.expiry_warning_days', '7', 'INT', 'BUSINESS', '课时到期提醒提前天数（天）', 1),
  ('reminder.lesson_ahead_max_minutes', '120', 'INT', 'BUSINESS', '上课提醒最远提前分钟数', 1),
  ('reminder.lesson_ahead_min_minutes', '30', 'INT', 'BUSINESS', '上课提醒最近提前分钟数', 1),
  ('refund.self_audit_allowed', '0', 'BOOLEAN', 'FINANCE', '是否允许退费申请人与审核人为同一人（生产保持0，仅单人机构/演示环境放开）', 1),
  ('user.force_disable_teacher', 'false', 'BOOLEAN', 'SECURITY', '是否允许超级管理员跳过交接守卫强制停用在职教师（默认关闭，须先改派课次与班级）', 1),
  ('contract.version', 'v1.0', 'STRING', 'BUSINESS', '报名合同模板版本号，家长端签署时展示并写入合同记录', 1),
  ('notification.outbound_channel', 'SMS', 'STRING', 'BUSINESS', '通知外发通道：NONE/SMS/WECHAT（未配置真实凭据时以 [模拟] 标注）', 1),
  ('enrollment.contract_required', 'false', 'BOOLEAN', 'BUSINESS', '开启后未签署报名合同禁止排课与上课', 1);

-- ------------------------------------------------------------
-- 8. 机构配置（超级管理员维护，单行/少量配置项表）
-- ------------------------------------------------------------

DROP TABLE IF EXISTS `organization`;
CREATE TABLE `organization` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  org_name VARCHAR(100) NOT NULL,
  campus VARCHAR(100),
  contact_phone VARCHAR(20),
  address VARCHAR(255),
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='机构信息配置';

DROP TABLE IF EXISTS `notification`;
CREATE TABLE `notification` (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  user_id BIGINT NOT NULL,
  type VARCHAR(32) NOT NULL COMMENT 'SCHEDULE_CHANGE|CLASS_REMINDER|EXAM_NOTICE|ANNOUNCEMENT',
  title VARCHAR(200) NOT NULL,
  content VARCHAR(500),
  related_id BIGINT COMMENT '关联业务ID',
  dedupe_key VARCHAR(160) NULL COMMENT '定时提醒幂等键',
  is_read TINYINT NOT NULL DEFAULT 0,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  INDEX idx_user_id_read (user_id, is_read, create_time DESC),
  INDEX idx_type_related_time (type, related_id, create_time),
  UNIQUE KEY uk_notification_dedupe (dedupe_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户通知';

DROP TABLE IF EXISTS `schedule_lock`;
CREATE TABLE `schedule_lock` (
  id TINYINT PRIMARY KEY,
  lock_name VARCHAR(50) NOT NULL UNIQUE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='排课事务互斥锁';
INSERT IGNORE INTO `schedule_lock` (id, lock_name) VALUES (1, 'auto_schedule');

-- ------------------------------------------------------------
-- 14. 流失预警跟进状态（P4，与 Flyway V8 对应）
-- ------------------------------------------------------------

DROP TABLE IF EXISTS `student_risk_followup`;
CREATE TABLE `student_risk_followup` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  student_id BIGINT NOT NULL COMMENT '学员ID',
  status TINYINT NOT NULL DEFAULT 0 COMMENT '0-待跟进，1-已跟进，2-暂不跟进',
  remark VARCHAR(255) COMMENT '跟进备注',
  operator_id BIGINT COMMENT '操作人(教务/超管)ID',
  followup_time DATETIME COMMENT '最近跟进时间',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  UNIQUE KEY uk_student (student_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='流失预警跟进状态';

DROP TABLE IF EXISTS `student_risk_followup_log`;
CREATE TABLE `student_risk_followup_log` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  student_id BIGINT NOT NULL COMMENT '学员ID',
  risk_level VARCHAR(16) NULL COMMENT '跟进时风险档位快照 HIGH/MEDIUM/LOW',
  risk_score INT NULL COMMENT '跟进时风险分快照',
  follow_up_status TINYINT NOT NULL COMMENT '0-待跟进，1-已跟进，2-暂不跟进',
  result_type VARCHAR(32) NULL COMMENT 'RENEWED/OBSERVING/TRANSFERRED/REFUNDED/LOST/OTHER',
  remark VARCHAR(500) NULL COMMENT '跟进备注',
  operator_id BIGINT NOT NULL COMMENT '操作人ID',
  next_follow_up_at DATETIME NULL COMMENT '下次回访时间',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  INDEX idx_student_created (student_id, create_time),
  INDEX idx_result_created (result_type, create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='风险跟进历史流水';

-- ------------------------------------------------------------
-- 12. 受保护文件归属（V20）
-- ------------------------------------------------------------
DROP TABLE IF EXISTS `file_asset`;
CREATE TABLE `file_asset` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  stored_name VARCHAR(100) NOT NULL COMMENT '落盘文件名（32位hex.ext）',
  original_name VARCHAR(255) COMMENT '原始文件名',
  content_type VARCHAR(100) COMMENT '上传时的 Content-Type',
  file_size BIGINT COMMENT '文件字节数',
  owner_user_id BIGINT NOT NULL COMMENT '上传人用户ID',
  biz_type VARCHAR(40) NULL COMMENT 'HOMEWORK_SUBMISSION/EXAM_CERTIFICATE/CLASS_MOMENT',
  biz_id BIGINT NULL COMMENT '业务主键',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  UNIQUE KEY uk_stored_name (stored_name),
  INDEX idx_biz (biz_type, biz_id),
  INDEX idx_owner (owner_user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='受保护文件归属';

-- ------------------------------------------------------------
-- 13. 课堂瞬间与阶段成长报告（V21）
-- ------------------------------------------------------------
DROP TABLE IF EXISTS `class_moment`;
CREATE TABLE `class_moment` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  class_id BIGINT NOT NULL COMMENT '班级ID',
  lesson_id BIGINT NULL COMMENT '关联课次ID（可空）',
  teacher_id BIGINT NOT NULL COMMENT '发布教师用户ID',
  content VARCHAR(500) COMMENT '瞬间正文',
  image_urls VARCHAR(2000) COMMENT '图片路径 JSON 数组（最多 9 张）',
  client_token VARCHAR(64) NULL COMMENT '客户端幂等键（防连点重复发布）',
  status TINYINT NOT NULL DEFAULT 1 COMMENT '1-正常，2-隐藏',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  UNIQUE KEY uk_client_token (client_token),
  INDEX idx_class_time (class_id, create_time),
  INDEX idx_lesson (lesson_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='课堂瞬间';

DROP TABLE IF EXISTS `student_growth_report`;
CREATE TABLE `student_growth_report` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  student_id BIGINT NOT NULL COMMENT '学员ID',
  period_type TINYINT NOT NULL COMMENT '1-月度，2-学期',
  period_start DATE NOT NULL COMMENT '统计周期开始日',
  period_end DATE NOT NULL COMMENT '统计周期结束日',
  stats_json TEXT COMMENT '统计快照 JSON',
  teacher_comment VARCHAR(1000) COMMENT '教师总评',
  teacher_id BIGINT NULL COMMENT '撰写/归属教师用户ID',
  status TINYINT NOT NULL DEFAULT 1 COMMENT '1-草稿，2-已发布',
  version INT NOT NULL DEFAULT 1 COMMENT '统计快照版本（重算 +1，CAS 乐观锁）',
  published_at DATETIME NULL COMMENT '发布时间',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  UNIQUE KEY uk_student_period (student_id, period_type, period_start)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='阶段成长报告';

-- ------------------------------------------------------------
-- 14. 教师请假（V22）
-- ------------------------------------------------------------
DROP TABLE IF EXISTS `teacher_leave`;
CREATE TABLE `teacher_leave` (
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
-- 15. 阶梯课时包与优惠券（V23）
-- ------------------------------------------------------------
DROP TABLE IF EXISTS `course_package`;
CREATE TABLE `course_package` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  course_id BIGINT NOT NULL COMMENT '课程ID',
  name VARCHAR(50) NOT NULL DEFAULT '' COMMENT '套餐名称',
  lesson_count DECIMAL(6,2) NOT NULL COMMENT '购买课时（不含赠课）',
  price DECIMAL(10,2) NOT NULL COMMENT '套餐价格',
  gift_lessons DECIMAL(6,2) NOT NULL DEFAULT 0 COMMENT '包内固定赠课',
  status TINYINT NOT NULL DEFAULT 1 COMMENT '1-在售，0-停售',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  UNIQUE KEY uk_course_lessons (course_id, lesson_count)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='阶梯课时包';

DROP TABLE IF EXISTS `promotion`;
CREATE TABLE `promotion` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  code VARCHAR(32) NOT NULL COMMENT '优惠码',
  name VARCHAR(50) NOT NULL COMMENT '优惠券名称',
  type TINYINT NOT NULL COMMENT '1-满减，2-折扣，3-活动赠课',
  discount_amount DECIMAL(10,2) NULL COMMENT '满减金额（type=1）',
  discount_rate DECIMAL(4,2) NULL COMMENT '折扣系数（type=2，如0.85）',
  bonus_lessons DECIMAL(6,2) NULL COMMENT '赠送课时（type=3）',
  min_amount DECIMAL(10,2) NOT NULL DEFAULT 0 COMMENT '最低消费金额',
  valid_from DATETIME NOT NULL COMMENT '生效时间',
  valid_to DATETIME NOT NULL COMMENT '失效时间',
  total_quota INT NULL COMMENT '总配额；NULL=不限量，0=不可用',
  per_student_limit INT NOT NULL DEFAULT 1 COMMENT '每学员限领次数',
  used_count INT NOT NULL DEFAULT 0 COMMENT '已核销次数',
  quota_return_on_refund TINYINT NOT NULL DEFAULT 0 COMMENT '退费是否回退配额：1-回退（仅课时未消耗），0-不回退',
  status TINYINT NOT NULL DEFAULT 1 COMMENT '1-启用，0-停用',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  UNIQUE KEY uk_promotion_code (code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='优惠券与促销活动';

DROP TABLE IF EXISTS `promotion_redemption`;
CREATE TABLE `promotion_redemption` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  promotion_id BIGINT NOT NULL COMMENT '优惠券ID',
  payment_record_id BIGINT NOT NULL COMMENT '缴费记录ID',
  student_id BIGINT NOT NULL COMMENT '学员ID',
  promotion_code VARCHAR(32) NOT NULL COMMENT '核销时优惠码快照',
  discount_amount DECIMAL(10,2) NOT NULL DEFAULT 0 COMMENT '本券抵扣金额',
  bonus_lessons DECIMAL(6,2) NOT NULL DEFAULT 0 COMMENT '本券赠送课时',
  status TINYINT NOT NULL DEFAULT 1 COMMENT '1-有效，2-已撤销',
  revoked_at DATETIME NULL COMMENT '撤销时间',
  revoke_reason VARCHAR(200) NULL COMMENT '撤销原因',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  UNIQUE KEY uk_redemption_payment (payment_record_id),
  INDEX idx_promo_student (promotion_id, student_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='优惠核销记录';

DROP TABLE IF EXISTS `schedule_template`;
CREATE TABLE `schedule_template` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  template_name VARCHAR(100) NOT NULL COMMENT '模板名称',
  class_id BIGINT NOT NULL COMMENT '班级ID',
  status TINYINT NOT NULL DEFAULT 1 COMMENT '1-启用，0-停用',
  remark VARCHAR(255),
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  INDEX idx_template_class (class_id, is_deleted),
  INDEX idx_template_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='排课模板';

DROP TABLE IF EXISTS `schedule_template_item`;
CREATE TABLE `schedule_template_item` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  template_id BIGINT NOT NULL COMMENT '模板ID',
  weekday TINYINT NOT NULL COMMENT '星期：1-周一...7-周日',
  period_id BIGINT NULL COMMENT '节次时段ID，可空',
  period_count INT NOT NULL DEFAULT 1 COMMENT '连堂数',
  start_time TIME NOT NULL COMMENT '开始时间',
  end_time TIME NOT NULL COMMENT '结束时间',
  teacher_id BIGINT NOT NULL COMMENT '教师ID',
  classroom_id BIGINT NULL COMMENT '教室ID',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  INDEX idx_template_item (template_id, is_deleted)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='排课模板固定节次';

DROP TABLE IF EXISTS `lesson_evaluation`;
CREATE TABLE `lesson_evaluation` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  evaluation_type TINYINT NOT NULL COMMENT '1-课次评价，2-课程/教师评价',
  parent_user_id BIGINT NOT NULL COMMENT '评价家长',
  student_id BIGINT NOT NULL COMMENT '学员ID',
  lesson_id BIGINT NULL COMMENT '课次ID（type=1）',
  course_id BIGINT NULL COMMENT '课程ID',
  teacher_id BIGINT NULL COMMENT '教师ID',
  rating TINYINT NOT NULL COMMENT '评分 1-5',
  content VARCHAR(500) COMMENT '文字评价',
  reply VARCHAR(500) COMMENT '管理端回复',
  reply_by BIGINT COMMENT '回复人',
  reply_time DATETIME,
  status TINYINT NOT NULL DEFAULT 1 COMMENT '1-显示，0-隐藏',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  UNIQUE KEY uk_eval_lesson_parent (parent_user_id, student_id, lesson_id),
  INDEX idx_eval_teacher (teacher_id),
  INDEX idx_eval_course (course_id),
  INDEX idx_eval_created (create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='家长评价';

DROP TABLE IF EXISTS `schedule_share`;
CREATE TABLE `schedule_share` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  token VARCHAR(64) NOT NULL COMMENT '公开访问令牌',
  parent_user_id BIGINT NOT NULL COMMENT '发起分享的家长',
  student_id BIGINT NOT NULL COMMENT '学员ID',
  expire_time DATETIME NOT NULL COMMENT '过期时间',
  status TINYINT NOT NULL DEFAULT 1 COMMENT '1-有效，0-已失效',
  view_count INT NOT NULL DEFAULT 0 COMMENT '访问次数',
  last_view_time DATETIME COMMENT '最近访问时间',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  is_deleted TINYINT NOT NULL DEFAULT 0,
  UNIQUE KEY uk_share_token (token),
  INDEX idx_share_parent (parent_user_id, student_id, is_deleted)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='课表分享链接';

SET FOREIGN_KEY_CHECKS = 1;
