# 新店本地空库结构

- `base-schema.sql`：从原始 `yixiang-drink-open.sql` 提取的 94 个 `CREATE TABLE`，不含旧店账号、访问日志或订单数据。
- `bar-schema.sql`：从原始 `bar-schema.sql` 提取的 21 个 `CREATE TABLE`，不含旧店演示门店/会员/券种种子。
- `infra/dev/compose.yml` 仅在**新建、空白**的 MySQL 数据卷上自动导入上述两份 SQL；已有数据卷不会自动重复导入。不要用 `down -v` 对有用数据执行清理。

以上仅是基座结构。`infra/dev/migrate-core.sh --plan` 列出本期复用的酒馆菜单、荷官链路和订单字段的增量；`--apply` 只可用于已验证的 `somtop_dev` 空库。脚本按文件 SHA-256 和执行状态记账；若 DDL 中途失败，会保留 `started` 状态并停止，须人工检查已提交的 DDL，不得盲目重跑或删数据卷。

本批不执行旧会员认领、历史账本修复/预检查、微信线上支付、充值、优惠券、部分退款及盲注时钟等非当前 POS 入场基础链路脚本；这些功能启用前需单独评估对应 SQL。`bar_notice` 等仍含旧角色 ID 假设的脚本也不直接导入。P0-04 拟新增的场次资格、座位保留及奖品库存表尚未编码，不能把旧 `bar_ticket_item` 视作新门票。

在完成本批迁移、新建测试账户和业务联调之前，不应把“表能创建”当成 P0-05 已完成。
