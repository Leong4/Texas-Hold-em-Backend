package co.yixiang.yshop.module.member.service.contract;

import co.yixiang.yshop.framework.mybatis.core.mapper.BaseMapperX;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.core.config.GlobalConfig;
import com.baomidou.mybatisplus.core.metadata.TableInfo;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.core.toolkit.GlobalConfigUtils;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Exercises the real MyBatis-Plus TableInfo branch through a narrow mapper proxy; no DB is used. */
public class BaseMapperXInsertOrUpdateContractTest {

    private static TableInfo tableInfo;

    @BeforeAll
    static void registerTableInfo() {
        Configuration configuration = new Configuration();
        GlobalConfigUtils.setGlobalConfig(configuration, new GlobalConfig().setDbConfig(new GlobalConfig.DbConfig()));
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(configuration, "synthetic-insert-or-update");
        assistant.setCurrentNamespace(ContractMapper.class.getName());
        tableInfo = TableInfoHelper.initTableInfo(assistant, ContractEntity.class);
    }

    @Test
    void usesAnnotatedPrimaryKeyAndReturnsFalseForNull() {
        assertEquals("id", tableInfo.getKeyProperty());
        assertEquals("id", tableInfo.getKeyColumn());

        ContractEntity entity = new ContractEntity(101L, "synthetic");
        MapperProxy mapper = new MapperProxy(entity.getId(), null, entity);

        assertFalse(mapper.mapper.insertOrUpdate((ContractEntity) null));
        assertEquals(List.of("insertOrUpdate"), mapper.calls);
    }

    @Test
    void insertsWhenTheAnnotatedPrimaryKeyIsAbsent() {
        ContractEntity entity = new ContractEntity(102L, "synthetic-insert");
        MapperProxy mapper = new MapperProxy(entity.getId(), null, entity);

        assertTrue(mapper.mapper.insertOrUpdate(entity));
        assertEquals(List.of("insertOrUpdate", "selectById", "insert"), mapper.calls);
    }

    @Test
    void updatesWhenTheAnnotatedPrimaryKeyAlreadyExists() {
        ContractEntity entity = new ContractEntity(103L, "synthetic-update");
        ContractEntity existing = new ContractEntity(103L, "existing");
        MapperProxy mapper = new MapperProxy(entity.getId(), existing, entity);

        assertTrue(mapper.mapper.insertOrUpdate(entity));
        assertEquals(List.of("insertOrUpdate", "selectById", "updateById"), mapper.calls);
    }

    public interface ContractMapper extends BaseMapperX<ContractEntity> {
    }

    @TableName("contract_mapper_insert_or_update")
    public static class ContractEntity {
        @TableId(value = "id", type = IdType.INPUT)
        private Long id;
        private String label;

        public ContractEntity() {
        }

        ContractEntity(Long id, String label) {
            this.id = id;
            this.label = label;
        }

        public Long getId() {
            return id;
        }

        public void setId(Long id) {
            this.id = id;
        }

        public String getLabel() {
            return label;
        }

        public void setLabel(String label) {
            this.label = label;
        }
    }

    private static final class MapperProxy implements InvocationHandler {
        private final Object selectedRow;
        private final Object entity;
        private final Object expectedId;
        private final List<String> calls = new ArrayList<>();
        private final ContractMapper mapper;
        private int insertOrUpdateDepth;

        private MapperProxy(Object expectedId, Object selectedRow, Object entity) {
            this.expectedId = expectedId;
            this.selectedRow = selectedRow;
            this.entity = entity;
            this.mapper = (ContractMapper) Proxy.newProxyInstance(
                    ContractMapper.class.getClassLoader(), new Class<?>[]{ContractMapper.class}, this);
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            if (method.getDeclaringClass() == Object.class) {
                return switch (method.getName()) {
                    case "equals" -> proxy == args[0];
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "toString" -> "synthetic-contract-mapper";
                    default -> throw new AssertionError("Unexpected Object method: " + method.getName());
                };
            }
            if (method.isDefault()) {
                if (method.getName().equals("insertOrUpdate")) {
                    if (insertOrUpdateDepth > 0) {
                        throw new AssertionError("insertOrUpdate recursively re-entered the mapper");
                    }
                    insertOrUpdateDepth++;
                    calls.add(method.getName());
                    try {
                        return InvocationHandler.invokeDefault(proxy, method, args);
                    } finally {
                        insertOrUpdateDepth--;
                    }
                }
                return InvocationHandler.invokeDefault(proxy, method, args);
            }
            switch (method.getName()) {
                case "selectById" -> {
                    calls.add(method.getName());
                    if (!Objects.equals(expectedId, args[0])) {
                        throw new AssertionError("insertOrUpdate did not use the annotated primary key");
                    }
                    return selectedRow;
                }
                case "insert" -> {
                    calls.add(method.getName());
                    if (args[0] != entity) {
                        throw new AssertionError("insert received a different entity");
                    }
                    return 1;
                }
                case "updateById" -> {
                    calls.add(method.getName());
                    if (args[0] != entity) {
                        throw new AssertionError("updateById received a different entity");
                    }
                    return 1;
                }
                default -> throw new AssertionError("Unexpected mapper call: " + method.getName());
            }
        }
    }
}
