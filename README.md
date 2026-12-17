# 艺培通 — 艺术培训机构全流程教务管理平台

> 本科毕业设计项目 | 攀枝花学院 | v1.3.0（交付收口 2026-11-30，稳定性收口 2026-12-16 V43）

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
- **结构变更双轨**：新建库用 `sql/schema.sql`；存量/生产库用 Flyway 迁移（`backend/src/main/resources/db/migration`，仅 prod profile 启用）。新增变更时先写迁移脚本、再同步进 schema.sql（详见 `docs/开发文档/数据库设计.md` §1.1）

### 2. 启动后端

```bash
cd backend
mvn clean package -DskipTests
# Windows PowerShell:
$env:JWT_SECRET="demo-secret-key-change-in-prod-2026"
$env:DB_PASSWORD="123456"
java -jar target/eduadmin.jar --server.port=8080
# Linux/macOS:
JWT_SECRET=demo-secret-key-change-in-prod-2026 DB_PASSWORD=123456 java -jar target/eduadmin.jar --server.port=8080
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

共 **57 张表**，覆盖 9 个业务模块；Flyway 迁移 **V6~V42**（基线 V5，发布门禁 `EXPECTED_SCHEMA_VERSION` 由迁移目录自动解析，当前为 42）：

| 模块 | 核心表 |
|------|--------|
| 用户权限 | user, role, permission, sys_menu, role_permission |
| 潜客招生 | lead_info, lead_follow_up, trial_booking |
| 学员课程 | student, student_status_log, parent_student, course, class_group, class_student, enrollment, enrollment_contract |
| 排课调课 | classroom, room_booking, period, schedule_lesson, schedule_adjust_request, teacher_leave, schedule_lock |
| 考勤学情 | attendance, leave_request, makeup_lesson, homework, homework_submission, learning_record, class_moment, student_growth_report |
| 课时流水 | lesson_account, lesson_flow |
| 财务薪资 | payment_record, refund_record, teacher_course, salary_rule, teacher_salary, salary_adjustment, course_package, promotion, promotion_redemption |
| 考级通知 | exam_level, exam_signup, notice, notification |
| 运营管理 | statistics_snapshot（已废弃，仅留表结构）, student_risk_followup, student_risk_followup_log, operation_log, organization, sys_config, file_asset |

> ⚠️ 结构变更双轨制：`sql/schema.sql` 与 Flyway 迁移、集成测试 `schema-h2.sql`、发布门禁 `EXPECTED_SCHEMA_VERSION` 四处必须同步，详见 `docs/开发文档/数据库设计.md`。

## 测试

### 后端测试

```bash
cd backend
mvn test
```

- 测试框架：JUnit 5 + Mockito + AssertJ
- 测试数量：**989 个**，0 失败。构成：单元测试（含 Excel 批量导入 9 例、潜客线索与试听 17 例、学员停复课/转班/补课 18 例、家长续费与电子收据 12 例、作业提交批改/证书 44 例、教师请假与批量代课 14 例、统一计价与优惠核销 21 例、财务对账/账龄/续费转化/流式导出 11 例、系统参数/登录审计/日志对象反查 9 例等）+ 20 个 H2 真实数据库集成测试（报名缴费链路、考勤扣课时、退费回冲与唯一约束、智能排课、课时人工调整幂等、家长自助绑定）
- Service 层覆盖率：100%（核心业务 Service 均有专属测试）

### 前端测试（管理后台）

```bash
cd admin-web
npx vitest --run
```

- 测试框架：Vitest + @vue/test-utils
- 测试数量：29 文件 138 测试，0 失败

### 移动端测试（mobile-uniapp）

```bash
cd mobile-uniapp
npx vitest run
```

- 测试框架：Vitest
- 测试数量：7 文件 40 测试（报名快照决策逻辑 + 课表摘要/请假状态/未读角标/图片批次/日期解析纯函数），0 失败

### 验收测试

```bash
bash deploy/acceptance_test.sh http://localhost:8080
```

五角色验收矩阵 38/38 通过（32 个授权端点 + 6 个越权拒绝）。

线上闭环验证与逻辑漏洞修复记录见 `docs/开发文档/线上验证记录-V42-20261216.md`、`docs/开发文档/修复记录-20261215.md` 与 `docs/开发文档/代码审计问题清单-增量-20261215.md`。历史接口与部署说明见 `docs/开发文档/接口文档.md`、`docs/开发文档/部署与运维.md`。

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
├── scripts/            # 本地辅助脚本（接口 / 前端冒烟）
│   └── test_*.py
├── deploy/             # 部署与验收（含生产只读验收门禁 acceptance_test.sh）
├── sql/                # 数据库脚本
│   ├── schema.sql      # DDL 建表
│   ├── data.sql        # 演示数据
│   └── reset.sql       # 一键重置
└── docs/               # 毕业设计文档
    └── 开发文档/        # 项目说明与架构、功能说明书、接口文档、数据库设计、部署与运维、审计与修复记录、线上验证记录
```

## 交付版本

- **版本号**：v1.3.0（交付收口 2026-11-30，稳定性收口 2026-12-16 V43）
- **环境**：JDK 17 | MySQL 8.0 | Node.js 22 | Maven 3.9
- **测试统计**：后端 **989** 通过 | 管理端 **138** 通过 | 移动端 40 通过
- **2026-12-16 稳定性收口（V43，数据表 57 张、Flyway 至 V42）**：后端补齐鉴权查询 `username` 修复审计操作人为 null、作业附件提交/下载双向归属校验（防 IDOR）、考勤写操作清理看板与风险缓存、报名超时失效同步终止待签署合同、定时任务线程池与定时公告进程内去重、系统参数缓存读写同锁；管理端改密后完整退出与路由守卫收紧、SSE 连接代际防竞态、401 跳转单飞锁、统一 `showError` 消除双重报错弹窗；移动端统一 `clearSession()` 防切号串数据、全局路由拦截未登录与家长/教师跨端页面、清理防抖定时器与 `blob:` URL 泄漏
- **生产化能力**（v1.1.0 新增）：Flyway 版本化迁移（V6/V7）、加密备份/恢复/演练、发布门禁 + 镜像回退、业务可观测性（actuator/Prometheus/关联 ID/JSON 日志）、H5 报名决策快照（If-Match 一致性）、上传内容校验（Content-Type + 魔数）、CI 测试门禁 + 登录冒烟、生产配置启动校验
- **v1.2.0 新增**：Flyway V8（流失预警跟进表）、排课可视化拖拽快速调课（原生 DnD + CAS 防并发覆盖）、流失预警五因子引擎 + 学员级待办清单（跟进闭环/Excel 导出）、SSE 长连加固（心跳/nginx 流式）+ 通知外发通道抽象、运营看板按角色隔离
- **v1.3.0 新增**（移动端补齐）：教师端学员请假审批（本班待审列表 → 通过/驳回+备注，教务兜底不变）、课表主 Tab 真实化（今日+未来 7 天紧凑摘要，家长/教师角色自适应）、教师课表富信息（课程/班级/教室名/时间/状态，按日分组+今日高亮）、消息未读角标（tabBar 红点 + 未读 N 条）、家长学情上下文（考勤行展示"班级 日期 时间"替代裸课次 ID）；后端 `/api/teacher/lessons` 补 classroomName 回填
- **2026-11-20 教师管理改造**：教务可访问教师管理（此前 `UserController` 整类仅超管、菜单白名单亦无该入口），新增教师列表/详情/换任课教师/办理离职、教师端「我的课酬」、首次登录强制改密（`JwtInterceptor` 白名单 4 条，非白名单返回 403 + `message=NEED_CHANGE_PASSWORD`）、管理员重置密码后全员下线并通知本人；数据库 0 新表、新增 7 列 + 1 索引，Flyway 至 V10。详见 `docs/开发文档/功能说明书.md`（教师管理章节）与 `docs/开发文档/数据库设计.md`
- **2026-11-25 需求补登与功能补齐**：①补 11 条「已实现未登记」的功能需求（FR-P-09~12 请假申请/账号注册/自助绑定/多子女切换、FR-T-09~10 请假审批/家长联系方式、FR-E-12~13 请假审核/节次管理、FR-F-08、FR-S-10~11 流失预警/缴费率），SRS 功能需求由 49 条增至 **60 条**；②新增课时人工调整 `POST /api/finance/lesson-accounts/{id}/adjust`（`source_type=5`、`biz_no` 唯一键幂等、扣超余额 409 不截断、剩余与总课时同步变更）；③新增家长自助绑定 `POST /api/parent/bind-student`（学员姓名 + 报名电话双校验、限流 10 次/分钟、复用管理端绑定校验）；数据库新增 1 列 + 1 唯一索引，Flyway 至 **V11**，后端 532 / 管理端 124 / 移动端 33 用例
- **2026-11-30 交付收口批次**（Flyway V12~V19，数据库 37 → **43 表**）：
  - **统一待办工作台 + 全链路事件通知**：`/api/admin/dashboard/todos` 按角色聚合报名/请假/调课/退费/风险/待确认试听六类待办；通知体系覆盖报名、调课、退费、请假、作业批改、证书颁发、续费、学籍异动、补课安排、试听确认全链路（dedupe_key 幂等防重复投递）
  - **作业双向闭环**（V16）：家长 H5 提交/修改作业（附件上传）→ 教师批改评分评语 → 家长收通知；教师批改进度看板
  - **考级电子证书三端闭环**（V16）：管理端颁发/换证（仅已考试可发，状态机收紧禁普通编辑直置已发证）、家长 H5 查成绩与证书文件下载（三重归属校验）
  - **家长一键续费 + 电子收据**（V17）：H5 课时账户页快捷档位续费（后端独立计价、同事务入账+流水+通知）；`payment_record` 增收据编号（RCPT-8 位流水唯一，历史回填）；家长/管理端结构化电子收据（机构抬头、明细、作废状态、打印）
  - **学员停复课/转班/请假补课**（V18）：停课禁误扣课时、复课有效期自动顺延、同课程转班（容量/冲突/异动日志）、异动记录家长端可见；已批准请假可插班补课（防重复预约 DB 约束 + 复用排课冲突检测）
  - **潜客线索与试听转化漏斗**（V19）：线索跟进自动推进、一键转正（CAS 防重复转正）、试听预约全状态机（确认/签到/爽约/取消）、家长 H5 自助预约试听、看板招生转化漏斗（预约率/到店率/转化率/渠道分布）
  - **Excel 批量导入**：学员/排课标准模板下载 + 批量导入（.xlsx 魔数校验、≤5MB、≤500 行、表头校验、逐行校验跳过带行号原因；排课复用冲突检测）；后端 +9 用例
- **2026-11-30 安全与权限底座（V20，数据库 43 → 44 表）**：
  - **文件归属防越权**（E2）：新增 `file_asset`（上传登记 owner，作业提交/考级证书/作业布置回填 biz_type+biz_id）；`GET /api/files/{name}` 由"仅校验登录"收紧为行级鉴权（管理员/上传人/任课教师/绑定家长可读），历史无归属文件仅管理端可读并记 WARN，越权返回**真实 HTTP 403**（不走 `BusinessException`，避免被统一包装成 HTTP 200）；家长历史作业附件改走专用端点 `/api/parent/students/{sid}/homework-submissions/{sid}/attachments/{index}`（绑定+归属+下标+文件名白名单四重校验）
  - **接口权限码**（E1）：新增 `@RequirePermission`（方法/类级，与 `@RequireRole` 取交集，SUPER_ADMIN 放行），拦截器按需校验角色权限码并写真实 403；角色权限接入进程内缓存、`updateRolePermissions` 变更即失效；覆盖财务写、系统管理写、导出直链与教务各模块写接口，家长/教师/通知/认证/文件接口不加码避免跨角色误伤
  - **两端文件组件**：管理端 `UploadFile` 预览改走 `openProtectedFile`（带 Bearer），移动端 `downloadProtectedFile` 拦截非 200/JSON 响应、`uploadFile` 业务错误标记 `_handled`，杜绝 401 与静默裂图
- **2026-11-30 课堂瞬间 + 阶段成长报告（V21，数据库 44 → 46 表）**：
  - **课堂瞬间**：教师按班级/课次发布图文动态（最多 9 图，`client_token` 唯一键防连点重复发布），图片回填 `file_asset(CLASS_MOMENT)` 归属；同班在读学员家长与任课教师可读、隐藏后家长不可读；发布后事务提交再按班级家长发送站内通知（dedupe 幂等）
  - **阶段成长报告**：按「学员 + 周期类型 + 周期开始日」唯一（`uk_student_period`），统计出勤率/实消课时/考级证书/学情标签/作业；作业 score 三分类（纯数字均值+趋势、等级折算、文字仅分布），明确输出 `numericCount/gradeCount/otherCount/ungradedCount`；重算走 CAS 且绝不覆盖教师总评，已发布报告重算回退草稿；发布后按 reportId+version 去重通知家长
  - **软删唯一键复用**：生成前先查含 `is_deleted=1` 的历史行并恢复，无历史行才 insert，`DuplicateKeyException` 兜底
  - **三端页面**：教师端课堂瞬间/成长报告、家长端课堂瞬间（三列 220rpx 九宫格 + `mapWithLimit(3)` 限流 + `revokeObjectURL` 释放）/成长报告，管理端学员 360° 详情新增成长报告只读 Tab
- **2026-11-30 教师请假与批量代课改派（V22，数据库 46 → 47 表）**：
  - **教师请假**（`teacher_leave`，独立于学员请假 `leave_request`）：教师提交请假时快照受影响待上课次；教务审批时**实时重查**请假时段内 `status=1` 课次（不信任快照），逐节返回三级候选代课教师池（精确课程 → 同学科 → 兜底，标注"非该课程专长，请谨慎指定"并提示时段冲突）
  - **共享代课执行器**：单节课指定代课教师与教师请假批量代课复用同一链路（原课次 CAS 1→4 → 生成 `source_lesson_id` 非空的新课次 → 冲突检测 → 考勤回冲），自动接入薪资代课计薪与教师代课统计；补齐调课审批不清缓存的历史缺口（dashboard/riskWarnings/riskSummary），事务提交后按 dedupe_key 通知家长「课程教师变更」
  - **批量改派三段式结果**：逐节独立事务，部分成功/已有待审调课/冲突时返回 HTTP 200 + `{resolvedCount, skippedCount, failedCount, details}`，请假单按实时进度置「全部已安排」(2) 或「部分已安排」(4) 并支持继续补派，严禁用 409 吞掉已落库统计
  - **三端入口**：管理端「教师请假」列表/审批弹窗（读 `query.status` 直达、三级候选标签、三段式结果、补派入口）与看板「待审教师请假」待办；排课页/大课表对已被代课替换的旧课次弱化/折叠并标注「代课」；移动端教师「教师请假」页（提交/撤销/受影响课次与安排进度）
- **2026-11-30 阶梯课时包 + 优惠券 + 统一计价引擎（V23，数据库 47 → 50 表）**：
  - **统一计价引擎**：`PricingService.quote(courseId, packageId, promotionCode, lessons, studentId)` 为唯一算价入口（BigDecimal，单价中间值 4 位 / 金额 2 位），支持线性课时、阶梯课时包（购买课时 + 固定赠课）、满减/折扣/活动赠课券，套餐与券可叠加；新增 `POST /api/finance/pricing/preview`（家长预览强制 parent_student 绑定）
  - **财务四条铁律**：`payment_record.amount` 恒为实付、`lesson_count` 恒为授予总课时（购买 + 套餐赠课 + 活动赠课）、`bonus_lessons` 仅作审计快照、退费仍只引用 `sumByEnrollmentId / sumLessonCountByEnrollmentId`，按折后实收计算绝不多退
  - **防超发/防双扣**：优惠核销事务内 `SELECT ... FOR UPDATE` 锁券行 + 每生有效核销复核 + 条件更新占用配额（affected=0 → 409）+ 写 `promotion_redemption`；新增 `biz_no` 唯一键幂等（双击直接返回原缴费）、`payment_record.version` 与课时账户 `version = version + 1` CAS 替代秒级 `update_time`；套餐/券下单时若前端金额与引擎不一致直接 409
  - **退费与收据**：退费审核通过自动撤销该笔缴费的优惠核销（默认不退配额，`quota_return_on_refund=1` 且课时完全未消耗才回退 used_count）；电子收据新增原价/优惠合计/赠课/套餐名/券名，单价保持“实付 ÷ 授予总课时”
  - **三端页面**：管理端「套餐与优惠」双 Tab（课时包/优惠券 CRUD + 启停）、收费弹窗课时包/优惠码/实时计价预览与优惠明细收据、退费审核弹窗展示报名加权实收单价与已享优惠；家长 H5 续费弹窗课时包卡片 + 优惠码 + 服务端实时预览（移除前端浮点自算，支付生成 bizNo），收据展示购买/赠送课时与完整优惠明细
- **2026-11-30 财务对账 + 续费转化 + N+1 顺修（V24，数据库保持 50 表）**：
  - **收付实现制对账基准**：`refund_record.audit_time` 记录退费审核时间（历史已审记录用 update_time 回填），看板月度营收与日结/月结对账单统一按 `audit_time` 归属期间（空值回退 update_time/create_time），跨月退费不再错配月份
  - **财务对账接口**：`GET /api/finance/reports/reconciliation`（日结/月结、跨度 ≤31 天，输出实收/优惠/实退/净收/笔数/核销券/撤销券、支付方式占比与按日明细）；`GET /api/finance/reports/receivable-aging`（严格仅 `enrollment.status=2`，按等待时长分段统计待收人数与预估应收）；`GET /api/finance/reports/renewal-conversion`（LESSON_EXPIRY 提醒后 N 天内同课程续费转化率与实收）
  - **防 OOM 月度导出**：`GET /api/export/reconciliation` 复用一次性下载票据直链，`SXSSFWorkbook` + 临时文件 + `Content-Length` 流式回写，先 count 超 50,000 行直接 400，finally 删除临时文件（不二次拷贝到内存）
  - **N+1 顺修**：学情批量写入改为一次 IN 查询已存在记录 + 自定义批量 INSERT（15 人班由 30 次往返降为 2 次），并发撞键逐条兜底
  - **管理端**：新增「财务对账」页（日结/月结切换、核心指标卡、支付方式/按日明细、应收账龄与续费转化 Tab、月度对账单直链导出）；`notification` 增加 `(type, related_id, create_time)` 复合索引支撑续费转化查询
- **2026-11-30 Phase A 断层收口（V25，数据库保持 50 表）**：
  - **教室预约**：新增取消预约与状态/日期筛选，取消后释放时段；**排课时段引用保护**（被课次引用的时段禁止删除/改期）
  - **教师公告与通知**：教师可发布班级公告；通知中心新增「全部已读」；调课审核写入 `ADJUST_AUDIT` 通知类型；H5 通知支持点击直达对应业务页
  - **教师插班补课**：教师端独立补课签到（`completed_by` 记录执行人），补课完成写 `MAKEUP_COMPLETED` 通知并防重复签到
- **2026-11-30 教学成果中心 + 潜客回访待办 + 风险跟进流水（V26，数据库 50 → 51 表）**：
  - **教学成果中心**（`TeachingHub`）：按班级/周期聚合课堂瞬间、成长报告、作业批改与考级成果，管理端「教学成果中心」页与教师端投稿入口打通
  - **潜客到期回访待办**：`lead_info.next_follow_time` 到期自动进入待办工作台，支持一键回访登记并自动推进线索阶段
  - **风险跟进流水**（`student_risk_followup_log`）：每次跟进记录归因、动作与结果，形成学员风险完整时间线；管理端风险面板新增归因与历史抽屉
- **2026-11-30 系统业务参数可配 + 登录与全业务审计 + 操作日志对象反查（V27，数据库 51 → 52 表）**：
  - **系统业务参数**（`sys_config`）：报名留位 24h、课时账户默认 1 年、低课时阈值 3 节、到期提醒 7 天、上课提醒 120/30 分钟共 6 项参数在线可配（`GET /api/admin/configs`、`PUT /api/admin/configs/{key}`，仅超管可改），后端以 `ConcurrentHashMap` 缓存并精确刷新，5 处业务硬编码全部改为读配置且默认值保持一致
  - **登录与全业务审计**：`operation_log` 新增 `operator_name` 快照与 `idx_target(target_type,target_id)`；登录成功/失败均落审计（失败记录尝试账号且 `operatorId=0`，异常原样重抛）；补齐线索转正、试听确认/签到、考级发证、成长报告发布等写操作日志盲区
  - **操作日志对象反查**：`GET /api/admin/statistics/operation-logs` 支持 `targetType` + `targetId` 过滤，按业务对象回看完整时间线并优先展示操作人快照；管理端「操作日志」新增业务对象筛选与列展示，「机构配置」升级为「机构信息 / 系统业务参数」双 Tab
- **已知限制**：模拟支付/模拟短信（非真实网关与短信服务），移动端以 H5 形态交付（微信小程序/App 为规划中能力，未纳入本次交付验证），JWT 密钥必须通过 `JWT_SECRET` 环境变量外部注入（`application.yml` 中的开发默认值仅供本地使用，生产由 `ProductionConfigurationValidator` 启动校验拒绝弱配置），Redis 用于分布式缓存与登录失败计数（Redis 不可用时两者均自动降级，缓存回落真实查询、失败计数回落进程内），生产 DB 密码/JWT/CORS 由 `ProductionConfigurationValidator` 启动校验

## 许可证

本项目仅用于毕业设计学术目的。
