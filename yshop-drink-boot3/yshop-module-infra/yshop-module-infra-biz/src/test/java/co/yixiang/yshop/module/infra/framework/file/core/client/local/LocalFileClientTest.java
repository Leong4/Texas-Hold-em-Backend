package co.yixiang.yshop.module.infra.framework.file.core.client.local;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class LocalFileClientTest {
    @TempDir Path temp;
    private Path root;
    private LocalFileClient client;

    @BeforeEach
    void setUp() throws Exception {
        root = Files.createDirectory(temp.resolve("storage"));
        LocalFileClientConfig config = new LocalFileClientConfig();
        config.setBasePath(root.toString());
        config.setDomain("https://files.example.test");
        client = new LocalFileClient(7L, config);
        client.init();
    }

    @Test
    void nestedFilesKeepTheirExistingUrlAndRoundTrip() throws Exception {
        assertEquals("https://files.example.test/admin-api/infra/file/7/get/menu/photo.png",
                client.upload(new byte[]{1, 2}, "menu/photo.png", "image/png"));
        assertArrayEquals(new byte[]{1, 2}, client.getContent("menu/photo.png"));
        client.delete("menu/photo.png");
        assertFalse(Files.exists(root.resolve("menu/photo.png")));
    }

    @Test
    void escapesAndRootTargetsNeverReadWriteOrDeleteTheOutsideSentinel() throws Exception {
        Path sentinel = Files.writeString(temp.resolve("sentinel"), "keep");
        for (String path : new String[]{null, "", " ", ".", "..", "../sentinel", "menu/../../sentinel",
                sentinel.toString(), "C:/sentinel", "..\\sentinel", "menu\\photo.png"}) {
            assertThrows(IllegalArgumentException.class, () -> client.upload(new byte[]{9}, path, "text/plain"), path);
            assertThrows(IllegalArgumentException.class, () -> client.getContent(path), path);
            assertThrows(IllegalArgumentException.class, () -> client.delete(path), path);
        }
        assertEquals("keep", Files.readString(sentinel));
        assertTrue(Files.isDirectory(root));
    }

    @Test
    void symlinkParentsAndLeavesAreRejectedForEveryOperation() throws Exception {
        Path outside = Files.createDirectory(temp.resolve("outside"));
        Path sentinel = Files.writeString(outside.resolve("sentinel"), "keep");
        Files.createSymbolicLink(root.resolve("redirect"), outside);
        Files.createSymbolicLink(root.resolve("linked-file"), sentinel);
        for (String path : new String[]{"redirect/sentinel", "redirect/new", "linked-file"}) {
            assertThrows(IllegalArgumentException.class, () -> client.upload(new byte[]{9}, path, "text/plain"));
            assertThrows(IllegalArgumentException.class, () -> client.getContent(path));
            assertThrows(IllegalArgumentException.class, () -> client.delete(path));
        }
        assertEquals("keep", Files.readString(sentinel));
        assertFalse(Files.exists(outside.resolve("new")));
    }

    @Test
    void deletingAStorageDirectoryNeverRecursivelyRemovesItsFiles() throws Exception {
        Files.createDirectory(root.resolve("menu"));
        Files.writeString(root.resolve("menu/photo"), "keep");
        assertThrows(IllegalArgumentException.class, () -> client.delete("menu"));
        assertEquals("keep", Files.readString(root.resolve("menu/photo")));
    }
}
