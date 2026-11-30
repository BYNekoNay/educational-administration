# 艺培通 — 艺术培训机构全流程教务管理平台

> 本科毕业设计项目 | 攀枝花学院 | v1.3.0（交付收口 2026-11-30）

## 项目简介

艺培通是一个面向艺术培训机构的 B/S 架构全流程教务管理平台，覆盖**潜客线索与试听转化→招生报名→缴费（一键续费/电子收据）→排课（含 Excel 批量导入）→考勤→课时扣减→作业批改→请假补课→学员停复课/转班→考级证书→退费→薪资核算→运营统计**的全链路业务闭环。系统包含管理后台（Web）、移动端（H5），支持超级管理员、教务管理员、财务管理员、教师、家长五种角色。

## 技术栈

| 层级 | 技术 |
|------|------|
| 管理后台前端 | Vue 3 + Vite 5 + Pinia + Element Plus + TypeScript |
| 移动端 | uni-app (Vue3+Vite)，页面以原生组件与自研样式为主（**未引入第三方 UI 组件库**） |
| 后端 | Spring Boot 3.2.5 + MyBatis-Plus 3.5.7 |
| 语言 | JDK 17 |
| 数据库 | MySQL 8.0 |
| 构建工具 | Maven 3.9 |
| 认证 | JWT (HS256) |
| 测试 | JUnit 5 + Mockito + Vitest |

## 环境要求

- JDK 17+
- MySQL 8.0+（端口 3306）
- Node.js 18+ / npm 9+
- Maven 3.9+

## 快速启动

### 1. 初始化数据库

```bash
mysql -u root -p < sql/schema.sql
mysql -u root -p < sql/data.sql
```

或者使用一键重置脚本：
```bash
sql/reset-all.ps1
```

- 数据库名：`edu_admin`
- 默认账号：root / 123456
- **结构变更双轨**：新建库用 `sql/schema.sql`；存量/生产库用 Flyway 迁移（`backend/src/main/resources/db/migration`，仅 prod profile 启用）。新增变更时先写迁移脚本、再同步进 schema.sql（详见 `docs/10-数据库规范.md` §1.1）

### 2. 启动后端

```bash
cd backend
mvn clean package -DskipTests
# Windows PowerShell:
$env:JWT_SECRET="demo-secret-key-change-in-prod"
$env:DB_PASSWORD="123456"
java -jar target/eduadmin.jar --server.port=8080
# Linux/macOS:
JWT_SECRET=demo-secret-key-change-in-prod DB_PASSWORD=123456 java -jar target/eduadmin.jar --server.port=8080
```

后端启动在 http://localhost:8080

### 3. 启动管理前端

```bash
cd admin-web
npm install
npm run dev
```

管理端启动在 http://localhost:5173

### 4. 构建移动端 H5

```bash
cd mobile-uniapp
npm install
npm run build:h5
```

> **交付范围说明**：uni-app 具备编译为微信小程序 / App 的能力，但**本次交付与验收仅为 H5 形态**。
> 小程序端受平台硬约束（强制 HTTPS、需已备案域名并加入服务器域名白名单、禁用 localhost），
> 且 `manifest.json` 的 `mp-weixin.appid` 未配置，因此**未纳入本次交付与验证**。
> 相关代码里的请求基址为 `__MP_BASE_URL__` 占位（见 `mobile-uniapp/src/utils/request.js`），
> 如需正式发布小程序，需注入已备案的 HTTPS 后端地址并配置 appid。

产物在 `dist/build/h5-release/`。H5 发布态需配置反向代理（如 nginx）将 `/api` 转发到后端，或通过 Vite 开发代理运行（`npm run dev:h5`）。

## 演示账号

| 角色 | 用户名 | 密码 | 说明 |
|------|--------|------|------|
| 超级管理员 | `admin` | `123456` | 全部权限 |
| 教务管理员 | `edu` | `123456` | 教务管理 |
| 财务管理员 | `finance` | `123456` | 财务管理 |
| 教师 | `teacher1` | `123456` | 考勤/学情 |
| 家长 | `parent1` | `123456` | 报名/缴费/请假 |

> ⚠️ 本系统使用**模拟支付**（payType=2），非真实支付网关接入。该设计适用于毕业演示场景。

## 权限与安全设计

系统采用三层鉴权，页面、按钮与接口逐层收紧：

1. **接口层（权威）**：写接口以 `@RequireRole` 做角色鉴权，`JwtInterceptor` 每次请求用数据库中的实时角色校验（角色变更/禁用立即生效），服务层再按资源归属做行级隔离（家长仅见自己绑定的学员、教师仅见自己课次）；
2. **路由层**：登录后按后端返回的菜单权限码渲染侧栏并校验页面访问，无权限页面不可达；
3. **按钮层**：共享页面与敏感操作按角色/权限码隐藏（看板导出按角色；退费审核、薪资确认/发放/撤销、用户禁用与改密、菜单编辑/删除、报名审核等按 `menu:*` 权限码），属防御性加固，避免"按钮可见但点击报 403"。

配套安全能力：BCrypt 密码存储、登录失败 15 分钟锁定、JWT version 吊销、上传内容（Content-Type + 魔数）校验、Excel 批量导入安全边界（.xlsx 后缀 + ZIP/OOXML 魔数 + ≤5MB + ≤500 行 + 表头强校验）、生产配置启动校验（`ProductionConfigurationValidator`）。

## 数据库

共 **43 张表**，覆盖 9 个业务模块；Flyway 迁移 **V6~V19**（基线 V5，发布门禁 `EXPECTED_SCHEMA_VERSION=19`）：

| 模块 | 核心表 |
|------|--------|
| 用户权限 | user, role, permission, sys_menu, role_permission |
| 潜客招生 | lead_info, lead_follow_up, trial_booking |
| 学员课程 | student, student_status_log, parent_student, course, class_group, class_student, enrollment |
| 排课调课 | classroom, room_booking, period, schedule_lesson, schedule_adjust_request, schedule_lock |
| 考勤学情 | attendance, leave_request, makeup_lesson, homework, homework_submission, learning_record |
| 课时流水 | lesson_account, lesson_flow |
| 财务薪资 | payment_record, refund_record, teacher_course, salary_rule, teacher_salary, salary_adjustment |
| 考级通知 | exam_level, exam_signup, notice, notification |
| 运营管理 | statistics_snapshot, student_risk_followup, operation_log, organization |

> ⚠️ 结构变更双轨制：`sql/schema.sql` 与 Flyway 迁移、集成测试 `schema-h2.sql`、发布门禁 `EXPECTED_SCHEMA_VERSION` 四处必须同步，详见 `docs/10-数据库规范.md`。

## 测试

### 后端测试

```bash
cd backend
mvn test
```

- 测试框架：JUnit 5 + Mockito + AssertJ
- 测试数量：**638 个**，0 失败。构成：单元测试（含 Excel 批量导入 9 例、潜客线索与试听 17 例、学员停复课/转班/补课 18 例、家长续费与电子收据 11 例、作业提交批改/证书 44 例等）+ 20 个 H2 真实数据库集成测试（报名缴费链路、考勤扣课时、退费回冲与唯一约束、智能排课、课时人工调整幂等、家长自助绑定）
- Service 层覆盖率：100%（核心业务 Service 均有专属测试）

### 前端测试（管理后台）

```bash
cd admin-web
npx vitest --run
```

- 测试框架：Vitest + @vue/test-utils
- 测试数量：26 文件 124 测试，0 失败

### 移动端测试（mobile-uniapp）

```bash
cd mobile-uniapp
npx vitest run
```

- 测试框架：Vitest
- 测试数量：5 文件 33 测试（报名快照决策逻辑 + 课表摘要/请假状态/未读角标纯函数），0 失败

### 验收测试

```bash
bash scripts/acceptance_test.sh
```

五角色验收矩阵 38/38 通过（32 个授权端点 + 6 个越权拒绝，明细见 `docs/acceptance-matrix-2026-07-19.md`）。

详见 `docs/acceptance-matrix-2026-07-19.md` 和 `docs/ui-test-report-final-2026-09-10.md`（69 条浏览器自动化验收用例）。历史分层测试报告见 `docs/archive/test-reports/`。

## 项目结构

```
educational-administration/
├── admin-web/          # 管理后台前端 (Vue3+Vite)
│   ├── src/views/      # 页面组件
│   ├── src/api/        # API 封装
│   ├── src/stores/     # Pinia 状态管理
│   └── src/__tests__/  # Vitest 测试
├── backend/            # Spring Boot 后端
│   └── src/main/java/com/pzhu/eduadmin/
│       ├── modules/    # 业务模块 (auth/course/enrollment/schedule/...)
│       ├── security/   # JWT 鉴权 + 拦截器
│       └── common/     # 通用工具
├── mobile-uniapp/      # uni-app 移动端
│   └── src/pages/
│       ├── parent/     # 家长端页面
│       └── teacher/    # 教师端页面
├── scripts/            # 辅助脚本（验收 / 端到端冒烟）
│   ├── acceptance_test.sh   # 五角色权限验收
│   └── test_*.py            # 接口与前端冒烟脚本
├── sql/                # 数据库脚本
│   ├── schema.sql      # DDL 建表
│   ├── data.sql        # 演示数据
│   └── reset.sql       # 一键重置
└── docs/               # 毕业设计文档
    ├── 00-17 毕业设计系列文档
    ├── thesis/         # 毕业论文（md + docx）
    ├── paper/          # 课程设计报告 + Mermaid 配图
    ├── defence/        # 答辩材料（讲稿/演示动线/问答预案）
    ├── screenshots/    # 界面截图
    ├── archive/        # 保留的必要历史审计与测试佐证
    ├── acceptance-matrix-2026-07-19.md
    └── ui-test-report-final-2026-09-10.md
```

## 交付版本

- **版本号**：v1.3.0（交付收口 2026-11-30）
- **环境**：JDK 17 | MySQL 8.0 | Node.js 22 | Maven 3.9
- **测试统计**：后端 **638** 通过 | 管理端 124 通过 | 移动端 33 通过
- **生产化能力**（v1.1.0 新增）：Flyway 版本化迁移（V6/V7）、加密备份/恢复/演练、发布门禁 + 镜像回退、业务可观测性（actuator/Prometheus/关联 ID/JSON 日志）、H5 报名决策快照（If-Match 一致性）、上传内容校验（Content-Type + 魔数）、CI 测试门禁 + 登录冒烟、生产配置启动校验
- **v1.2.0 新增**：Flyway V8（流失预警跟进表）、排课可视化拖拽快速调课（原生 DnD + CAS 防并发覆盖）、流失预警五因子引擎 + 学员级待办清单（跟进闭环/Excel 导出）、SSE 长连加固（心跳/nginx 流式）+ 通知外发通道抽象、运营看板按角色隔离
- **v1.3.0 新增**（移动端补齐）：教师端学员请假审批（本班待审列表 → 通过/驳回+备注，教务兜底不变）、课表主 Tab 真实化（今日+未来 7 天紧凑摘要，家长/教师角色自适应）、教师课表富信息（课程/班级/教室名/时间/状态，按日分组+今日高亮）、消息未读角标（tabBar 红点 + 未读 N 条）、家长学情上下文（考勤行展示"班级 日期 时间"替代裸课次 ID）；后端 `/api/teacher/lessons` 补 classroomName 回填
- **2026-11-20 教师管理改造**：教务可访问教师管理（此前 `UserController` 整类仅超管、菜单白名单亦无该入口），新增教师列表/详情/换任课教师/办理离职、教师端「我的课酬」、首次登录强制改密（`JwtInterceptor` 白名单 4 条，非白名单返回 403 + `message=NEED_CHANGE_PASSWORD`）、管理员重置密码后全员下线并通知本人；数据库 0 新表、新增 7 列 + 1 索引，Flyway 至 V10。详见 `docs/19-教师管理改造方案.md`
- **2026-11-25 需求补登与功能补齐**：①补 11 条「已实现未登记」的功能需求（FR-P-09~12 请假申请/账号注册/自助绑定/多子女切换、FR-T-09~10 请假审批/家长联系方式、FR-E-12~13 请假审核/节次管理、FR-F-08、FR-S-10~11 流失预警/缴费率），SRS 功能需求由 49 条增至 **60 条**；②新增课时人工调整 `POST /api/finance/lesson-accounts/{id}/adjust`（`source_type=5`、`biz_no` 唯一键幂等、扣超余额 409 不截断、剩余与总课时同步变更）；③新增家长自助绑定 `POST /api/parent/bind-student`（学员姓名 + 报名电话双校验、限流 10 次/分钟、复用管理端绑定校验）；数据库新增 1 列 + 1 唯一索引，Flyway 至 **V11**，后端 532 / 管理端 124 / 移动端 33 用例
- **2026-11-30 交付收口批次**（Flyway V12~V19，数据库 37 → **43 表**）：
  - **统一待办工作台 + 全链路事件通知**：`/api/admin/dashboard/todos` 按角色聚合报名/请假/调课/退费/风险/待确认试听六类待办；通知体系覆盖报名、调课、退费、请假、作业批改、证书颁发、续费、学籍异动、补课安排、试听确认全链路（dedupe_key 幂等防重复投递）
  - **作业双向闭环**（V16）：家长 H5 提交/修改作业（附件上传）→ 教师批改评分评语 → 家长收通知；教师批改进度看板
  - **考级电子证书三端闭环**（V16）：管理端颁发/换证（仅已考试可发，状态机收紧禁普通编辑直置已发证）、家长 H5 查成绩与证书文件下载（三重归属校验）
  - **家长一键续费 + 电子收据**（V17）：H5 课时账户页快捷档位续费（后端独立计价、同事务入账+流水+通知）；`payment_record` 增收据编号（RCPT-8 位流水唯一，历史回填）；家长/管理端结构化电子收据（机构抬头、明细、作废状态、打印）
  - **学员停复课/转班/请假补课**（V18）：停课禁误扣课时、复课有效期自动顺延、同课程转班（容量/冲突/异动日志）、异动记录家长端可见；已批准请假可插班补课（防重复预约 DB 约束 + 复用排课冲突检测）
  - **潜客线索与试听转化漏斗**（V19）：线索跟进自动推进、一键转正（CAS 防重复转正）、试听预约全状态机（确认/签到/爽约/取消）、家长 H5 自助预约试听、看板招生转化漏斗（预约率/到店率/转化率/渠道分布）
  - **Excel 批量导入**：学员/排课标准模板下载 + 批量导入（.xlsx 魔数校验、≤5MB、≤500 行、表头校验、逐行校验跳过带行号原因；排课复用冲突检测）；后端 +9 用例
- **已知限制**：模拟支付/模拟短信（非真实网关与短信服务），移动端以 H5 形态交付（微信小程序/App 为规划中能力，未纳入本次交付验证），JWT 密钥必须通过 `JWT_SECRET` 环境变量外部注入（`application.yml` 中的开发默认值仅供本地使用，生产由 `ProductionConfigurationValidator` 启动校验拒绝弱配置），Redis 用于分布式缓存与登录失败计数（Redis 不可用时两者均自动降级，缓存回落真实查询、失败计数回落进程内），生产 DB 密码/JWT/CORS 由 `ProductionConfigurationValidator` 启动校验

## 许可证

本项目仅用于毕业设计学术目的。
