package co.yixiang.yshop.module.infra.dal.dataobject.file;

import co.yixiang.yshop.module.infra.framework.file.core.client.FileClientConfig;
import co.yixiang.yshop.module.infra.framework.file.core.client.db.DBFileClientConfig;
import co.yixiang.yshop.module.infra.framework.file.core.client.local.LocalFileClientConfig;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.type.TypeHandlerRegistry;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Synthetic type-handler contract only; no FileClient, database, or network is created. */
class FileConfigDOTypeHandlerContractTest {

    @Test
    void registrySelectedHandlerRoundTripsCurrentLocalConfigType() {
        FileConfigDO.FileClientConfigTypeHandler handler = registrySelectedHandler();
        LocalFileClientConfig original = new LocalFileClientConfig();
        original.setBasePath("/synthetic/files");
        original.setDomain("https://files.example.invalid");

        String json = handler.toJson(original);
        assertTrue(json.contains(LocalFileClientConfig.class.getName()));

        LocalFileClientConfig parsed = assertInstanceOf(LocalFileClientConfig.class, handler.parse(json));
        assertEquals(original.getBasePath(), parsed.getBasePath());
        assertEquals(original.getDomain(), parsed.getDomain());
    }

    @Test
    void supportedConstructorFormsKeepPublicJsonRoundTrip() throws Exception {
        Field configField = FileConfigDO.class.getDeclaredField("config");
        FileConfigDO.FileClientConfigTypeHandler[] handlers = {
                new FileConfigDO.FileClientConfigTypeHandler(),
                new FileConfigDO.FileClientConfigTypeHandler(FileClientConfig.class),
                new FileConfigDO.FileClientConfigTypeHandler(FileClientConfig.class, configField)
        };
        LocalFileClientConfig original = new LocalFileClientConfig();
        original.setBasePath("/synthetic/files");
        original.setDomain("https://files.example.invalid");

        for (FileConfigDO.FileClientConfigTypeHandler handler : handlers) {
            String json = handler.toJson(original);
            LocalFileClientConfig parsed = assertInstanceOf(LocalFileClientConfig.class, handler.parse(json));
            assertEquals(original.getBasePath(), parsed.getBasePath());
            assertEquals(original.getDomain(), parsed.getDomain());
        }
    }

    @Test
    void legacyPackagePrefixesStillResolveSupportedConfigTypes() {
        FileConfigDO.FileClientConfigTypeHandler handler = registrySelectedHandler();

        String localJson = "{\"@class\":\"legacy.infra.file.LocalFileClientConfig\","
                + "\"basePath\":\"/synthetic/legacy\",\"domain\":\"https://legacy.example.invalid\"}";
        LocalFileClientConfig local = assertInstanceOf(LocalFileClientConfig.class, handler.parse(localJson));
        assertEquals("/synthetic/legacy", local.getBasePath());

        String dbJson = "{\"@class\":\"legacy.infra.file.DBFileClientConfig\","
                + "\"domain\":\"https://db.example.invalid\"}";
        DBFileClientConfig db = assertInstanceOf(DBFileClientConfig.class, handler.parse(dbJson));
        assertEquals("https://db.example.invalid", db.getDomain());
    }

    @Test
    void unknownTypeFailureDoesNotExposeOriginalPayload() {
        FileConfigDO.FileClientConfigTypeHandler handler = registrySelectedHandler();
        String sentinel = "SYNTHETIC_FILE_CONFIG_SECRET_SENTINEL";
        String payload = "{\"@class\":\"legacy.infra.file.UnknownConfig\",\"credential\":\"" + sentinel + "\"}";

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class, () -> handler.parse(payload));

        // Regression for the former exception that appended the full configuration payload.
        assertFalse(exception.getMessage().contains(payload));
        assertFalse(exception.getMessage().contains(sentinel));
        org.junit.jupiter.api.Assertions.assertNull(exception.getCause());
        assertEquals(0, exception.getSuppressed().length);
    }

    private static FileConfigDO.FileClientConfigTypeHandler registrySelectedHandler() {
        TypeHandlerRegistry registry = new Configuration().getTypeHandlerRegistry();
        registry.register(FileClientConfig.class, FileConfigDO.FileClientConfigTypeHandler.class);
        return assertInstanceOf(FileConfigDO.FileClientConfigTypeHandler.class,
                registry.getTypeHandler(FileClientConfig.class));
    }

}
