-- ============================================================
-- 艺术培训机构全流程教务管理平台 - 数据库一键重置（v2.0）
-- 
-- 说明：本项目 SQL 拆分为建表（schema.sql）和填充（data.sql）
--   schema.sql: DDL - 建表、索引、约束（需在 edu_admin 库内执行）
--   data.sql:   DML - 角色、用户、课程、班级、学员、排课、考勤等演示数据
--   reset.sql:  本文件。仅负责 DROP + CREATE 空库，不包含 SOURCE（避免与脚本重复执行）
--
-- 用法（三选一）：
--   PowerShell:  .\sql\reset-all.ps1  （推荐：依次执行 reset.sql → schema.sql → data.sql）
--   分步执行:    Get-Content sql\reset.sql | mysql -uroot -p123456
--                Get-Content sql\schema.sql | mysql -uroot -p123456 -D edu_admin
--                Get-Content sql\data.sql | mysql -uroot -p123456 -D edu_admin
--   Bash:        mysql -uroot -p123456 < sql/reset.sql && mysql -uroot -p123456 -D edu_admin < sql/schema.sql && mysql -uroot -p123456 -D edu_admin < sql/data.sql
--
-- 数据规模：22用户 12课程 12班级 12学员 15报名 232排课(含period时段) 24考勤 10时段
-- 版本：v2.0
-- ============================================================

DROP DATABASE IF EXISTS edu_admin;
CREATE DATABASE edu_admin DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;
USE edu_admin;
SET NAMES utf8mb4;
SET FOREIGN_KEY_CHECKS = 1;
