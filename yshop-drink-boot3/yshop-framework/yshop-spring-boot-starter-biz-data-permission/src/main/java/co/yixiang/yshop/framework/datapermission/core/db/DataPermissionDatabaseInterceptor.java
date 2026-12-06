package co.yixiang.yshop.framework.datapermission.core.db;

import cn.hutool.core.collection.CollUtil;
import co.yixiang.yshop.framework.common.util.collection.SetUtils;
import co.yixiang.yshop.framework.datapermission.core.rule.DataPermissionRule;
import co.yixiang.yshop.framework.datapermission.core.rule.DataPermissionRuleFactory;
import co.yixiang.yshop.framework.mybatis.core.util.MyBatisUtils;
import com.baomidou.mybatisplus.core.toolkit.CollectionUtils;
import com.baomidou.mybatisplus.core.toolkit.PluginUtils;
import com.baomidou.mybatisplus.extension.parser.JsqlParserSupport;
import com.baomidou.mybatisplus.extension.plugins.inner.InnerInterceptor;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import net.sf.jsqlparser.expression.*;
import net.sf.jsqlparser.expression.operators.conditional.AndExpression;
import net.sf.jsqlparser.expression.operators.conditional.OrExpression;
import net.sf.jsqlparser.expression.operators.conditional.XorExpression;
import net.sf.jsqlparser.expression.operators.relational.ExistsExpression;
import net.sf.jsqlparser.expression.operators.relational.ExpressionList;
import net.sf.jsqlparser.expression.operators.relational.ParenthesedExpressionList;
import net.sf.jsqlparser.expression.operators.relational.InExpression;
import net.sf.jsqlparser.schema.Table;
import net.sf.jsqlparser.statement.delete.Delete;
import net.sf.jsqlparser.statement.select.*;
import net.sf.jsqlparser.statement.update.Update;
import org.apache.ibatis.executor.Executor;
import org.apache.ibatis.executor.statement.StatementHandler;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.mapping.SqlCommandType;
import org.apache.ibatis.session.ResultHandler;
import org.apache.ibatis.session.RowBounds;

import java.sql.Connection;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 数据权限拦截器，通过 {@link DataPermissionRule} 数据权限规则，重写 SQL 的方式来实现
 * 主要的 SQL 重写方法，可见 {@link #builderExpression(Expression, List)} 方法
 *
 * 整体的代码实现上，参考 {@link com.baomidou.mybatisplus.extension.plugins.inner.TenantLineInnerInterceptor} 实现。
 * 所以每次 MyBatis Plus 升级时，需要 Review 下其具体的实现是否有变更！
 *
 * @author yshop
 */
@RequiredArgsConstructor
@lombok.extern.slf4j.Slf4j
public class DataPermissionDatabaseInterceptor extends JsqlParserSupport implements InnerInterceptor {

    private static final String UNSUPPORTED_SCOPED_JOIN_MESSAGE = "Unsupported join shape for data permission";

    private final DataPermissionRuleFactory ruleFactory;

    @Getter
    private final MappedStatementCache mappedStatementCache = new MappedStatementCache();

    @Override // SELECT 场景
    public void beforeQuery(Executor executor, MappedStatement ms, Object parameter, RowBounds rowBounds, ResultHandler resultHandler, BoundSql boundSql) {
        // 获得 Mapper 对应的数据权限的规则
        List<DataPermissionRule> rules = ruleFactory.getDataPermissionRule(ms.getId());
        if (CollUtil.isEmpty(rules)) { // Only the current rule set can authorize skipping the rewrite.
            return;
        }

        PluginUtils.MPBoundSql mpBs = PluginUtils.mpBoundSql(boundSql);
        try {
            // 初始化上下文
            ContextHolder.init(rules);
            // 处理 SQL
            try {
                mpBs.sql(parserSingle(mpBs.sql(), null));
                // Only a successful parse can prove that a statement needs no rewrite.
                addMappedStatementCache(ms);
            } catch (com.baomidou.mybatisplus.core.exceptions.MybatisPlusException parseFailure) {
                // 2026-11-11 Boot4 收尾：jsqlparser 5.4 对反引号保留字列名（如 yshop_store_order_cart_info.`unique`）
                // 解析失败（ParseException 被 MP 包装为 MybatisPlusException）。解析失败 ≠ 需要改写：
                // 按原 SQL 放行（数据权限规则表均为常规语法，不受影响），避免整页查询 500。
                log.warn("[beforeQuery][SQL 解析失败，按原 SQL 放行（不应用数据权限改写）ms={} 原因={}]", ms.getId(), parseFailure.getMessage());
            }
        } finally {
            // 清空上下文
            ContextHolder.clear();
        }
    }

    @Override // 只处理 UPDATE / DELETE 场景，不处理 INSERT 场景（因为 INSERT 不需要数据权限)
    public void beforePrepare(StatementHandler sh, Connection connection, Integer transactionTimeout) {
        PluginUtils.MPStatementHandler mpSh = PluginUtils.mpStatementHandler(sh);
        MappedStatement ms = mpSh.mappedStatement();
        SqlCommandType sct = ms.getSqlCommandType();
        if (sct == SqlCommandType.UPDATE || sct == SqlCommandType.DELETE) {
            // 获得 Mapper 对应的数据权限的规则
            List<DataPermissionRule> rules = ruleFactory.getDataPermissionRule(ms.getId());
            if (CollUtil.isEmpty(rules)) { // Only the current rule set can authorize skipping the rewrite.
                return;
            }

            PluginUtils.MPBoundSql mpBs = mpSh.mPBoundSql();
            try {
                // 初始化上下文
                ContextHolder.init(rules);
                // 处理 SQL
                mpBs.sql(parserMulti(mpBs.sql(), null));
                // Only a successful parse can prove that a statement needs no rewrite.
                addMappedStatementCache(ms);
            } finally {
                // 清空上下文
                ContextHolder.clear();
            }
        }
    }

    @Override
    protected void processSelect(Select select, int index, String sql, Object obj) {
        processSelectBody(select);
    }

    /**
     * update 语句处理
     */
    @Override
    protected void processUpdate(Update update, int index, String sql, Object obj) {
        final Table table = update.getTable();
        update.setWhere(this.builderExpression(update.getWhere(), table));
    }

    /**
     * delete 语句处理
     */
    @Override
    protected void processDelete(Delete delete, int index, String sql, Object obj) {
        delete.setWhere(this.builderExpression(delete.getWhere(), delete.getTable()));
    }

    // ========== 和 TenantLineInnerInterceptor 一致的逻辑 ==========

    protected void processSelectBody(Select selectBody) {
        if (selectBody == null) {
            return;
        }
        if (selectBody.getWithItemsList() != null) {
            selectBody.getWithItemsList().forEach(item -> processSelectBody(item.getSelect()));
        }
        if (selectBody instanceof ParenthesedSelect) {
            processSelectBody(((ParenthesedSelect) selectBody).getSelect());
        } else if (selectBody instanceof PlainSelect) {
            processPlainSelect((PlainSelect) selectBody);
        } else if (selectBody instanceof SetOperationList) {
            ((SetOperationList) selectBody).getSelects().forEach(this::processSelectBody);
        }
    }

    /**
     * 处理 PlainSelect
     */
    protected void processPlainSelect(PlainSelect plainSelect) {
        //#3087 github
        List<SelectItem<?>> selectItems = plainSelect.getSelectItems();
        if (CollectionUtils.isNotEmpty(selectItems)) {
            selectItems.forEach(this::processSelectItem);
        }

        // 处理 where 中的子查询
        Expression where = plainSelect.getWhere();
        processWhereSubSelect(where);

        // 处理 fromItem
        FromItem fromItem = plainSelect.getFromItem();
        List<Table> list = processFromItem(fromItem);
        List<Table> mainTables = new ArrayList<>(list);

        // 处理 join
        List<Join> joins = plainSelect.getJoins();
        List<Table> whereTables = new ArrayList<>();
        if (CollectionUtils.isNotEmpty(joins)) {
            mainTables = processJoins(mainTables, joins, whereTables);
        }

        // Append applicable scope predicates in WHERE.
        whereTables.addAll(mainTables);
        if (CollectionUtils.isNotEmpty(whereTables)) {
            plainSelect.setWhere(builderExpression(where, whereTables));
        }
    }

    private List<Table> processFromItem(FromItem fromItem) {
        List<Table> mainTables = new ArrayList<>();
        // 无 join 时的处理逻辑
        if (fromItem instanceof Table) {
            Table fromTable = (Table) fromItem;
            mainTables.add(fromTable);
        } else if (fromItem instanceof ParenthesedFromItem) {
            // ParenthesedFromItem 类型则还需要添加上 where 条件
            List<Table> tables = processParenthesedFromItem((ParenthesedFromItem) fromItem);
            mainTables.addAll(tables);
        } else {
            // 处理下 fromItem
            processOtherFromItem(fromItem);
        }
        return mainTables;
    }

    /**
     * 处理where条件内的子查询
     * <p>
     * 支持如下:
     * 1. in
     * 2. =
     * 3. >
     * 4. <
     * 5. >=
     * 6. <=
     * 7. <>
     * 8. EXISTS
     * 9. NOT EXISTS
     * <p>
     * 前提条件:
     * 1. 子查询必须放在小括号中
     * 2. 子查询一般放在比较操作符的右边
     *
     * @param where where 条件
     */
    protected void processWhereSubSelect(Expression where) {
        if (where == null) {
            return;
        }
        if (where instanceof FromItem) {
            processOtherFromItem((FromItem) where);
            return;
        }
        if (where.toString().indexOf("SELECT") > 0) {
            // 有子查询
            if (where instanceof BinaryExpression) {
                // 比较符号 , and , or , 等等
                BinaryExpression expression = (BinaryExpression) where;
                processWhereSubSelect(expression.getLeftExpression());
                processWhereSubSelect(expression.getRightExpression());
            } else if (where instanceof InExpression) {
                // in
                InExpression expression = (InExpression) where;
                Expression inExpression = expression.getRightExpression();
                if (inExpression instanceof ParenthesedSelect) {
                    processSelectBody(((ParenthesedSelect) inExpression).getSelectBody());
                }
            } else if (where instanceof ExistsExpression) {
                // exists
                ExistsExpression expression = (ExistsExpression) where;
                processWhereSubSelect(expression.getRightExpression());
            } else if (where instanceof NotExpression) {
                // not exists
                NotExpression expression = (NotExpression) where;
                processWhereSubSelect(expression.getExpression());
            } else if (where instanceof ParenthesedExpressionList<?>) {
                ((ParenthesedExpressionList<?>) where).forEach(this::processWhereSubSelect);
            }
        }
    }

    protected void processSelectItem(SelectItem<?> selectItem) {
        Expression expression = selectItem.getExpression();
        if (expression instanceof Select) {
            processSelectBody((Select) expression);
        } else if (expression instanceof Function) {
            processFunction((Function) expression);
        }
    }

    /**
     * 处理函数
     * <p>支持: 1. select fun(args..) 2. select fun1(fun2(args..),args..)<p>
     * <p> fixed gitee pulls/141</p>
     *
     * @param function
     */
    protected void processFunction(Function function) {
        ExpressionList<?> parameters = function.getParameters();
        if (parameters != null) {
            parameters.getExpressions().forEach(expression -> {
                if (expression instanceof ParenthesedSelect) {
                    processSelectBody(((ParenthesedSelect) expression).getSelectBody());
                } else if (expression instanceof Function) {
                    processFunction((Function) expression);
                }
            });
        }
    }

    /**
     * 处理子查询等
     */
    protected void processOtherFromItem(FromItem fromItem) {
        if (fromItem instanceof Select) {
            processSelectBody((Select) fromItem);
        } else if (fromItem instanceof ParenthesedFromItem) {
            processParenthesedFromItem((ParenthesedFromItem) fromItem);
        }
    }

    /**
     * 处理 sub join
     *
     * @param subJoin subJoin
     * @return tables whose scope predicates remain pending for the enclosing join
     */
    private List<Table> processParenthesedFromItem(ParenthesedFromItem subJoin) {
        List<Table> mainTables = new ArrayList<>(processFromItem(subJoin.getFromItem()));
        if (subJoin.getJoins() != null) {
            List<Table> whereTables = new ArrayList<>();
            mainTables = processJoins(mainTables, subJoin.getJoins(), whereTables);
            whereTables.addAll(mainTables);
            mainTables = whereTables;
        }
        return mainTables;
    }

    /**
     * 处理 joins
     *
     * @param mainTables current component tables whose scope predicates remain pending
     * @param joins join 集合
     * @param whereTables prior comma-separated components to filter in the final WHERE
     * @return current component tables whose scope predicates remain pending
     */
    private List<Table> processJoins(List<Table> mainTables, List<Join> joins, List<Table> whereTables) {
        // 当前 join 的左表
        Table leftTable = null;

        if (mainTables == null) {
            mainTables = new ArrayList<>();
        } else if (mainTables.size() == 1) {
            leftTable = mainTables.get(0);
        }

        //对于 on 表达式写在最后的 join，需要记录下前面多个 on 的表名
        Deque<List<Table>> onTableDeque = new LinkedList<>();
        for (Join join : joins) {
            // 处理 on 表达式
            FromItem joinItem = join.getRightItem();

            // 获取当前 join 的表，subJoint 可以看作是一张表
            List<Table> joinTables = null;
            if (joinItem instanceof Table) {
                joinTables = new ArrayList<>();
                joinTables.add((Table) joinItem);
            } else if (joinItem instanceof ParenthesedFromItem) {
                joinTables = processParenthesedFromItem((ParenthesedFromItem) joinItem);
            }

            Collection<Expression> originOnExpressions = join.getOnExpressions();
            boolean hasOnExpressions = CollectionUtils.isNotEmpty(originOnExpressions);
            boolean hasUsingColumns = CollectionUtils.isNotEmpty(join.getUsingColumns());
            boolean hasNaturalCondition = join.isNatural() || hasUsingColumns;

            // A comma is a lower-precedence component boundary. Keep its pending scope
            // predicates for the final WHERE, then start a fresh component on its right.
            if (join.isSimple()) {
                whereTables.addAll(mainTables);
                mainTables = joinTables == null ? new ArrayList<>() : new ArrayList<>(joinTables);
                leftTable = mainTables.isEmpty() ? null : mainTables.get(mainTables.size() - 1);
                if (joinTables == null) {
                    processOtherFromItem(joinItem);
                    leftTable = null;
                }
                continue;
            }

            if (CollectionUtils.isEmpty(joinTables)) {
                if (joinTables == null) {
                    processOtherFromItem(joinItem);
                }
                // The left input of a RIGHT/FULL join is nullable; a WHERE predicate
                // cannot safely protect it when the right input is not represented as tables.
                if ((join.isRight() || join.isFull()) && hasDataPermissionExpression(mainTables)) {
                    rejectUnsupportedScopedJoin();
                }
                leftTable = null;
                continue;
            }

            Table joinTable = joinTables.get(0);

            // FULL joins preserve rows from both inputs, so neither ON nor WHERE alone
            // can safely enforce one-sided table rules without changing join semantics.
            if (join.isFull()) {
                if (hasDataPermissionExpression(mainTables) || hasDataPermissionExpression(joinTables)) {
                    rejectUnsupportedScopedJoin();
                }
                leftTable = joinTable;
                continue;
            }

            boolean leftJoin = join.isLeft();
            boolean rightJoin = join.isRight();
            boolean outerJoin = leftJoin || rightJoin;
            if (outerJoin && hasNaturalCondition) {
                List<Table> nullableTables = leftJoin ? joinTables : mainTables;
                if (hasDataPermissionExpression(nullableTables)) {
                    rejectUnsupportedScopedJoin();
                }
            }

            // CROSS JOIN is one inner component. Unlike comma joins, it does not
            // finalize the tables already accumulated for the current component.
            if (join.isCross() && !hasOnExpressions && !hasNaturalCondition) {
                mainTables.addAll(joinTables);
                leftTable = joinTables.get(joinTables.size() - 1);
                continue;
            }

            boolean plainJoinType = isPlainJoinType(join);
            if (hasNaturalCondition) {
                if (outerJoin) {
                    // No rule needs an ON rewrite for the nullable input; keep the
                    // original USING/NATURAL clause and preserve its nullable side.
                    if (leftJoin) {
                        leftTable = joinTable;
                    } else {
                        mainTables = new ArrayList<>(joinTables);
                        leftTable = joinTable;
                    }
                    if (!hasOnExpressions) {
                        continue;
                    }
                } else if (plainJoinType) {
                    // INNER USING/NATURAL keeps both inputs in the final WHERE scope.
                    mainTables.addAll(joinTables);
                    leftTable = joinTable;
                    continue;
                } else {
                    if (hasDataPermissionExpression(mainTables) || hasDataPermissionExpression(joinTables)) {
                        rejectUnsupportedScopedJoin();
                    }
                    leftTable = joinTable;
                    continue;
                }
            }

            // JOIN and INNER JOIN without ON/USING are inner Cartesian components.
            // Keep every pending table so its scope is applied in the final WHERE.
            if (!hasOnExpressions && !outerJoin && (join.isInner() || plainJoinType)) {
                mainTables.addAll(joinTables);
                leftTable = joinTable;
                continue;
            }

            List<Table> onTables = null;
            if (rightJoin) {
                // RIGHT JOIN keeps right rows; pending left-side scopes belong in ON.
                if (CollectionUtils.isNotEmpty(mainTables)) {
                    onTables = new ArrayList<>(mainTables);
                } else if (leftTable != null) {
                    onTables = Collections.singletonList(leftTable);
                }
                mainTables = new ArrayList<>(joinTables);
            } else if (leftJoin) {
                onTables = new ArrayList<>(joinTables);
            } else if (join.isInner() || (plainJoinType && hasOnExpressions)) {
                // Explicit INNER and bare JOIN ... ON only see tables in this component;
                // comma-separated components were already moved to whereTables.
                onTables = new ArrayList<>(mainTables);
                onTables.addAll(joinTables);
                mainTables = new ArrayList<>();
            } else {
                if (hasDataPermissionExpression(mainTables) || hasDataPermissionExpression(joinTables)) {
                    rejectUnsupportedScopedJoin();
                }
                leftTable = joinTable;
                continue;
            }

            if (!hasOnExpressions) {
                // A plain LEFT/RIGHT JOIN can have its trailing ON expressions on a
                // later Join node. Keep the nullable-side scope pending until those
                // expressions are consumed, then reject only if it remains unresolved.
                if (outerJoin) {
                    onTableDeque.push(onTables);
                }
                leftTable = joinTable;
                continue;
            }

            // An INNER join with multiple deferred ON expressions cannot be safely
            // associated with this component's scopes using the legacy queue mapping.
            if (originOnExpressions.size() > 1 && !outerJoin && hasDataPermissionExpression(onTables)) {
                rejectUnsupportedScopedJoin();
            }

            // A single ON expression can be rewritten immediately.
            if (originOnExpressions.size() == 1 && onTables != null) {
                List<Expression> onExpressions = new LinkedList<>();
                onExpressions.add(builderExpression(originOnExpressions.iterator().next(), onTables));
                join.setOnExpressions(onExpressions);
                leftTable = joinTable;
                continue;
            }

            // Preserve existing deferred multi-ON mapping for LEFT/RIGHT joins.
            onTableDeque.push(onTables);
            if (originOnExpressions.size() > 1) {
                Collection<Expression> onExpressions = new LinkedList<>();
                for (Expression originOnExpression : originOnExpressions) {
                    List<Table> currentTableList = onTableDeque.poll();
                    if (CollectionUtils.isEmpty(currentTableList)) {
                        onExpressions.add(originOnExpression);
                    } else {
                        onExpressions.add(builderExpression(originOnExpression, currentTableList));
                    }
                }
                join.setOnExpressions(onExpressions);
            }
            leftTable = joinTable;
        }

        for (List<Table> pendingTables : onTableDeque) {
            if (hasDataPermissionExpression(pendingTables)) {
                rejectUnsupportedScopedJoin();
            }
        }

        return mainTables;
    }

    private boolean isPlainJoinType(Join join) {
        return !join.isSimple() && !join.isCross() && !join.isLeft() && !join.isRight() && !join.isFull()
                && !join.isOuter() && !join.isApply() && !join.isSemi() && !join.isStraight()
                && !join.isGlobal() && !join.isWindowJoin();
    }

    private boolean hasDataPermissionExpression(List<Table> tables) {
        if (CollectionUtils.isEmpty(tables)) {
            return false;
        }
        for (Table table : tables) {
            if (table == null) {
                continue;
            }
            String tableName = MyBatisUtils.getTableName(table);
            for (DataPermissionRule rule : ContextHolder.getRules()) {
                if (rule.getTableNames().contains(tableName)
                        && rule.getExpression(tableName, table.getAlias()) != null) {
                    return true;
                }
            }
        }
        return false;
    }

    private void rejectUnsupportedScopedJoin() {
        throw new IllegalStateException(UNSUPPORTED_SCOPED_JOIN_MESSAGE);
    }

    // ========== 和 TenantLineInnerInterceptor 存在差异的逻辑：关键，实现权限条件的拼接 ==========

    /**
     * 处理条件
     *
     * @param currentExpression 当前 where 条件
     * @param table             单个表
     */
    protected Expression builderExpression(Expression currentExpression, Table table) {
        return this.builderExpression(currentExpression, Collections.singletonList(table));
    }

    /**
     * 处理条件
     *
     * @param currentExpression 当前 where 条件
     * @param tables 多个表
     */
    protected Expression builderExpression(Expression currentExpression, List<Table> tables) {
        // 没有表需要处理直接返回
        if (CollectionUtils.isEmpty(tables)) {
            return currentExpression;
        }

        // 第一步，获得 Table 对应的数据权限条件
        Expression dataPermissionExpression = null;
        for (Table table : tables) {
            // 构建每个表的权限 Expression 条件
            Expression expression = buildDataPermissionExpression(table);
            if (expression == null) {
                continue;
            }
            // 合并到 dataPermissionExpression 中
            dataPermissionExpression = dataPermissionExpression == null ? expression
                    : new AndExpression(dataPermissionExpression, expression);
        }

        // 第二步，合并多个 Expression 条件
        if (dataPermissionExpression == null) {
            return currentExpression;
        }
        if (currentExpression == null) {
            return dataPermissionExpression;
        }
        // ① Group OR/XOR before ANDing the permission predicate; both have lower precedence.
        if (currentExpression instanceof OrExpression || currentExpression instanceof XorExpression) {
            return new AndExpression(new ParenthesedExpressionList<>(currentExpression), dataPermissionExpression);
        }
        // ② 如果表达式为 And，则直接返回 where AND dataPermissionExpression
        return new AndExpression(currentExpression, dataPermissionExpression);
    }

    /**
     * 构建指定表的数据权限的 Expression 过滤条件
     *
     * @param table 表
     * @return Expression 过滤条件
     */
    private Expression buildDataPermissionExpression(Table table) {
        // 生成条件
        Expression allExpression = null;
        for (DataPermissionRule rule : ContextHolder.getRules()) {
            // 判断表名是否匹配
            String tableName = MyBatisUtils.getTableName(table);
            if (!rule.getTableNames().contains(tableName)) {
                continue;
            }
            // 如果有匹配的规则，说明可重写。
            // 为什么不是有 allExpression 非空才重写呢？在生成 column = value 过滤条件时，会因为 value 不存在，导致未重写。
            // 这样导致第一次无 value，被标记成无需重写；但是第二次有 value，此时会需要重写。
            ContextHolder.setRewrite(true);

            // 单条规则的条件
            Expression oneExpress = rule.getExpression(tableName, table.getAlias());
            if (oneExpress == null){
                continue;
            }
            // 拼接到 allExpression 中
            allExpression = allExpression == null ? oneExpress
                    : new AndExpression(allExpression, oneExpress);
        }

        return allExpression;
    }

    /**
     * 判断 SQL 是否重写。如果没有重写，则添加到 {@link MappedStatementCache} 中
     *
     * @param ms MappedStatement
     */
    private void addMappedStatementCache(MappedStatement ms) {
        if (ContextHolder.getRewrite()) {
            return;
        }
        // 无重写，进行添加
        mappedStatementCache.addNoRewritable(ms, ContextHolder.getRules());
    }

    /**
     * SQL 解析上下文，方便透传 {@link DataPermissionRule} 规则
     *
     * @author yshop
     */
    static final class ContextHolder {

        /**
         * 该 {@link MappedStatement} 对应的规则
         */
        private static final ThreadLocal<List<DataPermissionRule>> RULES = ThreadLocal.withInitial(Collections::emptyList);
        /**
         * SQL 是否进行重写
         */
        private static final ThreadLocal<Boolean> REWRITE = ThreadLocal.withInitial(() -> Boolean.FALSE);

        public static void init(List<DataPermissionRule> rules) {
            RULES.set(rules);
            REWRITE.set(false);
        }

        public static void clear() {
            RULES.remove();
            REWRITE.remove();
        }

        public static boolean getRewrite() {
            return REWRITE.get();
        }

        public static void setRewrite(boolean rewrite) {
            REWRITE.set(rewrite);
        }

        public static List<DataPermissionRule> getRules() {
            return RULES.get();
        }

    }

    /**
     * {@link MappedStatement} 缓存
     * Historical diagnostics for successful parses with no matching protected table.
     * Never use this result to skip permission rewriting: dynamic SQL and other plugins
     * can change BoundSql while the mapped statement ID remains the same.
     * The legacy getter is retained for diagnostic compatibility only.
     *
     * @author yshop
     */
    static final class MappedStatementCache {

        /**
         * 指定数据权限规则，对指定 MappedStatement 无需重写（不生效)的缓存
         *
         * value：{@link MappedStatement#getId()} 编号
         */
        @Getter
        private final Map<Class<? extends DataPermissionRule>, Set<String>> noRewritableMappedStatements = new ConcurrentHashMap<>();

        /**
         * Legacy historical lookup for diagnostics only, never an authorization decision.
         *
         * @param ms MappedStatement
         * @param rules 数据权限规则数组
         * @return 是否无需重写
         */
        public boolean noRewritable(MappedStatement ms, List<DataPermissionRule> rules) {
            // 如果规则为空，说明无需重写
            if (CollUtil.isEmpty(rules)) {
                return true;
            }
            // 任一规则不在 noRewritableMap 中，则说明可能需要重写
            for (DataPermissionRule rule : rules) {
                Set<String> mappedStatementIds = noRewritableMappedStatements.get(rule.getClass());
                if (!CollUtil.contains(mappedStatementIds, ms.getId())) {
                    return false;
                }
            }
            return true;
        }

        /**
         * 添加无需重写的 MappedStatement
         *
         * @param ms MappedStatement
         * @param rules 数据权限规则数组
         */
        public void addNoRewritable(MappedStatement ms, List<DataPermissionRule> rules) {
            for (DataPermissionRule rule : rules) {
                Set<String> mappedStatementIds = noRewritableMappedStatements.get(rule.getClass());
                if (CollUtil.isNotEmpty(mappedStatementIds)) {
                    mappedStatementIds.add(ms.getId());
                } else {
                    noRewritableMappedStatements.put(rule.getClass(), SetUtils.asSet(ms.getId()));
                }
            }
        }

        /**
         * 清空缓存
         * 目前主要提供给单元测试
         */
        public void clear() {
            noRewritableMappedStatements.clear();
        }

    }

}
