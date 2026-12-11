-- ============================================================
-- V35: 家长评价与课表分享链接
--
-- 1) lesson_evaluation：家长对已结课课次（type=1）或课程/教师（type=2）
--    1-5 星评分 + 文字评价；管理端回复，教师端汇总。
-- 2) schedule_share：家长生成带有效期的只读课表分享链接，
--    免登录访问，姓名/手机号脱敏，可随时失效，接口限频。
-- 3) 管理端评价菜单与权限。
--
-- 幂等：CREATE TABLE IF NOT EXISTS / INSERT IGNORE。
-- ============================================================

SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS `lesson_evaluation` (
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

CREATE TABLE IF NOT EXISTS `schedule_share` (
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

-- 菜单与权限（permission -> sys_menu -> role_permission）
INSERT IGNORE INTO permission (permission_code, path, type)
VALUES ('menu:evaluation', '/edu/evaluations', 1);

SET @menu_exists := (
  SELECT COUNT(*) FROM sys_menu WHERE permission_code = 'menu:evaluation'
);
SET @ddl := (
  SELECT IF(
    @menu_exists > 0,
    'SELECT 1',
    'INSERT INTO sys_menu (parent_id, menu_name, icon, path, permission_code, sort_order) VALUES (3, ''家长评价'', ''Star'', ''/edu/evaluations'', ''menu:evaluation'', 17)'
  )
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

INSERT IGNORE INTO role_permission (role_code, permission_code) VALUES
  ('SUPER_ADMIN', 'menu:evaluation'),
  ('EDU_ADMIN', 'menu:evaluation');
