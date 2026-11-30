-- ============================================================
-- V19: 潜客线索与试听课转化闭环
--   1) lead_info      潜客线索（0新线索/1跟进中/2已约试听/3已试听/4已转化/5已关闭）
--   2) lead_follow_up 线索跟进记录
--   3) trial_booking  试听预约（0待确认/1已确认/2已到店/3爽约/4已取消）
--   4) 「潜客与试听」菜单 + SUPER_ADMIN/EDU_ADMIN 角色授权（沿 V12/V13 幂等规范）
--
-- 幂等策略同 V10~V18：建表 IF NOT EXISTS；ALTER 用 information_schema 守卫；
-- 菜单/权限/角色授权用 NOT EXISTS 守卫，重跑不报 Duplicate。
-- ============================================================

-- 1) 潜客线索表
CREATE TABLE IF NOT EXISTS `lead_info` (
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
  INDEX idx_source_channel (source_channel)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='潜客线索';

-- 2) 线索跟进记录表
CREATE TABLE IF NOT EXISTS `lead_follow_up` (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  lead_id BIGINT NOT NULL COMMENT '线索ID',
  operator_id BIGINT COMMENT '跟进人',
  follow_method TINYINT NOT NULL DEFAULT 1 COMMENT '1-电话，2-微信，3-到店，4-其他',
  content VARCHAR(500) NOT NULL COMMENT '跟进内容',
  next_follow_up_at DATETIME COMMENT '下次跟进时间',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  INDEX idx_lead_id (lead_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='线索跟进记录';

-- 3) 试听预约表
CREATE TABLE IF NOT EXISTS `trial_booking` (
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

-- 4) 权限码（permission 表，幂等）
INSERT INTO `permission` (permission_code, path, type)
SELECT 'menu:lead-trial', '/edu/lead-trial', 1
WHERE NOT EXISTS (SELECT 1 FROM `permission` WHERE permission_code = 'menu:lead-trial');

-- 5) 菜单（挂教务管理组 parent_id=3，沿 data.sql 显式 id 风格，幂等）
INSERT INTO `sys_menu` (id, parent_id, menu_name, icon, path, permission_code, sort_order)
SELECT 32, 3, '潜客与试听', 'UserFilled', '/edu/lead-trial', 'menu:lead-trial', 12
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE permission_code = 'menu:lead-trial');

-- 6) 角色授权：SUPER_ADMIN / EDU_ADMIN（role_permission 物理表，幂等）
INSERT INTO `role_permission` (role_code, permission_code)
SELECT 'SUPER_ADMIN', 'menu:lead-trial'
WHERE NOT EXISTS (SELECT 1 FROM `role_permission` WHERE role_code = 'SUPER_ADMIN' AND permission_code = 'menu:lead-trial');

INSERT INTO `role_permission` (role_code, permission_code)
SELECT 'EDU_ADMIN', 'menu:lead-trial'
WHERE NOT EXISTS (SELECT 1 FROM `role_permission` WHERE role_code = 'EDU_ADMIN' AND permission_code = 'menu:lead-trial');
