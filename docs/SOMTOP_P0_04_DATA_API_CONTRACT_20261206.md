# P0-04｜单店营业链路数据与 API 契约 v1

日期：2026-12-06。状态：开发设计基线；以下为**拟新增**的表和接口，并非已实现。基于[规则](SOMTOP_P0_02_BUSINESS_RULES_20261206.md)、[验收样例](SOMTOP_P0_03_ACCEPTANCE_EXAMPLES_20261206.md)和当前源码。新店数据库尚未建立，本文件不包含线上部署方案。

## 1. 范围和复用边界

| 保留并复用 | 本期新增/改造 | 本期暂缓 |
| --- | --- | --- |
| `yshop_store_order` 商品订单、会员登录、`bar_shop` 与商城店映射、`bar_table`/`bar_seat` 桌位、`bar_dealer_duty`/员工绑定、原商城商品管理、原积分与订单统计底座 | 场次及商品绑定、60 秒选座、线下 POS 确认记录、按订单生成资格、荷官手动拼桌、场次奖励门票、实物库存与领奖、线下退款登记 | 线上支付、多店工作台、自动拼桌、碎片、工时提成、旧会员数据迁移 |

现有 `bar_tournament` 和 `bar_round_player` 表达单桌一局：`bar_tournament.table_id` 只指向一桌，`bar_round_player` 对每局每会员只有一行。新建场次层 `bar_event`，将多桌赛事关联若干旧单桌局；P1 可以只运行一桌，P2 再做多桌汇总。现有 `bar_reward_rule` 是按赛制/赛季/名次发已有资产的规则，无法直接表示同赛制不同场次的实物或未来赛事门票。现有 `bar_ticket_item`/`TICKET` 是酒水券，不能仅改名成新场次资格。

商品订单主键沿用 `yshop_store_order.order_id`（字符串）、会员 ID 沿用 `uid`；`shop_id` 在商城订单与酒馆门店之间有映射，不能当成天然相同的值。后台所有新表均明确保存酒馆 `shop_id`，从服务端校验唯一有效映射；绝不相信客户端传入的价格、门店归属或会员 ID。

## 2. 建议的最小数据结构

| 表/对象（拟新增） | 关键字段和约束 | 用途与生命周期 |
| --- | --- | --- |
| `bar_event` | `id, shop_id, format_code, name, start_at, status, max_extra_purchases, extra_cutoff_at`；本场奖励配置版本 | 一场 SNG/MTT；次数指**首购后额外购买次数**。截止与数量由后台修改，已成交订单保持原始事实。 |
| `bar_event_table` | 唯一 `(event_id, table_id)`；同一物理桌的活跃场次不得时间冲突 | 一场可以关联多桌；P1 只关联一桌。 |
| `bar_event_product` | 唯一 `(event_id, product_id, purchase_kind)`，`purchase_kind=FIRST/EXTRA` | 后台将可售商城套餐与具体场次关联；正式价格以商城订单创建时服务端快照为准。一个参赛订单只允许一个该场套餐，以免资格数歧义。 |
| `bar_event_seat_hold` | 唯一 `(event_id, table_id, seat_no)`，`user_id, token, expires_at, state/version` | 原子选座，服务端时间 `now+60s`；有效保留/正式占用均阻止别人选同座，超时可原子覆盖。扫码和点座位共用此表；不能用客户端倒计时判定所有权。 |
| `bar_event_order` | 唯一 `order_id`；`event_id, user_id, purchase_kind, product_id, seat_hold_token, amount_fen, state` | 绑定商城订单与场次、会员、套餐和选座上下文；待付、已确认、已撤销等状态从商城订单与 POS 事实推导/校验，不生成第二套独立财务账本。 |
| `bar_pos_confirmation` | 唯一 `order_id`；`operator_id, dealer_duty_id, amount_fen, pos_reference?, confirmed_at, request_id` | 荷官核对 POS 实收后的操作证据；重复请求相同单只返回原确认结果，金额不一致拒绝。POS 参考号有则填，没有不伪造。 |
| `bar_event_entitlement` | 唯一 `source_order_id`（套餐）或唯一 `source_reward_id`（获奖）；`owner_user_id, event_id/scope, valid_from/until, status, used_at` | 每笔已确认套餐购买一次资格；奖励门票也用同一核销框架但来源不同。状态 `AVAILABLE/USED/REVOKED/REVIEW`；具体场次或赛事类型及时间范围由店方配置，限本人一次使用。 |
| `bar_event_participant`、`bar_event_seat_move` | 参与者唯一 `(event_id,user_id)`，位置保存 `table_id,seat_no`；调位记录原/新桌座位、操作者、时间 | MTT 跨桌会员身份和最终名次按**场次**聚合；旧 `bar_round_player` 继续记录单桌局。一次调位原子更新座位，不新增资格、不改变订单。额外购买次数另按该会员本场已确认订单/资格流水计算。 |
| `bar_prize_catalog`、`bar_prize_stock`、`bar_event_reward_rule` | 奖品店内唯一 ID；实物库存 `on_hand_qty, reserved_qty`，可发量 `on_hand_qty-reserved_qty`，库存调整另记流水；规则唯一 `(event_id, rank, prize_id)`，门票规则含场次/赛制/有效期 | 商家自录酒和礼物、库存及各场名次奖品；获奖时预留，交付时 `on_hand_qty` 与 `reserved_qty` 各减一，未交付取消只释放预留。规则在开赛前冻结快照，历史赛果不随后台编辑漂移。门票不用实物库存。 |
| `bar_member_reward` | 唯一 `(event_id,user_id,rank,prize_id)`；`status=PENDING/DELIVERED/CANCELLED`，核销人与时间 | 实物获奖先占用库存；当场交付直接 `DELIVERED`，暂不取留 `PENDING` 到会员账户；后续核销出库且只允许一次。 |
| `bar_pos_refund_record` | 唯一商家操作键，`order_id, amount_fen, operator_id, pos_reference?, reason, state` | 店方在 POS 实际退款后由后台登记；未用资格撤销，已用资格/已领实物进入 `REVIEW`，不自动声称 POS 已执行退款。 |

**存量表不强行重写**：旧 `bar_stored_wine` 只剩历史 SQL 定义，无服务闭环；此次把“获奖待取酒”当作奖品库存+会员待领奖记录实现，不直接恢复旧寄存表。旧 `bar_sku_grant` 给酒水券/水卡等资产的自动赠送必须与新场次商品区分，避免同单既发旧 `TICKET` 又发新资格。

## 3. 核心状态和并发约束

1. 顾客登录 → 查本店场次/套餐 → 选座（或扫座位码）取得 60 秒 `holdToken` → 以 `holdToken` 创建本人待付商城订单，并写 `bar_event_order`。创建订单时验证套餐属于此场次、服务端价格及同店归属；客户端只传 ID/幂等键。
2. 同一座位保留、正式占用、超时续选在数据库事务内串行化。保留过期不取消已生成的本人订单；允许持原订单重选空座，禁止占用别人的座。正式入座才取消一分钟倒计时。额外购买不强迫已在座顾客下位，也不重复占座。
3. 荷官登录并上岗后，仅能看到当前桌关联会员的待付场次订单；核对订单号、套餐、会员、服务端应付金额与 POS 实收，再点确认。以商城订单行锁 + `bar_pos_confirmation.order_id` 唯一键保证重复提交、两人同时确认只生效一次；荷官不能指定别人的 UID 或随意更改金额。
4. POS 确认与商城 `paid` 状态必须走一个受控事务路径：确认记录和 `paySuccess(..., CASH)` 要么一同成功，要么一同失败。现有通用 `GET /order/store-order/pay` 对**已关联场次的订单**须阻断，以免绕过 POS 记录；普通旧商城订单行为另行维持。新资格在支付成功后按唯一来源发一次；若后置发放失败，要能查询 `PENDING/FAILED` 并安全重试，不能对顾客显示已入场。
5. 首购额外次数按同一场次/会员的**已确认购买**计数，并对并发待付订单预留配额；超额订单不可确认 POS。截止时间第一版以服务端**确认 POS 的时间**校验；到点前生成但过时未确认的订单停止确认，POS 若已收款转人工核对/线下退款。这个截止口径需在后台明确提示店方。
6. 奖励配置按场次/名次冻结。结算一次性核对场次参与者、名次及奖品可用库存；实物获奖时预留数量，库存不足停止自动发奖并提示处理。荷官交付与日后取酒核销均留痕；重复结算/交付幂等。奖励票核销以会员、适用场次/赛制及日期校验。
7. POS 退款记录与商城退款状态协调：只有店方已实际退款才登记；未消费资格撤销一次，已使用资格或已交付奖品进入人工核对。退款入口不能直接触发线上微信退款，也不自动负数扣库存。

## 4. 拟新增 HTTP 契约（路径暂定）

所有写接口返回现有 `CommonResult` 信封，失败用业务错误码；幂等键由小程序生成，服务端限定格式、绑定操作人和请求参数。`eventId/seatId/productId` 只是定位参数，价格、所有权、门店与权限一律服务端重查。

| 客户端 | 方法/路径 | 输入 → 输出概要 |
| --- | --- | --- |
| 顾客小程序 | `GET /app-api/bar/events`、`GET /app-api/bar/events/{id}/seats` | 本店可见场次/套餐和可用座位（保留截止时间由服务端返回）。 |
| 顾客小程序 | `POST /app-api/bar/events/{id}/seat-holds` | `{tableId,seatNo,requestId}` → `{holdToken,expiresAt}`；二维码先换签现有桌位码再走同一接口。 |
| 顾客小程序 | `POST /app-api/bar/events/{id}/orders` | `{productId,holdToken?,purchaseKind,requestId}` → `{orderId,amountFen,payState}`；额外购买已在座可不填新 hold。实际订单由商城订单服务创建。 |
| 顾客小程序 | `GET /app-api/bar/events/me/orders`、`GET /app-api/bar/events/me/entitlements` | 本人订单及资格/奖品/领奖状态；不暴露其他会员。 |
| 顾客小程序 | `POST /app-api/bar/events/{id}/admissions` | `{entitlementId,holdToken,requestId}` → 入场收据/座位；并发同券只成功一次。 |
| 荷官小程序 | `GET /app-api/bar/dealer/events/{id}/pending-orders` | 在岗桌可处理的待付订单，返回本人可操作的座位、会员标识、订单号、应付金额；无在岗权限拒绝。 |
| 荷官小程序 | `POST /app-api/bar/dealer/orders/{orderId}/confirm-pos` | `{receivedAmountFen,posReference?,requestId}` → 收款确认与资格发放状态；重复确认返回相同结果。 |
| 荷官小程序 | `POST /app-api/bar/dealer/events/{id}/seat-moves`、`POST .../rewards/{rewardId}/deliver` | 手动调位/领奖核销；仅授权荷官或店长，可审计。 |
| 管理端 | `/admin-api/bar/events/...`、`/admin-api/bar/prizes/...`、`/admin-api/bar/events/{id}/reward-rules` | 本店场次/套餐/额外次数/截止、桌位与奖品目录库存、门票适用规则的 CRUD。 |
| 管理端 | `POST /admin-api/bar/orders/{orderId}/record-pos-refund`、`GET /admin-api/bar/daily-reconciliation` | 线下已退款登记、营业日逐单核对；已用权益进入待人工处理。 |

**接口改造检查点**：管理端 `StoreOrderController.payStoreOrder` 目前按内部订单 `id` 调用 `paySuccess(CASH)`；新接口须按场次订单号处理并阻断老入口绕行。`BarOrderGrantService` 在 `AFTER_COMMIT` 异步发旧资产，若该套餐同时有旧 SKU 发放配置，需冻结唯一发放策略并处理失败重试。`BarAdmissionService.claim` 当前扣旧酒水券入座，不可未经区分就让新资格走它的扣券路径。

## 5. 实施顺序与分工

| 批次 | 服务端/数据 | 管理端/小程序与联调 | 完成证据 |
| --- | --- | --- | --- |
| A：建模 | 新场次、商品绑定、座位保留/订单关联 SQL 和服务端契约；保留旧表及权限边界 | 管理端场次配置，小程序场次/座位选择及待付订单入口 | 两人用 [P0-03 样例](SOMTOP_P0_03_ACCEPTANCE_EXAMPLES_20261206.md) 检查字段、价格和 60 秒冲突 |
| B：收款入场 | POS 记录与订单已付/资格一次发放、旧支付绕行守卫、入场核销 | 荷官订单确认页，顾客订单/资格/入座反馈 | 重复确认、金额错、跨桌操作、保留过期、收款后失败重试通过 |
| C：赛事奖品 | 场次名次与手动拼桌，奖励门票规则、库存预留、领奖和退款登记 | 店方奖品/门票配置，荷官调桌/发奖，会员待领奖和后台日结 | 一场 SNG 与一场 MTT 全流程，库存/资格与账务逐笔对齐 |

每一批影响运行行为的改动附针对性测试并由另一人复核。P0-05 单独准备空白开发库、账号和 sanitized 本地配置；不要拿旧 SQL 的样例店铺/会员当新店生产数据。只有 P1 演练通过的能力进入试营业。
