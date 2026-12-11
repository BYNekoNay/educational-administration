-- 2026-12-11 演示数据补充：冬季续费（11 月 5 笔 / 12 月 7 笔）
-- 用途：修复看板「本月营收 0」与「11 月营收 0」，同时补出近两月续费流水。
-- 口径：payment_record.pay_category=2（续费），lesson_flow source_type=1/change_type=1（充值）。
-- 执行后需按账户重算 flow 的 before/after 与 lesson_account.remaining_lessons。
SET NAMES utf8mb4;
START TRANSACTION;

INSERT INTO payment_record
  (id, enrollment_id, student_id, course_id, lesson_count, amount, discount_amount, bonus_lessons,
   pay_type, receipt_no, pay_category, pay_time, operator_id, operator_role, remark, status,
   create_time, update_time)
VALUES
  (98, 93, 79, 12, 16, 1600.00, 0, 0, 2, 'RCPT-00000098', 2, '2026-11-06 10:30:00', 3, 'FINANCE', '续费-朗诵表演班', 1, '2026-11-06 10:30:00', '2026-11-06 10:30:00'),
  (99, 64, 50,  7, 20, 2800.00, 0, 0, 2, 'RCPT-00000099', 2, '2026-11-10 10:30:00', 3, 'FINANCE', '续费-芭蕾舞基础班', 1, '2026-11-10 10:30:00', '2026-11-10 10:30:00'),
  (100, 68, 54, 8, 16, 1600.00, 0, 0, 2, 'RCPT-00000100', 2, '2026-11-14 10:30:00', 3, 'FINANCE', '续费-软笔书法班', 1, '2026-11-14 10:30:00', '2026-11-14 10:30:00'),
  (101, 71, 57, 8, 16, 1600.00, 0, 0, 2, 'RCPT-00000101', 2, '2026-11-18 10:30:00', 3, 'FINANCE', '续费-软笔书法班', 1, '2026-11-18 10:30:00', '2026-11-18 10:30:00'),
  (102, 91, 77, 12, 16, 1600.00, 0, 0, 2, 'RCPT-00000102', 2, '2026-11-20 10:30:00', 3, 'FINANCE', '续费-朗诵表演班', 1, '2026-11-20 10:30:00', '2026-11-20 10:30:00'),
  (103, 61, 47,  6, 16, 4800.00, 0, 0, 2, 'RCPT-00000103', 2, '2026-12-01 10:30:00', 3, 'FINANCE', '续费-钢琴考级一对一', 1, '2026-12-01 10:30:00', '2026-12-01 10:30:00'),
  (104, 67, 53,  8, 16, 1600.00, 0, 0, 2, 'RCPT-00000104', 2, '2026-12-03 10:30:00', 3, 'FINANCE', '续费-软笔书法班', 1, '2026-12-03 10:30:00', '2026-12-03 10:30:00'),
  (105, 82, 68, 10, 16, 1920.00, 0, 0, 2, 'RCPT-00000105', 2, '2026-12-05 10:30:00', 3, 'FINANCE', '续费-少儿主持班', 1, '2026-12-05 10:30:00', '2026-12-05 10:30:00'),
  (106, 83, 69, 10, 16, 1920.00, 0, 0, 2, 'RCPT-00000106', 2, '2026-12-06 10:30:00', 3, 'FINANCE', '续费-少儿主持班', 1, '2026-12-06 10:30:00', '2026-12-06 10:30:00'),
  (107, 49, 35,  4, 16, 1280.00, 0, 0, 2, 'RCPT-00000107', 2, '2026-12-08 10:30:00', 3, 'FINANCE', '续费-硬笔书法班', 1, '2026-12-08 10:30:00', '2026-12-08 10:30:00'),
  (108, 53, 39,  5, 20, 2000.00, 0, 0, 2, 'RCPT-00000108', 2, '2026-12-09 10:30:00', 3, 'FINANCE', '续费-少儿水彩画班', 1, '2026-12-09 10:30:00', '2026-12-09 10:30:00'),
  (109, 58, 44,  6, 16, 4800.00, 0, 0, 2, 'RCPT-00000109', 2, '2026-12-10 10:30:00', 3, 'FINANCE', '续费-钢琴考级一对一', 1, '2026-12-10 10:30:00', '2026-12-10 10:30:00');

INSERT INTO lesson_flow
  (account_id, student_id, lesson_id, source_type, source_id, change_amount, change_type,
   before_balance, after_balance, remark, create_time)
VALUES
  (91, 79, NULL, 1, 98, 16, 1, 0, 0, '续费-朗诵表演班', '2026-11-06 10:30:00'),
  (62, 50, NULL, 1, 99, 20, 1, 0, 0, '续费-芭蕾舞基础班', '2026-11-10 10:30:00'),
  (66, 54, NULL, 1, 100, 16, 1, 0, 0, '续费-软笔书法班', '2026-11-14 10:30:00'),
  (69, 57, NULL, 1, 101, 16, 1, 0, 0, '续费-软笔书法班', '2026-11-18 10:30:00'),
  (89, 77, NULL, 1, 102, 16, 1, 0, 0, '续费-朗诵表演班', '2026-11-20 10:30:00'),
  (59, 47, NULL, 1, 103, 16, 1, 0, 0, '续费-钢琴考级一对一', '2026-12-01 10:30:00'),
  (65, 53, NULL, 1, 104, 16, 1, 0, 0, '续费-软笔书法班', '2026-12-03 10:30:00'),
  (80, 68, NULL, 1, 105, 16, 1, 0, 0, '续费-少儿主持班', '2026-12-05 10:30:00'),
  (81, 69, NULL, 1, 106, 16, 1, 0, 0, '续费-少儿主持班', '2026-12-06 10:30:00'),
  (47, 35, NULL, 1, 107, 16, 1, 0, 0, '续费-硬笔书法班', '2026-12-08 10:30:00'),
  (51, 39, NULL, 1, 108, 20, 1, 0, 0, '续费-少儿水彩画班', '2026-12-09 10:30:00'),
  (56, 44, NULL, 1, 109, 16, 1, 0, 0, '续费-钢琴考级一对一', '2026-12-10 10:30:00');

UPDATE lesson_account SET total_lessons = total_lessons + 16, expire_date = '2027-11-06', version = version + 1 WHERE id = 91;
UPDATE lesson_account SET total_lessons = total_lessons + 20, expire_date = '2027-11-10', version = version + 1 WHERE id = 62;
UPDATE lesson_account SET total_lessons = total_lessons + 16, expire_date = '2027-11-14', version = version + 1 WHERE id = 66;
UPDATE lesson_account SET total_lessons = total_lessons + 16, expire_date = '2027-11-18', version = version + 1 WHERE id = 69;
UPDATE lesson_account SET total_lessons = total_lessons + 16, expire_date = '2027-11-20', version = version + 1 WHERE id = 89;
UPDATE lesson_account SET total_lessons = total_lessons + 16, expire_date = '2027-12-01', version = version + 1 WHERE id = 59;
UPDATE lesson_account SET total_lessons = total_lessons + 16, expire_date = '2027-12-03', version = version + 1 WHERE id = 65;
UPDATE lesson_account SET total_lessons = total_lessons + 16, expire_date = '2027-12-05', version = version + 1 WHERE id = 80;
UPDATE lesson_account SET total_lessons = total_lessons + 16, expire_date = '2027-12-06', version = version + 1 WHERE id = 81;
UPDATE lesson_account SET total_lessons = total_lessons + 16, expire_date = '2027-12-08', version = version + 1 WHERE id = 47;
UPDATE lesson_account SET total_lessons = total_lessons + 20, expire_date = '2027-12-09', version = version + 1 WHERE id = 51;
UPDATE lesson_account SET total_lessons = total_lessons + 16, expire_date = '2027-12-10', version = version + 1 WHERE id = 56;

UPDATE lesson_flow f
JOIN (
  SELECT id,
         COALESCE(SUM(change_amount) OVER (PARTITION BY account_id ORDER BY create_time, id
             ROWS BETWEEN UNBOUNDED PRECEDING AND 1 PRECEDING), 0) AS b,
         SUM(change_amount) OVER (PARTITION BY account_id ORDER BY create_time, id) AS a
  FROM lesson_flow WHERE is_deleted = 0
) x ON x.id = f.id
SET f.before_balance = x.b, f.after_balance = x.a;

UPDATE lesson_account a
JOIN (SELECT account_id, SUM(change_amount) s FROM lesson_flow WHERE is_deleted = 0 GROUP BY account_id) f
  ON f.account_id = a.id
SET a.remaining_lessons = f.s
WHERE a.is_deleted = 0 AND f.s >= 0;

COMMIT;
