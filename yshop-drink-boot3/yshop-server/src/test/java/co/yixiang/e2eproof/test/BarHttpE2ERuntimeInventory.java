package co.yixiang.e2eproof.test;

import com.alibaba.druid.pool.DruidDataSource;
import com.baomidou.dynamic.datasource.DynamicRoutingDataSource;
import com.baomidou.dynamic.datasource.ds.ItemDataSource;
import com.zaxxer.hikari.HikariDataSource;
import org.apache.ibatis.session.SqlSessionFactory;
import org.redisson.api.RedissonClient;
import org.redisson.Redisson;
import java.util.concurrent.TimeUnit;
import org.redisson.spring.data.connection.RedissonConnectionFactory;
import org.springframework.beans.factory.ListableBeanFactory;
import org.springframework.beans.factory.HierarchicalBeanFactory;
import org.springframework.data.redis.connection.ReactiveRedisConnection;
import org.redisson.spring.data.connection.RedissonReactiveRedisConnection;
import org.redisson.reactive.CommandReactiveExecutor;
import org.redisson.client.codec.StringCodec;
import org.redisson.client.protocol.RedisCommand;
import java.time.Duration;
import org.springframework.cache.CacheManager;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.connection.ReactiveRedisConnectionFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.RedisOperations;
import org.springframework.data.redis.core.ReactiveRedisOperations;
import org.springframework.data.redis.core.ReactiveRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.LazyConnectionDataSourceProxy;
import org.springframework.jdbc.datasource.TransactionAwareDataSourceProxy;
import org.springframework.transaction.PlatformTransactionManager;

import javax.sql.DataSource;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.TreeMap;
import java.util.Set;
import java.util.Collections;

/** Test-only inventory for the frozen sandboxed fixture, not arbitrary startup configurations.
 * Bean/pool initialization can have side effects; the OS boundary must precede refresh. */
final class BarHttpE2ERuntimeInventory {
    private final ListableBeanFactory beans;
    private final Map<DataSource, String> jdbcIds = new IdentityHashMap<>();
    private final Set<DataSource> activeJdbc = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Map<RedisConnectionFactory, String> redisIds = new IdentityHashMap<>();
    private final Map<Object, String> nativeRedisIds = new IdentityHashMap<>();
    private final Map<String, String> bindings = new TreeMap<>();
    private final Map<String, Object> jdbc = new TreeMap<>();
    private final Map<String, Object> redis = new TreeMap<>();

    BarHttpE2ERuntimeInventory(ListableBeanFactory beans) {
        this.beans = Objects.requireNonNull(beans);
    }

    synchronized Map<String, Object> read() throws Exception {
        if (beans instanceof HierarchicalBeanFactory hierarchy && hierarchy.getParentBeanFactory() != null) throw rejected();
        jdbcIds.clear(); activeJdbc.clear(); redisIds.clear(); nativeRedisIds.clear(); bindings.clear(); jdbc.clear(); redis.clear();
        for (var bean : sorted(DataSource.class).entrySet()) jdbc("datasource/" + bean.getKey(), bean.getValue());
        for (var bean : sorted(SqlSessionFactory.class).entrySet()) {
            jdbc("mybatis/" + bean.getKey(), bean.getValue().getConfiguration().getEnvironment().getDataSource());
        }
        for (var bean : sorted(JdbcTemplate.class).entrySet()) jdbc("jdbc/" + bean.getKey(), bean.getValue().getDataSource());
        for (var bean : sorted(NamedParameterJdbcTemplate.class).entrySet()) {
            if (!(bean.getValue().getJdbcOperations() instanceof JdbcTemplate template)) throw rejected();
            jdbc("named-jdbc/" + bean.getKey(), template.getDataSource());
        }
        for (var bean : sorted(PlatformTransactionManager.class).entrySet()) {
            if (!(bean.getValue() instanceof DataSourceTransactionManager manager)) throw rejected();
            jdbc("transaction/" + bean.getKey(), manager.getDataSource());
        }
        for (var bean : sorted(RedisConnectionFactory.class).entrySet()) redis("redis-factory/" + bean.getKey(), bean.getValue());
        for (var bean : sorted(ReactiveRedisConnectionFactory.class).entrySet()) {
            if (!(bean.getValue() instanceof RedisConnectionFactory factory)) throw rejected();
            redis("reactive-factory/" + bean.getKey(), factory);
        }
        for (var bean : sorted(RedisOperations.class).entrySet()) {
            if (!(bean.getValue() instanceof RedisTemplate template)) throw rejected();
            redis("redis-template/" + bean.getKey(), template.getConnectionFactory());
        }
        for (var bean : sorted(ReactiveRedisOperations.class).entrySet()) {
            if (!(bean.getValue() instanceof ReactiveRedisTemplate template)
                    || !(template.getConnectionFactory() instanceof RedisConnectionFactory factory)) throw rejected();
            redis("reactive-template/" + bean.getKey(), factory);
        }
        for (var bean : sorted(CacheManager.class).entrySet()) {
            String type = bean.getValue().getClass().getName();
            if (!(type.equals(RedisCacheManager.class.getName()) || type.equals("co.yixiang.yshop.framework.redis.core.TimeoutRedisCacheManager"))) throw rejected();
            Object writer = field(RedisCacheManager.class, "cacheWriter", bean.getValue());
            if (!writer.getClass().getName().equals("org.springframework.data.redis.cache.DefaultRedisCacheWriter")) throw rejected();
            Object factory = field(writer.getClass(), "connectionFactory", writer);
            if (!(factory instanceof RedisConnectionFactory connectionFactory)) throw rejected();
            redis("cache/" + bean.getKey(), connectionFactory);
        }
        for (var bean : sorted(RedissonClient.class).entrySet()) {
            String existing = nativeRedisIds.get(bean.getValue());
            if (existing != null) bindings.put("redisson/" + bean.getKey(), existing);
            else {
                // Adapter uses the actual client instance; it never constructs another Redis client.
                redis("redisson/" + bean.getKey(), new RedissonConnectionFactory(bean.getValue()));
            }
        }
        if (jdbc.isEmpty() || redis.isEmpty()) throw rejected();
        return Map.of("bindings", new TreeMap<>(bindings), "jdbc", new TreeMap<>(jdbc), "redis", new TreeMap<>(redis));
    }

    static void requireMatches(Map<String, Object> snapshot, Map<String, Object> expected) {
        if (!snapshot.keySet().equals(Set.of("bindings", "jdbc", "redis"))
                || !expected.keySet().equals(Set.of("jdbc", "redis"))) throw rejected();
        for (String kind : new String[]{"jdbc", "redis"}) {
            if (!(snapshot.get(kind) instanceof Map<?, ?> targets) || targets.isEmpty()
                    || !(expected.get(kind) instanceof Map<?, ?> tuple)) throw rejected();
            Set<String> fields = kind.equals("jdbc") ? Set.of("port", "datadir", "server_uuid", "database")
                    : Set.of("port", "pid", "run_id", "dir", "database");
            if (!tuple.keySet().equals(fields)) throw rejected();
            for (Object target : targets.values()) {
                if (!(target instanceof Map<?, ?> actual)) throw rejected();
                for (String field : fields) if (!Objects.equals(tuple.get(field), actual.get(field))) throw rejected();
            }
        }
    }

    private <T> Map<String, T> sorted(Class<T> type) {
        return new TreeMap<>(beans.getBeansOfType(type));
    }

    private void jdbc(String binding, DataSource source) throws Exception {
        if (source == null) throw rejected();
        String previous = jdbcIds.get(source);
        if (previous != null) {
            if (activeJdbc.contains(source)) throw rejected();
            bindings.put(binding, previous); return;
        }
        boolean known = source.getClass() == DynamicRoutingDataSource.class || source.getClass() == ItemDataSource.class
                || source.getClass() == LazyConnectionDataSourceProxy.class || source.getClass() == TransactionAwareDataSourceProxy.class
                || source.getClass() == DruidDataSource.class || source.getClass() == HikariDataSource.class;
        if (!known) throw rejected();
        if (source instanceof DruidDataSource pool && pool.getConnectionInitSqls() != null && !pool.getConnectionInitSqls().isEmpty()) throw rejected();
        if (source instanceof HikariDataSource pool && pool.getConnectionInitSql() != null && !pool.getConnectionInitSql().isBlank()) throw rejected();
        String id = "jdbc-" + jdbcIds.size();
        jdbcIds.put(source, id);
        bindings.put(binding, id);
        activeJdbc.add(source);
        if (source instanceof DynamicRoutingDataSource routing) {
            if (routing.getDataSources().isEmpty()) throw rejected();
            for (var child : new TreeMap<>(routing.getDataSources()).entrySet()) jdbc(binding + "/route/" + child.getKey(), child.getValue());
            for (var group : new TreeMap<>(routing.getGroupDataSources()).entrySet()) {
                if (group.getValue().getDataSourceMap().isEmpty()) throw rejected();
                for (var child : new TreeMap<>(group.getValue().getDataSourceMap()).entrySet()) jdbc(binding + "/group/" + group.getKey() + "/" + child.getKey(), child.getValue());
            }
        } else if (source instanceof ItemDataSource item) {
            jdbc(binding + "/effective", item.getDataSource());
            jdbc(binding + "/physical", item.getRealDataSource());
        } else if (source instanceof LazyConnectionDataSourceProxy proxy) {
            jdbc(binding + "/target", proxy.getTargetDataSource());
            Object readOnly = field(LazyConnectionDataSourceProxy.class, "readOnlyDataSource", proxy);
            if (readOnly != null) {
                if (!(readOnly instanceof DataSource readOnlySource)) throw rejected();
                jdbc(binding + "/read-only", readOnlySource);
            }
        }
        else if (source instanceof TransactionAwareDataSourceProxy proxy) jdbc(binding + "/target", proxy.getTargetDataSource());
        activeJdbc.remove(source);
        Map<String, Object> actual = new LinkedHashMap<>(readJdbc(source));
        actual.put("class", source.getClass().getName());
        jdbc.put(id, actual);
    }

    static Map<String, Object> readJdbc(DataSource source) throws Exception {
        try (Connection connection = source.getConnection()) {
            connection.setReadOnly(true);
            try (Statement statement = connection.createStatement()) {
                statement.setQueryTimeout(2);
                try (ResultSet result = statement.executeQuery("SELECT @@port,@@datadir,@@server_uuid,DATABASE()")) {
                    if (!result.next()) throw rejected();
                    int port = result.getInt(1);
                    String directory = result.getString(2), uuid = result.getString(3), schema = result.getString(4);
                    if (port < 49152 || port > 65535 || directory == null || uuid == null || schema == null || schema.isBlank()) throw rejected();
                    return Map.of("port", port, "datadir", Path.of(directory).toRealPath().toString(), "server_uuid", uuid, "database", schema);
                }
            }
        }
    }

    private void redis(String binding, RedisConnectionFactory factory) throws Exception {
        if (factory == null || factory.getClass() != RedissonConnectionFactory.class) throw rejected();
        String previous = redisIds.get(factory);
        if (previous != null) {
            bindings.put(binding, previous);
            bindings.put(binding + "/reactive", previous + "-reactive");
            return;
        }
        String id = "redis-" + redisIds.size();
        redisIds.put(factory, id);
        bindings.put(binding, id);
        try (RedisConnection connection = factory.getConnection()) {
            Object nativeClient = connection.getNativeConnection();
            if (!(nativeClient instanceof Redisson client) || !client.getConfig().isSingleConfig()) throw rejected();
            nativeRedisIds.put(nativeClient, id);
            // RedissonConnection.execute is unsupported in the shipped adapter.
            Object selectedClient = client.getCommandExecutor().<String, String>readAsync((String) null,
                    StringCodec.INSTANCE, new RedisCommand<String>("CLIENT", "INFO"))
                    .toCompletableFuture().get(2, TimeUnit.SECONDS);
            Map<String, Object> actual = redisTuple(connection.serverCommands().info("server"),
                    connection.serverCommands().getConfig("dir"), selectedClient);
            actual.put("class", factory.getClass().getName());
            redis.put(id, actual);
        }
        if (!(factory instanceof ReactiveRedisConnectionFactory reactiveFactory)) throw rejected();
        ReactiveRedisConnection connection = reactiveFactory.getReactiveConnection();
        try {
            Object client;
            if (connection.getClass() == RedissonReactiveRedisConnection.class) {
                Object rawExecutor = field(connection.getClass().getSuperclass(), "executorService", connection);
                if (!(rawExecutor instanceof CommandReactiveExecutor executor)) throw rejected();
                client = executor.<String>reactive(() -> executor.readAsync((String) null, StringCodec.INSTANCE,
                        new RedisCommand<String>("CLIENT", "INFO"))).block(Duration.ofSeconds(2));
            } else throw rejected();
            Map<String, Object> actual = redisTuple(connection.serverCommands().info("server").block(Duration.ofSeconds(2)),
                    connection.serverCommands().getConfig("dir").block(Duration.ofSeconds(2)), client);
            actual.put("class", connection.getClass().getName());
            redis.put(id + "-reactive", actual);
            bindings.put(binding + "/reactive", id + "-reactive");
        } finally {
            connection.closeLater().block(Duration.ofSeconds(2));
        }
    }

    private static Map<String, Object> redisTuple(Properties server, Properties config, Object raw) throws Exception {
        String client = raw instanceof byte[] bytes ? new String(bytes, StandardCharsets.UTF_8) : raw instanceof String value ? value : null;
        if (server == null || config == null || client == null) throw rejected();
        String database = null;
        for (String value : client.strip().split("\\s+")) if (value.startsWith("db=")) {
            if (database != null) throw rejected();
            database = value.substring(3);
        }
        int port = Integer.parseInt(server.getProperty("tcp_port"));
        int pid = Integer.parseInt(server.getProperty("process_id"));
        String runId = server.getProperty("run_id");
        if (port < 49152 || port > 65535 || pid <= 0 || runId == null || !runId.matches("[0-9a-f]{40}") || database == null) throw rejected();
        Map<String, Object> actual = new TreeMap<>();
        actual.put("port", port); actual.put("pid", pid); actual.put("run_id", runId);
        actual.put("dir", Path.of(config.getProperty("dir")).toRealPath().toString());
        actual.put("database", Integer.parseInt(database));
        return actual;
    }

    private static Object field(Class<?> type, String name, Object instance) throws Exception {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(instance);
    }

    private static IllegalStateException rejected() {
        return new IllegalStateException("runtime inventory rejected");
    }
}
