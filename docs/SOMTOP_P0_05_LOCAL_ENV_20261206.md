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

## 当前阻塞与验证结果

| 检查 | 结果 |
| --- | --- |
| Compose 配置 | `docker compose --env-file infra/dev/.env -f infra/dev/compose.yml config -q` 通过。 |
| 空库 SQL 与数据库 | 用户在本机运行 `bash infra/dev/smoke.sh`，报告 MySQL/Redis 均 Healthy，基础表实际安装 115 张，MySQL 临时表读写 OK，Redis PONG。基础结构已验证；核心增量脚本已整理但尚未执行。 |
| Docker 容器 | 用户本机已成功启动；此执行环境连接 `~/.docker/run/docker.sock` 仍返回 `operation not permitted`，无法直接执行后续容器命令。 |
| Java 构建 | JDK 17 可用；Maven 本地缓存缺少 Netty BOM 和 Spring Boot BOM。项目镜像域名和 Maven Central 在 Maven 进程中不可解析；未完成编译。 |
| 管理端依赖 | pnpm 8.15.9 可用；锁文件正常，缓存缺包，npm tarball 下载超时；未完成构建。 |
| 小程序依赖 | 项目缺少 pnpm 锁文件；Corepack 试图解析不可用的 pnpm 版本；未完成依赖安装和构建。 |

## 本机运行顺序

1. 确保 Docker Desktop 可用，在仓库根目录运行 `bash infra/dev/smoke.sh`。它只操作 `somtop_dev`，MySQL 检查使用临时表，不会留下演示数据。
2. 先审阅 `bash infra/dev/migrate-core.sh --plan`，再在刚刚验证过的空库上运行 `bash infra/dev/migrate-core.sh --apply`。若失败，记录错误并停止，不能删卷重试。
3. 使用 `set -a; source infra/dev/.env; set +a` 将本地数据库密码导入当前 shell。后端在 `yshop-drink-boot3/` 使用 JDK 17 执行 Maven 构建，再启动 `yshop-server` 的 `local` profile。
4. 创建全新的测试店铺/管理员/会员后，验证管理端和小程序读写。不要把旧 demo INSERT 原样复制过来。

P0-05 完成标准仍是后端和两端能访问同一测试店铺、至少一次业务读写检查。目前**基础服务与数据库读写检查已通过，业务联调未完成**。用户选择稍后继续业务联调。
