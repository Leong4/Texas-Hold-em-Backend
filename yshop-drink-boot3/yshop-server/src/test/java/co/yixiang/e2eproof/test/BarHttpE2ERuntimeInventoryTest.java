package co.yixiang.e2eproof.test;

import com.alibaba.druid.pool.DruidDataSource;
import com.alibaba.druid.pool.DruidPooledConnection;
import com.baomidou.dynamic.datasource.DynamicRoutingDataSource;
import com.baomidou.dynamic.datasource.ds.ItemDataSource;
import org.redisson.api.RedissonClient;
import org.redisson.Redisson;
import org.redisson.command.CommandAsyncExecutor;
import org.redisson.config.Config;
import org.redisson.reactive.CommandReactiveExecutor;
import org.redisson.client.codec.StringCodec;
import org.redisson.client.protocol.RedisCommand;
import org.redisson.misc.CompletableFutureWrapper;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletionStage;
import org.redisson.spring.data.connection.RedissonConnectionFactory;
import org.redisson.spring.data.connection.RedissonReactiveRedisConnection;
import org.springframework.data.redis.connection.ReactiveRedisConnection;
import org.springframework.data.redis.connection.ReactiveRedisConnectionFactory;
import org.springframework.data.redis.connection.ReactiveServerCommands;
import reactor.core.publisher.Mono;
import java.lang.reflect.Field;
import org.springframework.jdbc.datasource.LazyConnectionDataSourceProxy;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.SqlSessionFactory;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.cache.RedisCacheWriter;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.connection.RedisServerCommands;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.Map;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class BarHttpE2ERuntimeInventoryTest {
    private static final String UUID = "11111111-1111-1111-1111-111111111111";
    private static final String SCHEMA = "river_http_e2e_20261107";

    private static DruidDataSource source(String schema) throws Exception {
        DruidDataSource source = mock(DruidDataSource.class);
        DruidPooledConnection connection = mock(DruidPooledConnection.class);
        Statement statement = mock(Statement.class);
        ResultSet result = mock(ResultSet.class);
        when(source.getConnection()).thenReturn(connection);
        when(connection.createStatement()).thenReturn(statement);
        when(statement.executeQuery("SELECT @@port,@@datadir,@@server_uuid,DATABASE()")).thenReturn(result);
        when(result.next()).thenReturn(true);
        when(result.getInt(1)).thenReturn(49406);
        when(result.getString(2)).thenReturn(directory());
        when(result.getString(3)).thenReturn(UUID);
        when(result.getString(4)).thenReturn(schema);
        return source;
    }

    private static RedisConnectionFactory redis(int database) throws Exception {
        RedissonConnectionFactory factory = mock(RedissonConnectionFactory.class);
        RedisConnection connection = mock(RedisConnection.class);
        RedisServerCommands commands = mock(RedisServerCommands.class);
        when(factory.getConnection()).thenReturn(connection);
        when(connection.serverCommands()).thenReturn(commands);
        Properties server = new Properties();
        server.setProperty("tcp_port", "55001"); server.setProperty("process_id", "12345");
        server.setProperty("run_id", "a".repeat(40));
        Properties config = new Properties(); config.setProperty("dir", directory());
        when(commands.info("server")).thenReturn(server);
        when(commands.getConfig("dir")).thenReturn(config);
        when(connection.execute(eq("CLIENT"), any(byte[].class))).thenThrow(new UnsupportedOperationException());
        Redisson client = mock(Redisson.class);
        CommandAsyncExecutor executor = mock(CommandAsyncExecutor.class);
        when(client.getCommandExecutor()).thenReturn(executor);
        when(executor.<String, String>readAsync(isNull(String.class), same(StringCodec.INSTANCE),
                org.mockito.ArgumentMatchers.<RedisCommand<String>>argThat(command -> command.getName().equals("CLIENT") && command.getSubName().equals("INFO"))))
                .thenReturn(new CompletableFutureWrapper<String>("id=1 db=" + database + " flags=N"));
        Config nativeConfig = new Config();
        nativeConfig.useSingleServer().setAddress("redis://127.0.0.1:55001").setDatabase(database);
        when(client.getConfig()).thenReturn(nativeConfig);
        when(connection.getNativeConnection()).thenReturn(client);
        var reactiveConnection = reactive(database);
        when(factory.getReactiveConnection()).thenReturn(reactiveConnection);
        return factory;
    }

    private static RedissonReactiveRedisConnection reactive(int database) throws Exception {
        RedissonReactiveRedisConnection connection = mock(RedissonReactiveRedisConnection.class);
        ReactiveServerCommands commands = mock(ReactiveServerCommands.class);
        when(connection.serverCommands()).thenReturn(commands);
        Properties server = new Properties();
        server.setProperty("tcp_port", "55001"); server.setProperty("process_id", "12345");
        server.setProperty("run_id", "a".repeat(40));
        Properties config = new Properties(); config.setProperty("dir", directory());
        when(commands.info("server")).thenReturn(Mono.just(server));
        when(commands.getConfig("dir")).thenReturn(Mono.just(config));
        CommandReactiveExecutor executor = mock(CommandReactiveExecutor.class);
        when(executor.<String, String>readAsync(isNull(String.class), same(StringCodec.INSTANCE),
                org.mockito.ArgumentMatchers.<RedisCommand<String>>argThat(command -> command.getName().equals("CLIENT") && command.getSubName().equals("INFO"))))
                .thenReturn(new CompletableFutureWrapper<String>("id=1 db=" + database + " flags=N"));
        when(executor.<String>reactive(any())).thenAnswer(call -> {
            Callable<CompletionStage<String>> callback = call.getArgument(0);
            return Mono.fromCompletionStage(callback.call());
        });
        Field field = RedissonReactiveRedisConnection.class.getSuperclass().getDeclaredField("executorService");
        field.setAccessible(true); field.set(connection, executor);
        when(connection.closeLater()).thenReturn(Mono.empty());
        return connection;
    }

    private static String directory() throws Exception {
        return Path.of(System.getProperty("java.io.tmpdir")).toRealPath().toString();
    }

    private static Map<String, Object> expected() throws Exception {
        return Map.of("jdbc", Map.of("port", 49406, "datadir", directory(), "server_uuid", UUID, "database", SCHEMA),
                "redis", Map.of("port", 55001, "pid", 12345, "run_id", "a".repeat(40), "dir", directory(), "database", 15));
    }

    private static GenericApplicationContext context(DataSource source, RedisConnectionFactory factory) {
        GenericApplicationContext context = new GenericApplicationContext();
        context.getBeanFactory().registerSingleton("dataSource", source);
        context.getBeanFactory().registerSingleton("redisFactory", factory);
        context.refresh();
        return context;
    }

    @Test
    void coversMybatisTransactionTemplateAndCacheActualReferences() throws Exception {
        DruidDataSource source = source(SCHEMA);
        RedisConnectionFactory factory = redis(15);
        try (var context = context(source, factory)) {
            SqlSessionFactory session = mock(SqlSessionFactory.class);
            Configuration configuration = new Configuration();
            configuration.setEnvironment(new Environment("fixture", new JdbcTransactionFactory(), source));
            when(session.getConfiguration()).thenReturn(configuration);
            context.getBeanFactory().registerSingleton("sessionFactory", session);
            context.getBeanFactory().registerSingleton("txManager", new DataSourceTransactionManager(source));
            context.getBeanFactory().registerSingleton("template", new StringRedisTemplate(factory));
            RedisCacheManager cache = RedisCacheManager.builder(RedisCacheWriter.nonLockingRedisCacheWriter(factory))
                    .cacheDefaults(RedisCacheConfiguration.defaultCacheConfig()).build();
            context.getBeanFactory().registerSingleton("cache", cache);
            var snapshot = new BarHttpE2ERuntimeInventory(context).read();
            BarHttpE2ERuntimeInventory.requireMatches(snapshot, expected());
            Map<?, ?> bindings = (Map<?, ?>) snapshot.get("bindings");
            assertEquals(bindings.get("datasource/dataSource"), bindings.get("mybatis/sessionFactory"));
            assertEquals(bindings.get("datasource/dataSource"), bindings.get("transaction/txManager"));
            assertEquals(bindings.get("redis-factory/redisFactory"), bindings.get("cache/cache"));
            assertEquals(bindings.get("redis-factory/redisFactory"), bindings.get("redis-template/template"));
            verify(source.getConnection()).setReadOnly(true);
            verify(factory.getConnection(), never()).execute(eq("CLIENT"), any(byte[].class));
            Redisson nativeClient = (Redisson) factory.getConnection().getNativeConnection();
            verify(nativeClient.getCommandExecutor()).<String, String>readAsync(isNull(String.class), same(StringCodec.INSTANCE),
                    org.mockito.ArgumentMatchers.<RedisCommand<String>>argThat(command -> command.getName().equals("CLIENT") && command.getSubName().equals("INFO")));
            var reactiveConnection = factory instanceof ReactiveRedisConnectionFactory reactiveFactory ? reactiveFactory.getReactiveConnection() : null;
            assertNotNull(reactiveConnection);
            Field executorField = RedissonReactiveRedisConnection.class.getSuperclass().getDeclaredField("executorService");
            executorField.setAccessible(true);
            CommandReactiveExecutor executor = (CommandReactiveExecutor) executorField.get(reactiveConnection);
            verify(executor).<String, String>readAsync(isNull(String.class), same(StringCodec.INSTANCE),
                    org.mockito.ArgumentMatchers.<RedisCommand<String>>argThat(command -> command.getName().equals("CLIENT") && command.getSubName().equals("INFO")));
        }
    }

    @Test
    void alternateRoutingDatasourceCannotHideBehindCorrectPrimary() throws Exception {
        DynamicRoutingDataSource routing = mock(DynamicRoutingDataSource.class);
        DruidDataSource primary = source(SCHEMA), alternate = source("different_fixture");
        var connection = primary.getConnection();
        when(routing.getConnection()).thenReturn(connection);
        when(routing.getDataSources()).thenReturn(Map.of("master", primary, "alternate", alternate));
        when(routing.getGroupDataSources()).thenReturn(Map.of());
        try (var context = context(routing, redis(15))) {
            var snapshot = new BarHttpE2ERuntimeInventory(context).read();
            assertEquals(3, ((Map<?, ?>) snapshot.get("jdbc")).size());
            assertThrows(IllegalStateException.class, () -> BarHttpE2ERuntimeInventory.requireMatches(snapshot, expected()));
        }
    }

    @Test
    void hiddenTransactionPoolIsIndependentlyChecked() throws Exception {
        try (var context = context(source(SCHEMA), redis(15))) {
            context.getBeanFactory().registerSingleton("hiddenTx", new DataSourceTransactionManager(source("different_fixture")));
            var snapshot = new BarHttpE2ERuntimeInventory(context).read();
            assertThrows(IllegalStateException.class, () -> BarHttpE2ERuntimeInventory.requireMatches(snapshot, expected()));
        }
    }

    @Test
    void hiddenCacheFactoryAndActualSelectedRedisDatabaseAreChecked() throws Exception {
        try (var context = context(source(SCHEMA), redis(15))) {
            RedisCacheManager cache = RedisCacheManager.builder(RedisCacheWriter.nonLockingRedisCacheWriter(redis(0))).build();
            context.getBeanFactory().registerSingleton("hiddenCache", cache);
            var snapshot = new BarHttpE2ERuntimeInventory(context).read();
            assertEquals(4, ((Map<?, ?>) snapshot.get("redis")).size());
            assertThrows(IllegalStateException.class, () -> BarHttpE2ERuntimeInventory.requireMatches(snapshot, expected()));
        }
    }

    @Test
    void eachReadRebuildsInventoryRatherThanReusingAFormerSuccess() throws Exception {
        try (var context = context(source(SCHEMA), redis(15))) {
            var inventory = new BarHttpE2ERuntimeInventory(context);
            BarHttpE2ERuntimeInventory.requireMatches(inventory.read(), expected());
            context.getBeanFactory().registerSingleton("laterPool", source("different_fixture"));
            assertThrows(IllegalStateException.class, () -> BarHttpE2ERuntimeInventory.requireMatches(inventory.read(), expected()));
        }
    }

    @Test
    void unknownDatasourceAndMissingStoresFailClosed() throws Exception {
        DataSource unknown = mock(DataSource.class);
        try (var context = context(unknown, redis(15))) {
            assertThrows(IllegalStateException.class, () -> new BarHttpE2ERuntimeInventory(context).read());
            verifyNoInteractions(unknown);
        }
        try (var context = new GenericApplicationContext()) {
            context.refresh();
            assertThrows(IllegalStateException.class, () -> new BarHttpE2ERuntimeInventory(context).read());
        }
    }
    @Test
    void parentContextCannotHideAdditionalStorageBeans() throws Exception {
        try (var parent = new GenericApplicationContext(); var child = new GenericApplicationContext(parent)) {
            parent.refresh();
            child.getBeanFactory().registerSingleton("localPool", source(SCHEMA));
            child.getBeanFactory().registerSingleton("localRedis", redis(15));
            child.refresh();
            assertThrows(IllegalStateException.class, () -> new BarHttpE2ERuntimeInventory(child).read());
        }
    }

    @Test
    void itemEffectiveDelegateIsNotReplacedByItsRealSourceLabel() throws Exception {
        DruidDataSource primary = source(SCHEMA), alternate = source("different_fixture");
        DynamicRoutingDataSource delegate = mock(DynamicRoutingDataSource.class);
        var connection = primary.getConnection();
        when(delegate.getConnection()).thenReturn(connection);
        when(delegate.getDataSources()).thenReturn(Map.of("master", primary, "alternate", alternate));
        when(delegate.getGroupDataSources()).thenReturn(Map.of());
        ItemDataSource item = mock(ItemDataSource.class);
        when(item.getConnection()).thenReturn(connection);
        when(item.getRealDataSource()).thenReturn(primary);
        when(item.getDataSource()).thenReturn(delegate);
        try (var context = context(item, redis(15))) {
            var snapshot = new BarHttpE2ERuntimeInventory(context).read();
            assertThrows(IllegalStateException.class, () -> BarHttpE2ERuntimeInventory.requireMatches(snapshot, expected()));
        }
    }

    @Test
    void lazyReadOnlyDelegateCannotBeHiddenByCorrectDefaultTarget() throws Exception {
        DruidDataSource primary = source(SCHEMA), alternate = source("different_fixture");
        LazyConnectionDataSourceProxy proxy = mock(LazyConnectionDataSourceProxy.class);
        var connection = primary.getConnection();
        when(proxy.getConnection()).thenReturn(connection);
        when(proxy.getTargetDataSource()).thenReturn(primary);
        Field field = LazyConnectionDataSourceProxy.class.getDeclaredField("readOnlyDataSource");
        field.setAccessible(true); field.set(proxy, alternate);
        try (var context = context(proxy, redis(15))) {
            var snapshot = new BarHttpE2ERuntimeInventory(context).read();
            assertThrows(IllegalStateException.class, () -> BarHttpE2ERuntimeInventory.requireMatches(snapshot, expected()));
        }
    }

    @Test
    void unknownRedisFactoryIsRejectedBeforeItsConnectionIsOpened() throws Exception {
        RedisConnectionFactory unknown = mock(RedisConnectionFactory.class);
        RedisConnection connection = redis(15).getConnection();
        when(unknown.getConnection()).thenReturn(connection);
        try (var context = context(source(SCHEMA), unknown)) {
            assertThrows(IllegalStateException.class, () -> new BarHttpE2ERuntimeInventory(context).read());
            verify(unknown, never()).getConnection();
        }
    }

    @Test
    void actualReactiveRedisDatabaseIsNotInferredFromBlockingConnection() throws Exception {
        RedissonConnectionFactory factory = (RedissonConnectionFactory) redis(15);
        RedissonReactiveRedisConnection wrong = reactive(0);
        when(factory.getReactiveConnection()).thenReturn(wrong);
        try (var context = context(source(SCHEMA), factory)) {
            var snapshot = new BarHttpE2ERuntimeInventory(context).read();
            assertThrows(IllegalStateException.class, () -> BarHttpE2ERuntimeInventory.requireMatches(snapshot, expected()));
        }
    }

    @Test
    void configuredPoolInitializationSqlIsRejectedBeforeConnectionAccess() throws Exception {
        DruidDataSource source = source(SCHEMA);
        when(source.getConnectionInitSqls()).thenReturn(java.util.List.of("SET @synthetic_probe=1"));
        try (var context = context(source, redis(15))) {
            assertThrows(IllegalStateException.class, () -> new BarHttpE2ERuntimeInventory(context).read());
            verify(source, never()).getConnection();
        }
    }
    @Test
    void wrapperCannotOpenAChildPoolBeforeItsInitSqlIsRejected() throws Exception {
        DruidDataSource leaf = source(SCHEMA);
        when(leaf.getConnectionInitSqls()).thenReturn(java.util.List.of("SET @synthetic_probe=1"));
        DynamicRoutingDataSource wrapper = mock(DynamicRoutingDataSource.class);
        when(wrapper.getConnection()).thenAnswer(call -> leaf.getConnection());
        when(wrapper.getDataSources()).thenReturn(Map.of("master", leaf));
        when(wrapper.getGroupDataSources()).thenReturn(Map.of());
        try (var context = context(wrapper, redis(15))) {
            assertThrows(IllegalStateException.class, () -> new BarHttpE2ERuntimeInventory(context).read());
            verify(wrapper, never()).getConnection();
            verify(leaf, never()).getConnection();
        }
    }

    @Test
    void wrapperCycleIsRejectedBeforeAnyConnectionAccess() throws Exception {
        DruidDataSource leaf = source(SCHEMA);
        LazyConnectionDataSourceProxy wrapper = mock(LazyConnectionDataSourceProxy.class);
        var connection = leaf.getConnection();
        when(wrapper.getConnection()).thenReturn(connection);
        when(wrapper.getTargetDataSource()).thenReturn(wrapper);
        try (var context = context(wrapper, redis(15))) {
            assertThrows(IllegalStateException.class, () -> new BarHttpE2ERuntimeInventory(context).read());
            verify(wrapper, never()).getConnection();
        }
    }
}
