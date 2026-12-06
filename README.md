# 酒馆小程序｜单店项目

本仓库是项目的开发主仓库，包含 Java 服务端、Vue 管理端和 uniapp 小程序（顾客、店员及荷官入口）。`Texas-Hold-em-Backend` 是仓库原名，实际按整个项目维护。

## 目录

- `yshop-drink-boot3/`：Java 服务端及商城、赛事、资产模块。
- `yshop-drink-vue3/`：店方管理后台。
- `yshop-drink-uniapp-vue3/`：顾客小程序及荷官/店员工作台。
- `docs/`：当前需求、验收样例和开发待办。

## 开发入口

先读 [开发待办](docs/SOMTOP_IMPLEMENTATION_TODO_20261206.md)、[业务规则](docs/SOMTOP_P0_02_BUSINESS_RULES_20261206.md)、[验收样例](docs/SOMTOP_P0_03_ACCEPTANCE_EXAMPLES_20261206.md)及[数据/API 契约](docs/SOMTOP_P0_04_DATA_API_CONTRACT_20261206.md)。当前只有代码与 SQL 定义；新店数据库、测试账号和 POS 真实联调尚未建立。运行前按 P0-05 准备独立开发库与本地配置。

初始代码基于旧开发目录 `yshop-drink` 的已跟踪源码快照（原本地提交 `e3bb0033`），没有迁入旧仓库的 Git 历史、环境变量和旧店运行数据。沿用基座 [MIT 许可](LICENSE)。

本仓库的 `origin` 只指向 `Leong4/Texas-Hold-em-Backend`。不要将旧目录中指向原作者仓库的 `origin` 用于本项目的推送。
