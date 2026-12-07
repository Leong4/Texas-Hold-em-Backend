# P0-05｜本地开发环境进度

检查日期：2026-12-06。开发目录为本仓库，禁止连接旧店数据库或导入旧店账号、订单。

## 已准备

- `infra/dev/compose.yml`：独立 MySQL 8、Redis 7，端口仅绑定本机 `13306`、`16379`；新空数据卷导入 `sql/dev/` 下的结构文件。
- `infra/dev/.env.example`：变量模板；本机 `infra/dev/.env` 已生成随机密码并被 Git 忽略。
- `yshop-server/src/main/resources/application-local.example.yaml`：服务端本地配置模板；本机副本 `application-local.yaml` 被 Git 忽略。服务端进程需读取 `SOMTOP_DB_PASSWORD`。
- 从旧 SQL 提取 94 张商城基础表和 21 张酒馆表的**结构**，移除了仓库中的原始演示数据 dump。服务端加密口令改为环境变量读取。这里还不是完整的新店初始化：原有增量 SQL、权限数据、测试门店和账号需要逐项整理。
- 临时目录 `/tmp/somtop-jdk17/` 已有已校验哈希的 JDK 17；Corepack 已准备 pnpm 8.15.9。它们不是系统级安装，临时目录清理后须重新准备。
- `infra/dev/smoke.sh`：启动容器后，对独立库做临时表写入/读取，再检查 Redis PING。
- `infra/dev/migrate-core.sh`：已整理本期复用的酒馆菜单、荷官链路与订单字段增量；只用于无业务数据的 `somtop_dev`，按文件哈希记执行状态，出错停止。未包含历史会员、账本修复、线上支付等脚本，也未实现 P0-04 的新场次表。
- `infra/dev/migrate-member-login.sh`：独立新店库的会员登录结构迁移；检查库名、迁移状态和手机号/OpenID 冲突，新增必要字段及唯一索引，不导入或推断历史会员身份。仅针对 `somtop_dev`，应用后重启服务查看启动自检。
- `infra/dev/seed-test-shop.sh`：仅在八项迁移已完成、账号和门店表均为空时创建一套本地测试数据。包含 BCrypt 随机密码管理员、手机号密码会员、互相映射的商城/酒馆门店、一张九座桌。密码写入 Git 忽略的 `infra/dev/.env.test`，不会提交；小程序微信登录仍需后续单独联调。
- `infra/dev/build-backend.sh`：使用本机 JDK 17 构建 `yshop-server` 及其依赖模块，成功后生成可执行 jar。
- `infra/dev/run-backend.sh`：从本机 `.env` 读取开发库密码并以 JDK 17 启动 `local` profile；显式加载源码目录里的本地配置，修改配置无需重新打包；运行时不会打印凭证。
- `infra/dev/smoke-api.py`：从被忽略的 `.env.test` 读取测试账号，验证管理员、会员密码登录及九座桌读取；默认创建、读取并清理一张随机临时桌。输出不包含密码和令牌；`--read-only` 仅检查登录与读取。
- `infra/dev/repair-test-admin.sh`：仅在独立开发库中，将早期种子脚本生成的不合法管理员账号 `somtop_admin` 改为 `somtopadmin`，并同步修改被忽略的 `.env.test`；密码及角色不变，可重复运行。
- `infra/dev/seed-local-oauth-client.sh`：为已经建好的本地测试库补 `client_id=default` 的 OAuth2 客户端，管理员和会员密码登录都依赖它；存在其他同名客户端时停止，不覆盖。新建测试库由 `seed-test-shop.sh` 同步创建。
- `infra/dev/repair-test-member.sh`：仅对当前独立开发库的指定测试会员 13 将 `status=1` 改为 `0`；新种子脚本已按启用状态创建会员，密码和身份不变。
- `infra/dev/build-mybatis-local.sh`：当 Maven 提示缺失 `3.5.19-river-ognl3.4.16` 时，优先使用已核对提交号的 `/tmp/somtop-mybatis-3.5.19` 源码缓存（本机 GitHub clone 曾超时），否则克隆官方标签；构建带 OGNL 3.4.16 的本地 shaded jar，再重新运行后端构建。临时上游源码或本地 jar 不提交仓库。

## 当前阻塞与验证结果

| 检查 | 结果 |
| --- | --- |
| Compose 配置 | `docker compose --env-file infra/dev/.env -f infra/dev/compose.yml config -q` 通过。 |
| 空库 SQL 与数据库 | 用户在本机运行 `bash infra/dev/smoke.sh`，报告 MySQL/Redis 均 Healthy，基础表实际安装 115 张，MySQL 临时表读写 OK，Redis PONG。随后 `bash infra/dev/migrate-core.sh --apply` 完成全部八项迁移；已创建本地测试账号和门店，尚未验证业务 API。 |
| Docker 容器 | 用户本机已成功启动；此执行环境连接 `~/.docker/run/docker.sock` 仍返回 `operation not permitted`，无法直接执行后续容器命令。 |
| Java 构建与启动 | 用户终端已出现 `Started YshopServerApplication`、“项目启动成功”和“手机号登录 schema 自检通过”。Netty DNS 回退与 Redisson 过时提示不阻塞启动。此执行环境无法连接用户本机服务端口，业务 API 联调脚本需在用户终端运行。 |
| 业务 API | 用户本机已补 `default` OAuth2 客户端，管理员登录成功（ID 127）。会员密码登录返回“账号被禁用”：种子会员曾使用 `status=1`，登录枚举为 `0=启用`；已修正未来种子并备好当前库的受限修复脚本，待复验。 |
| 管理端依赖 | pnpm 8.15.9 可用；锁文件正常，缓存缺包，npm tarball 下载超时；未完成构建。 |
| 小程序依赖 | 项目缺少 pnpm 锁文件；Corepack 试图解析不可用的 pnpm 版本；未完成依赖安装和构建。 |

## 本机运行顺序

1. 确保 Docker Desktop 可用，在仓库根目录运行 `bash infra/dev/smoke.sh`。它只操作 `somtop_dev`，MySQL 检查使用临时表，不会留下演示数据。
2. 核心增量迁移已在本机执行。再运行 `bash infra/dev/migrate-core.sh --apply` 时应显示八项 `skip ... (applied)`；若出现哈希或状态冲突，停止并检查，不能删卷重试。
3. 本机已运行 `bash infra/dev/seed-test-shop.sh`：管理员 ID 127、会员 ID 13、商城店 4、酒馆店 1、桌 1；本机凭证位于 `infra/dev/.env.test`。没有旧店数据或商品。
4. 后端已启动成功；用户已执行新店会员登录结构迁移，并确认启动自检通过。
5. 对先前创建的本地测试账号执行一次 `bash infra/dev/repair-test-admin.sh`；无需重建数据库或后端。
6. 对先前创建的本地测试库执行 `bash infra/dev/seed-local-oauth-client.sh`，补齐登录所需的 OAuth2 客户端，不需要重启后端。
7. 对当前本地测试库执行 `bash infra/dev/repair-test-member.sh` 激活原测试会员 13，不需要重启后端。
8. 保持后端运行，在另一个终端执行 `python3 infra/dev/smoke-api.py` 验证管理员与会员密码登录、门店桌座读取和受控写入。若只想先读，传 `--read-only`。不要把旧 demo INSERT 原样复制过来。

P0-05 完成标准仍是后端和两端能访问同一测试店铺、至少一次业务读写检查。目前**基础服务、数据库读写、增量迁移和服务启动已通过；业务 API 与两端联调未完成**。
