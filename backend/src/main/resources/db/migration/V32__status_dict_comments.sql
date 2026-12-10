-- 2026-12-10 状态字典对齐（幂等）
-- 1) enrollment.status 实际已写入 6=已退费（全额退费时由 FinanceServiceImpl 回写），补齐列注释。
-- 2) attendance.status 实际已写入 5=已作废（调课/代课回冲时由 AttendanceServiceImpl 标记），补齐列注释。
-- MODIFY COLUMN 重复执行结果一致，可作为幂等迁移反复运行。
ALTER TABLE `enrollment`
    MODIFY COLUMN `status` TINYINT NOT NULL DEFAULT 1
        COMMENT '1-待审核，2-待缴费，3-已完成，4-已拒绝，5-已失效(超时释放)，6-已退费';

ALTER TABLE `attendance`
    MODIFY COLUMN `status` TINYINT NOT NULL
        COMMENT '1-到课，2-迟到，3-请假，4-缺勤，5-已作废';
