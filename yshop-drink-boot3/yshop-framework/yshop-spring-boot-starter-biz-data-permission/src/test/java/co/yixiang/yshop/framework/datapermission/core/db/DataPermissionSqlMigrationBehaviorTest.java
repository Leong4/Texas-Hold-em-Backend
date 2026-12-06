package co.yixiang.yshop.framework.datapermission.core.db;

import co.yixiang.yshop.framework.datapermission.core.rule.DataPermissionRule;
import co.yixiang.yshop.framework.datapermission.core.rule.DataPermissionRuleFactory;
import net.sf.jsqlparser.expression.Alias;
import net.sf.jsqlparser.expression.Expression;
import net.sf.jsqlparser.expression.LongValue;
import net.sf.jsqlparser.expression.operators.relational.EqualsTo;
import net.sf.jsqlparser.schema.Column;
import org.apache.ibatis.builder.StaticSqlSource;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.mapping.SqlCommandType;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Actual parser and synthetic rows in H2 by default or identity-checked isolated MySQL on explicit opt-in. */
class DataPermissionSqlMigrationBehaviorTest {
    private static final String JDBC_URL_PROPERTY = "permission.audit.jdbc-url";
    private static final String EXPECTED_DATADIR_PROPERTY = "permission.audit.expected-datadir";
    private static final String EXPECTED_SERVER_UUID_PROPERTY = "permission.audit.expected-server-uuid";
    private static final String MYSQL_AUDIT_URL = "jdbc:mysql://127.0.0.1:49406/";

    private Connection database;
    private String mysqlSchema;
    private boolean mysqlAudit;
    private boolean mysqlSchemaCreated;
    private DataPermissionDatabaseInterceptor interceptor;
    private final DataPermissionRule rule = new DataPermissionRule() {
        public Set<String> getTableNames() {
            return Set.of("scope_parent", "scope_child", "key_parent", "key_child", "null_parent", "null_child");
        }
        public Expression getExpression(String table, Alias alias) {
            if ("null_parent".equals(table) || "null_child".equals(table)) return null;
            String scopeColumn = "key_parent".equals(table) ? "parent_scope"
                    : "key_child".equals(table) ? "child_scope" : "shop_id";
            EqualsTo condition = new EqualsTo();
            condition.setLeftExpression(new Column((alias == null ? table : alias.getName()) + "." + scopeColumn));
            condition.setRightExpression(new LongValue(10));
            return condition;
        }
    };

    @BeforeEach
    void preparePrivateRows() throws Exception {
        try {
            String configuredUrl = System.getProperty(JDBC_URL_PROPERTY);
            if (configuredUrl == null || configuredUrl.isBlank()) {
                database = DriverManager.getConnection("jdbc:h2:mem:scope_" + UUID.randomUUID() + ";MODE=MYSQL", "sa", "");
            } else {
                openVerifiedMySql(configuredUrl);
            }
            createPrivateRows();

            DataPermissionRuleFactory factory = new DataPermissionRuleFactory() {
                public List<DataPermissionRule> getDataPermissionRules() { return List.of(rule); }
                public List<DataPermissionRule> getDataPermissionRule(String mappedStatementId) { return List.of(rule); }
            };
            interceptor = new DataPermissionDatabaseInterceptor(factory);
            DataPermissionDatabaseInterceptor.ContextHolder.init(List.of(rule));
        } catch (Exception | Error failure) {
            try {
                cleanupPrivateState();
            } catch (Exception cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
            throw failure;
        }
    }

    @AfterEach
    void cleanPrivateState() throws Exception {
        cleanupPrivateState();
    }

    private void cleanupPrivateState() throws Exception {
        Exception cleanupFailure = null;
        try {
            if (mysqlAudit && mysqlSchemaCreated && mysqlSchema != null && isGeneratedSchema(mysqlSchema)
                    && database != null && !database.isClosed()) {
                try (Statement statement = database.createStatement()) {
                    statement.execute("DROP DATABASE IF EXISTS `" + mysqlSchema + "`");
                }
                mysqlSchemaCreated = false;
                mysqlSchema = null;
            }
        } catch (Exception failure) {
            cleanupFailure = failure;
        } finally {
            DataPermissionDatabaseInterceptor.ContextHolder.clear();
            if (database != null) {
                try {
                    database.close();
                } catch (Exception closeFailure) {
                    if (cleanupFailure == null) {
                        cleanupFailure = closeFailure;
                    } else {
                        cleanupFailure.addSuppressed(closeFailure);
                    }
                } finally {
                    database = null;
                }
            }
            DataPermissionDatabaseInterceptor.ContextHolder.clear();
        }
        if (cleanupFailure != null) {
            throw cleanupFailure;
        }
    }

    private void openVerifiedMySql(String configuredUrl) throws Exception {
        if (!MYSQL_AUDIT_URL.equals(configuredUrl)) {
            throw new IllegalStateException("permission.audit.jdbc-url must exactly match the isolated audit endpoint");
        }
        String expectedDatadir = normalizeAbsolutePath(System.getProperty(EXPECTED_DATADIR_PROPERTY));
        if (expectedDatadir == null) {
            throw new IllegalStateException("permission.audit.expected-datadir must identify the isolated MySQL datadir");
        }
        String expectedServerUuid = normalizeUuid(System.getProperty(EXPECTED_SERVER_UUID_PROPERTY));
        if (expectedServerUuid == null) {
            throw new IllegalStateException("permission.audit.expected-server-uuid must identify the isolated MySQL instance");
        }

        mysqlAudit = true;
        database = DriverManager.getConnection(MYSQL_AUDIT_URL, "root", "");
        try (Statement statement = database.createStatement();
             ResultSet result = statement.executeQuery("SELECT @@port, @@datadir, @@server_uuid")) {
            if (!result.next()
                    || result.getInt(1) != 49406
                    || !expectedDatadir.equals(normalizeAbsolutePath(result.getString(2)))
                    || !expectedServerUuid.equals(normalizeUuid(result.getString(3)))) {
                throw new IllegalStateException("Connected MySQL identity does not match the isolated permission audit instance");
            }
        }
        if (!database.getMetaData().getDatabaseProductName().toLowerCase(Locale.ROOT).contains("mysql")) {
            throw new IllegalStateException("The configured permission audit endpoint is not MySQL");
        }

        mysqlSchema = "river_scope_" + UUID.randomUUID().toString().replace("-", "");
        try (Statement statement = database.createStatement()) {
            statement.execute("CREATE DATABASE `" + mysqlSchema + "`");
            mysqlSchemaCreated = true;
            statement.execute("USE `" + mysqlSchema + "`");
        }
    }

    private void createPrivateRows() throws Exception {
        try (var statement = database.createStatement()) {
            statement.execute("CREATE TABLE scope_parent(id INT PRIMARY KEY, shop_id INT, label VARCHAR(32))");
            statement.execute("CREATE TABLE scope_child(id INT PRIMARY KEY, parent_id INT, shop_id INT)");
            statement.execute("INSERT INTO scope_parent VALUES (1,10,'own'),(2,20,'other'),(3,10,'unmatched')");
            statement.execute("INSERT INTO scope_child VALUES (100,1,10),(200,2,20),(201,1,20)");
            // Distinct scope columns keep USING/NATURAL joins from implicitly matching scopes.
            statement.execute("CREATE TABLE key_parent(id INT PRIMARY KEY, parent_scope INT)");
            statement.execute("CREATE TABLE key_child(id INT PRIMARY KEY, child_scope INT)");
            statement.execute("INSERT INTO key_parent VALUES (1,10),(2,20),(3,10)");
            statement.execute("INSERT INTO key_child VALUES (1,20),(2,10),(3,10)");
            statement.execute("CREATE TABLE free_parent(id INT PRIMARY KEY)");
            statement.execute("CREATE TABLE free_child(id INT PRIMARY KEY)");
            statement.execute("INSERT INTO free_parent VALUES (1)");
            statement.execute("INSERT INTO free_child VALUES (1)");
            statement.execute("CREATE TABLE null_parent(id INT PRIMARY KEY)");
            statement.execute("CREATE TABLE null_child(id INT PRIMARY KEY)");
            statement.execute("INSERT INTO null_parent VALUES (1)");
            statement.execute("INSERT INTO null_child VALUES (1)");
        }
    }

    private static String normalizeAbsolutePath(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            Path path = Path.of(value.trim());
            return path.isAbsolute() ? path.normalize().toString() : null;
        } catch (InvalidPathException invalidPath) {
            return null;
        }
    }

    private static String normalizeUuid(String value) {
        if (value == null || !value.trim().matches("(?i)[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")) {
            return null;
        }
        return value.trim().toLowerCase(Locale.ROOT);
    }

    private static boolean isGeneratedSchema(String schema) {
        return schema.matches("river_scope_[0-9a-f]{32}");
    }

    @Test
    void orAndUnionCannotExposeOtherScopeRows() throws Exception {
        assertEquals(List.of(1), query("SELECT id FROM scope_parent WHERE id=1 OR id=2"));
        assertEquals(List.of(1), query("SELECT id FROM scope_parent WHERE id=1 UNION ALL SELECT id FROM scope_parent WHERE id=2"));
    }

    @Test
    void cteFiltersTheUnderlyingTable() throws Exception {
        assertEquals(List.of(1,3), query("WITH owned AS (SELECT id FROM scope_parent) SELECT id FROM owned ORDER BY id"));
    }

    @Test
    void existsAndSelectSubqueriesApplyTheirOwnScope() throws Exception {
        assertEquals(List.of(), query("SELECT p.id FROM scope_parent p WHERE EXISTS (SELECT 1 FROM scope_child c WHERE c.parent_id=p.id AND c.id=201)"));
        assertEquals(List.of(1), query("SELECT (SELECT COUNT(*) FROM scope_child c WHERE c.parent_id=p.id) FROM scope_parent p WHERE p.id=1"));
    }

    @Test
    void leftJoinPreservesUnmatchedOwnRowsAndExcludesForeignChildren() throws Exception {
        assertEquals(List.of(1,3), query("SELECT p.id FROM scope_parent p LEFT JOIN scope_child c ON p.id=c.parent_id ORDER BY p.id"));
    }

    @Test
    void rightJoinAfterLeftJoinFiltersThePriorMainTableAndKeepsRightRows() throws Exception {
        try (var statement = database.createStatement()) {
            statement.execute("INSERT INTO scope_child VALUES (1,2,10)");
        }

        String sql = rewrite("SELECT p.id AS p_id, r.id AS r_id FROM scope_parent p "
                + "LEFT JOIN scope_child c ON p.id=c.parent_id "
                + "RIGHT JOIN scope_parent r ON c.id=r.id ORDER BY r.id");
        List<Integer> rightIds = new ArrayList<>();
        try (var statement = database.createStatement(); var rows = statement.executeQuery(sql)) {
            while (rows.next()) {
                assertNull(rows.getObject(1), "out-of-scope prior-side rows must be filtered in the RIGHT JOIN condition");
                rightIds.add(rows.getInt(2));
            }
        }
        assertEquals(List.of(1,3), rightIds, "in-scope right-side rows must remain present");
    }

    @Test
    void crossJoinFiltersBothProtectedTables() throws Exception {
        String sql = rewrite("SELECT p.id AS p_id, c.id AS c_id FROM scope_parent p "
                + "CROSS JOIN scope_child c ORDER BY p.id,c.id");
        List<String> visible = new ArrayList<>();
        try (var statement = database.createStatement(); var rows = statement.executeQuery(sql)) {
            while (rows.next()) {
                visible.add(rows.getInt("p_id") + ":" + rows.getInt("c_id"));
            }
        }
        assertEquals(List.of("1:100", "3:100"), visible,
                "a CROSS JOIN must keep only rows whose parent and child are both in scope");
    }

    @Test
    void commaJoinFollowedByInnerJoinKeepsEveryPriorTableScoped() throws Exception {
        String sql = rewrite("SELECT p.id AS p_id, c.id AS c_id, d.id AS d_id "
                + "FROM scope_parent p, scope_child c "
                + "INNER JOIN scope_child d ON d.id=100 ORDER BY p.id,c.id,d.id");
        List<String> visible = new ArrayList<>();
        try (var statement = database.createStatement(); var rows = statement.executeQuery(sql)) {
            while (rows.next()) {
                visible.add(rows.getInt("p_id") + ":" + rows.getInt("c_id") + ":" + rows.getInt("d_id"));
            }
        }
        assertEquals(List.of("1:100:100", "3:100:100"), visible,
                "the INNER JOIN must not discard the pending scope predicate for the prior comma-joined child");
    }

    @Test
    void bareJoinWithoutOnFiltersBothProtectedTables() throws Exception {
        assertEquals(List.of("1:100", "3:100"), queryPairs("SELECT p.id, c.id FROM scope_parent p "
                + "JOIN scope_child c ORDER BY p.id,c.id"));
    }

    @Test
    void innerJoinWithoutOnKeepsBothProtectedTablesScoped() throws Exception {
        assertEquals(List.of("1:100", "3:100"), queryPairs("SELECT p.id, c.id FROM scope_parent p "
                + "INNER JOIN scope_child c ORDER BY p.id,c.id"));
    }

    @Test
    void bareJoinUsingFiltersBothDistinctScopeColumns() throws Exception {
        assertEquals(List.of("3:3"), queryPairs("SELECT p.id, c.id FROM key_parent p "
                + "JOIN key_child c USING (id) ORDER BY p.id"));
    }

    @Test
    void innerJoinUsingFiltersBothDistinctScopeColumns() throws Exception {
        assertEquals(List.of("3:3"), queryPairs("SELECT p.id, c.id FROM key_parent p "
                + "INNER JOIN key_child c USING (id) ORDER BY p.id"));
    }

    @Test
    void naturalJoinWithDistinctScopeColumnsFiltersBothTables() throws Exception {
        assertEquals(List.of("3:3"), queryPairs("SELECT p.id, c.id FROM key_parent p "
                + "NATURAL JOIN key_child c ORDER BY p.id"));
    }

    @Test
    void protectedLeftUsingJoinFailsClosed() {
        assertUnsupportedScopedJoin("SELECT p.id, c.id FROM key_parent p LEFT JOIN key_child c USING (id)");
    }

    @Test
    void protectedLeftNaturalJoinFailsClosed() {
        assertUnsupportedScopedJoin("SELECT p.id, c.id FROM key_parent p NATURAL LEFT JOIN key_child c");
    }

    @Test
    void protectedRightUsingJoinFailsClosed() {
        assertUnsupportedScopedJoin("SELECT p.id, c.id FROM key_parent p RIGHT JOIN key_child c USING (id)");
    }

    @Test
    void protectedRightNaturalJoinFailsClosed() {
        assertUnsupportedScopedJoin("SELECT p.id, c.id FROM key_parent p NATURAL RIGHT JOIN key_child c");
    }

    @Test
    void protectedFullJoinFailsClosed() {
        assertUnsupportedScopedJoin("SELECT p.id, c.id FROM key_parent p FULL OUTER JOIN key_child c "
                + "ON p.id=c.id");
    }

    @Test
    void scopedStraightJoinFailsClosedWhenItsJoinTypeIsUnmapped() {
        assertUnsupportedScopedJoin("SELECT p.id, c.id FROM key_parent p STRAIGHT_JOIN key_child c "
                + "ON p.id=c.id");
    }

    @Test
    void unsupportedOuterJoinWithoutMatchingRulesRemainsExecutable() throws Exception {
        String sql = "SELECT p.id, c.id FROM free_parent p LEFT JOIN free_child c USING (id) ORDER BY p.id";
        String rewritten = rewrite(sql);
        assertTrue(rewritten.contains("USING (id)"));
        assertFalse(rewritten.contains("WHERE"));
        assertEquals(List.of("1:1"), queryPairs(sql));
    }

    @Test
    void unsupportedOuterJoinWithRegisteredTablesButNullPredicatesRemainsExecutable() throws Exception {
        String sql = "SELECT p.id, c.id FROM null_parent p LEFT JOIN null_child c USING (id) ORDER BY p.id";
        String rewritten = rewrite(sql);
        assertTrue(rewritten.contains("USING (id)"));
        assertFalse(rewritten.contains("WHERE"));
        assertEquals(List.of("1:1"), queryPairs(sql));
    }

    @Test
    void unscopedFullJoinIsNotRejectedByPermissionInterceptor() {
        String rewritten = rewrite("SELECT p.id, c.id FROM free_parent p FULL OUTER JOIN free_child c "
                + "ON p.id=c.id");
        assertTrue(rewritten.contains("FULL OUTER JOIN"));
        assertFalse(rewritten.contains("WHERE"));
    }

    @Test
    void updateAndDeleteKeepForeignRowsUntouched() throws Exception {
        try (var statement = database.createStatement()) {
            assertEquals(1, statement.executeUpdate(rewrite("UPDATE scope_parent SET label='changed' WHERE id=1 OR id=2")));
            try (var rows = statement.executeQuery("SELECT label FROM scope_parent WHERE id=2")) {
                assertTrue(rows.next()); assertEquals("other", rows.getString(1));
            }
            assertEquals(1, statement.executeUpdate(rewrite("DELETE FROM scope_parent WHERE id=1 OR id=2")));
            try (var rows = statement.executeQuery("SELECT COUNT(*) FROM scope_parent WHERE id=2")) {
                assertTrue(rows.next()); assertEquals(1, rows.getInt(1));
            }
        }
    }

    @Test
    void xorCannotOutrankTheAppendedScopePredicate() throws Exception {
        String sql = rewrite("SELECT id FROM scope_parent WHERE id=1 XOR id=2");
        var select = (net.sf.jsqlparser.statement.select.Select) net.sf.jsqlparser.parser.CCJSqlParserUtil.parse(sql);
        var parsed = (net.sf.jsqlparser.statement.select.PlainSelect) select.getPlainSelect();
        var combined = assertInstanceOf(net.sf.jsqlparser.expression.operators.conditional.AndExpression.class, parsed.getWhere(),
                "the complete XOR expression must be grouped before ANDing the scope");
        assertTrue(combined.getLeftExpression().toString().startsWith("("));
        assertTrue(combined.getLeftExpression().toString().contains(" XOR "));
        assertTrue(combined.getRightExpression().toString().contains("shop_id"));
    }

    @Test
    void parserFailureCannotPoisonNegativeRewriteCache() {
        Configuration configuration = new Configuration();
        MappedStatement mapped = new MappedStatement.Builder(configuration, "synthetic.scope.select",
                new StaticSqlSource(configuration, "SELECT 1"), SqlCommandType.SELECT).build();
        BoundSql malformed = new BoundSql(configuration, "SELECT * FROM (", List.of(), null);
        assertThrows(RuntimeException.class, () -> interceptor.beforeQuery(null, mapped, null, null, null, malformed));
        assertFalse(interceptor.getMappedStatementCache().noRewritable(mapped, List.of(rule)),
                "a failed parse is not proof that the statement has no protected tables");
        BoundSql valid = new BoundSql(configuration, "SELECT id FROM scope_parent ORDER BY id", List.of(), null);
        interceptor.beforeQuery(null, mapped, null, null, null, valid);
        assertTrue(valid.getSql().contains("shop_id"));
        assertTrue(DataPermissionDatabaseInterceptor.ContextHolder.getRules().isEmpty());
    }

    @Test
    void dmlParseFailureDoesNotDisableSubsequentPrepareFiltering() throws Exception {
        for (SqlCommandType type : List.of(SqlCommandType.UPDATE, SqlCommandType.DELETE)) {
            Configuration configuration = new Configuration();
            MappedStatement mapped = new MappedStatement.Builder(configuration, "synthetic.scope." + type.name(),
                    new StaticSqlSource(configuration, "SELECT 1"), type).build();
            BoundSql bad = new BoundSql(configuration, type.name(), List.of(), null);
            var badHandler = configuration.newStatementHandler(null, mapped, null,
                    org.apache.ibatis.session.RowBounds.DEFAULT, null, bad);
            assertThrows(RuntimeException.class, () -> interceptor.beforePrepare(badHandler, null, null));
            assertFalse(interceptor.getMappedStatementCache().noRewritable(mapped, List.of(rule)));
            String sql = type == SqlCommandType.UPDATE
                    ? "UPDATE scope_parent SET label='checked' WHERE id=1 OR id=2"
                    : "DELETE FROM scope_parent WHERE id=1 OR id=2";
            BoundSql valid = new BoundSql(configuration, sql, List.of(), null);
            var handler = configuration.newStatementHandler(null, mapped, null,
                    org.apache.ibatis.session.RowBounds.DEFAULT, null, valid);
            interceptor.beforePrepare(handler, null, null);
            try (var statement = database.createStatement()) {
                assertEquals(1, statement.executeUpdate(valid.getSql()));
            }
            assertTrue(DataPermissionDatabaseInterceptor.ContextHolder.getRules().isEmpty());
        }
        try (var statement = database.createStatement();
             var rows = statement.executeQuery("SELECT label FROM scope_parent WHERE id=2")) {
            assertTrue(rows.next()); assertEquals("other", rows.getString(1));
        }
    }

    @Test
    void dynamicStatementCannotReuseAnUnprotectedSqlDecision() throws Exception {
        Configuration configuration = new Configuration();
        var choice = new org.apache.ibatis.scripting.xmltags.ChooseSqlNode(
                List.of(new org.apache.ibatis.scripting.xmltags.IfSqlNode(
                        new org.apache.ibatis.scripting.xmltags.StaticTextSqlNode("SELECT id FROM scope_parent ORDER BY id"),
                        "protectedTable")),
                new org.apache.ibatis.scripting.xmltags.StaticTextSqlNode("SELECT 999 AS id"));
        var source = new org.apache.ibatis.scripting.xmltags.DynamicSqlSource(configuration, choice);
        MappedStatement mapped = new MappedStatement.Builder(configuration, "synthetic.scope.dynamic", source,
                SqlCommandType.SELECT).build();
        var firstParameters = java.util.Map.of("protectedTable", false);
        BoundSql first = mapped.getBoundSql(firstParameters);
        interceptor.beforeQuery(null, mapped, firstParameters, null, null, first);
        var protectedParameters = java.util.Map.of("protectedTable", true);
        BoundSql next = mapped.getBoundSql(protectedParameters);
        interceptor.beforeQuery(null, mapped, protectedParameters, null, null, next);
        List<Integer> visible = new ArrayList<>();
        try (var statement = database.createStatement(); var rows = statement.executeQuery(next.getSql())) {
            while (rows.next()) visible.add(rows.getInt(1));
        }
        assertEquals(List.of(1,3), visible, "actual BoundSql may change while the mapped statement ID stays the same");
    }

    private String rewrite(String sql) { return interceptor.parserSingle(sql, null); }

    private List<Integer> query(String sql) throws Exception {
        List<Integer> values = new ArrayList<>();
        try (var statement = database.createStatement(); var rows = statement.executeQuery(rewrite(sql))) {
            while (rows.next()) values.add(rows.getInt(1));
        }
        return values;
    }

    private List<String> queryPairs(String sql) throws Exception {
        List<String> values = new ArrayList<>();
        try (var statement = database.createStatement(); var rows = statement.executeQuery(rewrite(sql))) {
            while (rows.next()) values.add(rows.getInt(1) + ":" + rows.getInt(2));
        }
        return values;
    }

    private void assertUnsupportedScopedJoin(String sql) {
        IllegalStateException failure = assertThrows(IllegalStateException.class, () -> rewrite(sql));
        assertEquals("Unsupported join shape for data permission", failure.getMessage());
    }
}
