# 日志级别与生产 Profile 切换方案

## 1. 当前状态（dev profile）

线上 ECS 仍以 `SPRING_PROFILES_ACTIVE=dev` 运行。此前 `application.yml` 将
`com.pzhu.eduadmin` 设为 DEBUG，MyBatis 会打印 SQL 与参数明文（手机号、备注等敏感信息
会进入 journal）。当前已调整为：

- `com.pzhu.eduadmin: info`
- `org.mybatis: warn` / `org.apache.ibatis: warn`

排查问题时可临时设置环境变量 `LOGGING_LEVEL_COM_PZHU_EDUADMIN=debug` 并重启服务，
用完立即撤销，避免敏感参数长期落盘。

## 2. 为什么不直接切 prod

`application-prod.yml` 带有更严格的生产约束，直接切换会触发启动失败或行为变化：

- 数据库强密码/连接参数校验；
- `JWT_SECRET` 必须显式提供且满足强度，禁止使用 dev 默认值；
- CORS 白名单必须显式配置，不能再使用通配；
- Flyway 迁移校验开启，需先确认所有迁移（含 V30/V31 数据修复）已按顺序应用；
- 健康检查、日志与错误响应细节更严格。

未经准备直接切 prod，可能导致服务无法启动或接口不可用。

## 3. 后续切换步骤（待业务/运维窗口）

1. **准备环境变量**（`/etc/eduadmin/eduadmin.env`）：
   - `SPRING_PROFILES_ACTIVE=prod`
   - `JWT_SECRET=<32 位以上随机值>`（不要复用 dev 默认值）
   - `SPRING_DATASOURCE_URL/USERNAME/PASSWORD` 使用生产账号与强密码
   - `APP_CORS_ALLOWED_ORIGINS=https://实际域名`
2. **确认迁移**：核对 `flyway_schema_history` 或手工应用记录，确保 V1–V31 全部
   已应用到生产库；V30/V31 为幂等数据修复，可重复执行但需先备份。
3. **备份**：按 `deploy/BACKUP_AND_RESTORE.md` 的宿主机流程执行数据库与上传目录备份。
4. **灰度验证**：先以 prod profile 启动一台/一个端口，验证登录、看板、缴费、排课、
   对账导出与通知；确认无 Flyway 校验、JWT、CORS 报错后再切换流量。
5. **回滚**：保留旧 jar 与环境文件备份，异常时恢复 `SPRING_PROFILES_ACTIVE=dev`
   并重启；数据库结构变更需按迁移回滚预案处理。

## 4. 日常日志建议

- 生产保持 INFO，禁止长期 DEBUG。
- 需要定位单次请求时，优先使用操作日志、审计日志与业务指标，减少 SQL 明文输出。
- 日志文件/ journald 建议配置保留周期与访问权限，避免手机号等个人信息泄露。
