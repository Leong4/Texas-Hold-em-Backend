# 新店本地空库结构

- `base-schema.sql`：从原始 `yixiang-drink-open.sql` 提取的 94 个 `CREATE TABLE`，不含旧店账号、访问日志或订单数据。
- `bar-schema.sql`：从原始 `bar-schema.sql` 提取的 21 个 `CREATE TABLE`，不含旧店演示门店/会员/券种种子。
- `infra/dev/compose.yml` 仅在**新建、空白**的 MySQL 数据卷上自动导入上述两份 SQL；已有数据卷不会自动重复导入。不要用 `down -v` 对有用数据执行清理。

以上仅是基座结构。商城和酒馆后续增量 SQL 尚需按代码实际依赖整理成有序的新店初始化脚本；在完成此项和新建测试账户之前，不应把“表能创建”当成 P0-05 已完成。
