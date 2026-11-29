# 部署记录 · v1.3.0-20261129（第十一轮收尾：DELETE 显式业务提示 + 验收脚本口径提示）

> 部署时间：2026-11-29 12:40 前后｜目标：云端测试端 101.35.239.218｜**仅 backend**（web 保持 `20261128c`）

## 版本

- backend：`eduadmin-backend:v1.3.0-20261129`（jar md5 `6c47c845`）
- web：`eduadmin-web:v1.3.0-20261128c`（未动）
- schema：15（无新迁移）

## 改动（采纳第十一轮测试建议）

| 项 | 内容 |
|---|---|
| DELETE 显式业务提示 | 用户删除：`DELETE /api/admin/users/{id}` → **400"用户不支持删除，请使用启用/停用功能"**；考勤删除：`DELETE /api/edu/attendances/{id}` → **400"考勤不支持删除，事后更正请使用人工调整课时功能"**。替代框架自动 405（"请使用 [PUT]"语义不清），接口自解释 |
| 验收脚本口径提示 | `acceptance_test.sh` 通过后输出 6 条口径速查（每次跑验收必见），收口文档传达失效循环 |
| 文档同步 | `docs/09-接口规范.md` §2/§8.2、速查卡第 1/4 条更新为新行为 |

## 冒烟结果

- `DELETE /api/admin/users/102` → 400 提示 ✓；`DELETE /api/edu/attendances/2465` → 400 提示 ✓
- 退费筛选回归 `?status=2` → 8 ✓；五角色验收 **38/38**（输出含口径提示）✓
- `/healthz` UP、`/version` 新 tag；后端单测 538 全绿

## 回滚点

- `eduadmin.jar.bak-20261129` + `.env.bak-20261129`（回滚 tag `eduadmin-backend:v1.3.0-20261128c`）
