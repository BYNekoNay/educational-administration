# 数据库初始化脚本

供本地开发、联调与答辩演示环境使用；生产/已有库的结构变更统一由后端 Flyway 迁移（`backend/src/main/resources/db/migration/`）管理。

## 文件说明

| 文件 | 说明 |
|---|---|
| `reset.sql` | 仅执行 `DROP DATABASE` + `CREATE DATABASE edu_admin`，**不包含**建表与数据（避免与脚本重复执行） |
| `schema.sql` | 全新建库 DDL；当前 **57 张表**，与 Flyway V6~V43 累计结果对齐 |
| `data.sql` | 演示数据（23 个账号、课程/班级/学员/排课/考勤等，密码统一 `123456`） |
| `reset-all.ps1` | Windows PowerShell 一键重置：依次执行 `reset.sql` → `schema.sql` → `data.sql` |
| `migrate_v40_unique_indexes.sql` | V40 考级报名/证书编号唯一索引（存量库幂等） |
| `migrate_v41_batch_i.sql` / `migrate_v41_refund_batch_ef.sql` | V41 批次 DDL 与存量收敛（与 Flyway V41 对应） |
| `migrate_v42_batch_j.sql` | V42 考级成绩补录参数（与 Flyway V42 对应） |
| `migrate_v43_converge_v41_stock.sql` | V43 存量数据收敛（与 Flyway V43 对应，幂等可重复执行） |
| `verify_high_value_invariants.sql` | 高价值业务不变量校验（发布门禁 `deploy/scripts/release-production.sh` 与 `.github/workflows/deploy.yml` 直接引用，不可删除） |

## 使用方式

### Windows 一键重置（推荐）

```powershell
.\sql\reset-all.ps1
```

### 手动分步（MySQL 8）

```bash
mysql -uroot -p123456 < sql/reset.sql
mysql -uroot -p123456 -D edu_admin < sql/schema.sql
mysql -uroot -p123456 -D edu_admin < sql/data.sql
```

> 说明：`reset.sql`、`schema.sql`、`data.sql` 仅用于**全新库/演示库**初始化；已有数据库不要执行 `reset.sql`，应通过应用 prod profile 的 Flyway 自动迁移。`migrate_v*.sql` 是 Flyway 迁移的人工镜像，仅在无法启动应用时按版本顺序手工补齐（宿主机线上跑 dev profile、`spring.flyway.enabled=false`，这批脚本就是线上实际的升库路径，因此保留）。

## 初始化账号（密码均为 `123456`，BCrypt 存储）

| 角色 | 用户名 | 说明 |
|---|---|---|
| 超级管理员 | admin | 权限、配置、全局看板 |
| 普通管理员（只读） | readonly | 全站只读（`ADMIN`，仅查看，写操作后端统一拒绝） |
| 教务管理员 | edu | 课程、班级、排课、学员 |
| 财务管理员 | finance | 收费、退费、薪资 |
| 授课教师 | teacher1 ~ teacher6 | 授课教师与课酬 |
| 学员家长 | parent1 ~ parent7 | 绑定学员、报名、缴费、请假等 |

## 与代码的一致性

- `schema.sql` 已包含 `attendance_pending`、`enrollment_contract.refund_record_id`、`refund_record.withdraw_snapshot`、排课模板、课后评价、课表分享等全部增量结构。
- 状态枚举（报名 7 种、退费 4 种、家长请假 4/5、调课 4 已失效、考级证书证书状态等）与实体/服务层一致。
- `reset.sql` 不再 `SOURCE schema.sql/data.sql`，只负责删库建库，由 `reset-all.ps1` 或人工分步执行后续脚本。
- Flyway 当前最新版本 **V43**（V6~V43 共 38 个脚本）。

## 更新记录

- 2026-07-17：`user` 表新增 `version` 列；重置脚本改为分步执行。
- 2026-12-10：历史 `migrate_*.sql` 清理；明确 `schema.sql` / `data.sql` / `reset.sql` 仅用于全新库。
- 2026-12-17：`reset.sql` 移除重复 SOURCE；新增 V43 存量收敛脚本；更新账号清单（含只读管理员）与 57 张表说明。
- 2026-12-17（清理）：删除 `sql/archive/`（5 个废弃迁移）、`sql/demo-2026-10-revenue.sql`（内容已并入 `data.sql` 第 20 段）、`sql/patch_renewals_20261211.sql`（一次性演示补丁）与 `deploy/sql/round6/`（第六轮一次性补丁）；演示营收数据仍由 `data.sql` 提供，reset 后自动具备。