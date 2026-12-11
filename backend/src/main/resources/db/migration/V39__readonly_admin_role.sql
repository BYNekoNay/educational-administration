-- ============================================================
-- V39: 新增「普通管理员」只读角色（ADMIN）
--   1) role：新增 ADMIN（普通管理员，全站只读）
--   2) role_permission：对齐 SUPER_ADMIN 当前全部权限码（菜单全可见）
--   3) user：新增测试账号 readonly / 123456
--
-- 只读由后端 JwtInterceptor 统一强制：ADMIN 的非 GET 请求一律 403，
-- 白名单仅放行登录态相关与消息已读。权限码只决定「看得见哪些菜单」。
-- 幂等：INSERT ... SELECT ... WHERE NOT EXISTS，可重复执行。
-- ============================================================

INSERT INTO `role` (role_code, role_name)
SELECT 'ADMIN', '普通管理员（只读）'
WHERE NOT EXISTS (SELECT 1 FROM `role` WHERE role_code = 'ADMIN');

-- 与 SUPER_ADMIN 的权限集合保持一致（含后续迁移新增的菜单码，执行时点为准）
INSERT INTO `role_permission` (role_code, permission_code)
SELECT 'ADMIN', rp.permission_code
  FROM `role_permission` rp
 WHERE rp.role_code = 'SUPER_ADMIN'
   AND rp.is_deleted = 0
   AND NOT EXISTS (SELECT 1 FROM `role_permission` x
                    WHERE x.role_code = 'ADMIN'
                      AND x.permission_code = rp.permission_code);

-- 测试账号：密码 123456（与初始化账号同一 BCrypt 串）
INSERT INTO `user` (username, password, real_name, phone, role_code, status)
SELECT 'readonly',
       '$2b$10$ZWjPz0H2FscQDKbdG1CO0OtFX91epUXwabKSLffP3zUmnLhAPDJpu',
       '只读管理员',
       '13800000030',
       'ADMIN',
       1
WHERE NOT EXISTS (SELECT 1 FROM `user` WHERE username = 'readonly');
