# P0-01｜SOMTOP 代码盘点与下一步

盘点日期：2026-12-06。范围：当前工作树源码和已有 SQL，未连接新店数据库、未登录线上系统、未运行真实营业链路。下文“已有”只代表代码存在，不代表新店可直接上线。

## 一句话结论

这是一个有商城、赛事、荷官工作台和会员资产底座的二开项目；**不是空项目**。但它目前围绕“酒水券扫码入座、单桌一局、前三名积分/资产奖励”运转。新店最关键的 **POS 收款凭证 → 一场有效门票 → 入场/再次购买 → 多桌赛事 → 玩偶领取/下场门票** 尚未形成同一条可验证的流程。先确认客户规则，再改这条链路。

## 工程入口和环境

| 部分 | 代码入口 | 静态盘点结论 |
| --- | --- | --- |
| Java 服务端 | `yshop-drink-boot3/pom.xml`、`yshop-module-bar`、`yshop-module-mall/yshop-module-order-biz` | Spring Boot/JUnit 的工程结构和 bar 业务服务、商城订单均在。 |
| 管理端 | `yshop-drink-vue3/package.json`、`src/views/bar`、`src/views/river-console`、`src/views/mall/order/storeOrder` | Vue 管理页覆盖商品订单、赛事规则、桌位、员工绑定、营业概览。声明 pnpm 8.15.9；当前终端没有 `pnpm`，依赖目录也未就绪。 |
| 顾客与荷官 | `yshop-drink-uniapp-vue3/package.json`、`pages-bar/dealer/index.vue`、`pages-bar/staff/index.vue`、`pages/menu/menu.vue` | 同一 uniapp 项目内有顾客、荷官、店员入口，**没有发现独立的荷官 H5 工程**；店员页目前只读订单和库存。 |
| 数据定义 | `yshop-drink-boot3/sql/yixiang-drink-open.sql`、`sql/bar-schema.sql`、`sql/dealer-flow-20261101.sql` 等 | 有商城基础建表和多批 bar 增量 SQL。新店数据库尚未建立；这些是待整理的初始化材料，不是“需要迁移旧店数据”。 |

## 功能差距清单

| 业务 | 可复用的源码证据 | 新店需要做/核实 | 判断 |
| --- | --- | --- | --- |
| 酒水商品与下单 | 商城 `AppOrderController`、`AppStoreOrderServiceImpl`；小程序 `pages/menu/menu.vue` | 配置“酒水+场次门票”的实际商品，核实购买后如何绑定**具体场次**；旧菜单、购物车、支付入口须实测 | 需改造 |
| POS 线下收款 | 管理端 `StoreOrderController` 的 `GET /order/store-order/pay` 按内部 ID 直接调用 `paySuccess(..., CASH)` | 新增按订单号核对实际金额、POS 凭证号、经办人/时间的确认记录和防重复入口；确定谁可操作及撤销规则 | 缺关键链路 |
| 已付订单发权益 | `BarOrderGrantService`、`bar_sku_grant`、`bar_order_grant`，原有订单支付成功后发资产机制 | 配成新店商品，确认门票与订单/场次一一对应；核实线下确认、退款、重试下的实际发放结果 | 可复用底座，需改造 |
| 会员券和扫码入座 | `BarAssetService`、`BarAdmissionService`、`BarRoundJoinService`；`bar_member_asset`、`bar_asset_flow` | 当前 `TICKET` 券种在 SQL 中是“酒水券”，扫码时扣券入座；新店的“下一场门票”是否同一资产类型、有效期和适用赛事需要新模型/规则。不能直接把旧酒水券改名 | 需改造 |
| 荷官上岗与结算 | `AppBarDealerController`、`BarDealerSettleService`；小程序 `pages-bar/dealer/index.vue` | 当前按在岗桌开局、恰好提交前三名，按奖励规则发积分/已有资产；核对新店的晋级、名次和店长审批 | 可复用底座，需改造 |
| SNG/MTT | `bar_tournament`、`bar_round_player`、`bar_table`、`bar_seat`；管理端 `views/bar/competition` | 现有赛事 `table_id` 指向单桌，人员记录在一局内唯一；多桌同赛事、换桌、晋级/淘汰、总名次未形成完整数据与操作链 | SNG 单桌可参考，MTT 多桌需开发 |
| 再次购买入场 | `BarRoundJoinService` 允许进行中局的扫码入座并记为 `REVIVAL` | 当前每局玩家唯一，不能直接表示每人 2–3 次独立购买/入场；需要订单、次数、截止时间、核销流水对应关系 | 需开发 |
| 奖励 | `bar_reward_rule` + `BarDealerSettleService` 自动发 `BarAssetType` 枚举中的资产 | 枚举无“玩偶实物”；需玩偶待领/已领和库存或领取记录。下场门票也需要限定场次、一次核销、不可转给他人 | 需开发 |
| 存酒与碎片 | `BarAssetType.FRAGMENT` 有通用余额/流水；`bar-schema.sql` 仍留 `bar_stored_wine` 建表 | 未见存酒服务/控制器闭环；旧建表不等于现成业务。碎片的来源/兑换规则也须单独确认 | 存酒缺失，碎片仅底座 |
| 员工工时提成、财务日结 | `bar_dealer_duty` 记录上/离岗；`bar_day_close`、商城 `shop-count`/趋势与管理端概览已有统计 | 工时与提成公式、POS 实收对账、奖品领取和订单逐笔日结尚缺；现有日结偏赛事/积分 | 需开发 |

## 开发前最小决定

1. **先完成 P0-02 规则表**：顾客自己选套餐和座位、荷官确认 POS、额外购买次数与截止时间后台配置、手动拼桌、当场领奖或登记账户，已记录在[规则稿](SOMTOP_P0_02_BUSINESS_RULES_20261206.md)；票适用范围细节、已使用资格的退款操作和提成仍待确认。[验收样例草案](SOMTOP_P0_03_ACCEPTANCE_EXAMPLES_20261206.md)已建立。
2. **再定一张交易状态图和最小数据方案**：订单号与 POS 凭证、确认收款、资格生成、入场/再入场、撤销/退款、结算发奖，各操作必须能按同一顾客和场次追踪。
3. **准备独立开发库**：从商城基础 SQL 和 bar SQL 整理一套可从空库安装的脚本，剔除旧店 `shop_id=1001` 等样例数据与不再使用的字段/表，再创建测试账号和门店。此步属于 P0-05，当前无需任何旧库迁移。
4. **按试营业链路交叉验收**：先做单桌、订单和资格；多桌 MTT、存酒与提成按客户确认的窗口排期，不能因已有同名“赛事/日结”代码就勾选完成。

## 核验边界

- 本次仅静态读代码及 SQL，没有新店数据库，因此未证明启动、下单、POS、发奖或权限链路真实可用。
- 尝试运行小程序四组轻量测试：合计 23 项中 18 项通过、5 项未通过；失败发生在缺少 `vue` 等依赖的测试加载阶段，不能据此判业务实现错误。尚未安装依赖、未改动应用代码。
- `bar-schema.sql` 留有历史存酒建表和旧店券种种子，使用时需整理，不应原样作为新店的完整初始化脚本。
