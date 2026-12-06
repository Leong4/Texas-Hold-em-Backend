package co.yixiang.yshop.framework.common.util.cache;

import com.google.common.cache.CacheLoader;
import com.google.common.collect.ImmutableTable;
import com.google.common.collect.MapMaker;
import org.junit.jupiter.api.Test;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class GuavaSecurityCompatibilityTest {
    @Test
    void projectCachePreservesLoadRefreshAndInvalidationWithoutChangingAssets() {
        var loads = new AtomicInteger();
        var cache = CacheUtils.buildCache(Duration.ofMinutes(1), new CacheLoader<String, Integer>() {
            @Override public Integer load(String key) { return loads.incrementAndGet(); }
        });
        assertEquals(1, cache.getUnchecked("synthetic"));
        assertEquals(1, cache.getUnchecked("synthetic"));
        cache.refresh("synthetic");
        assertEquals(2, cache.getUnchecked("synthetic"));
        cache.invalidate("synthetic");
        assertEquals(3, cache.getUnchecked("synthetic"));
        assertEquals(3, loads.get());
    }

    @Test
    void codegenTableAndConcurrentMapKeepExactLongAndNormalSerialization() throws Exception {
        var table = ImmutableTable.of("synthetic", "id", Long.MAX_VALUE);
        assertEquals(Long.MAX_VALUE, table.get("synthetic", "id"));
        Map<String, Long> map = new MapMaker().concurrencyLevel(2).makeMap();
        map.put("synthetic", Long.MAX_VALUE);
        var out = new ByteArrayOutputStream();
        try (var stream = new ObjectOutputStream(out)) { stream.writeObject(map); }
        try (var stream = new ObjectInputStream(new ByteArrayInputStream(out.toByteArray()))) {
            assertEquals(map, stream.readObject());
        }
    }

    @Test
    void compactSetDeclaredSizeCannotExhaustBoundedChildHeap() throws Exception {
        // GHSA-xxph-c9ww-hj94: the adversarial deserialization is confined to a 48MB child JVM.
        var process = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Xmx48m", "-Xss512k", "-cp",
                System.getProperty("surefire.test.class.path", System.getProperty("java.class.path")),
                BoundedDecode.class.getName()).redirectErrorStream(true).start();
        try {
            assertTrue(process.waitFor(10, TimeUnit.SECONDS), "bounded decode timed out");
            assertEquals(0, process.exitValue(), "child must reject truncated input without memory exhaustion");
            assertEquals("BOUNDED_REJECT", new String(process.getInputStream().readAllBytes(),
                    java.nio.charset.StandardCharsets.UTF_8).trim());
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
                assertTrue(process.waitFor(5, TimeUnit.SECONDS));
            }
        }
    }

    public static class BoundedDecode {
        public static void main(String[] args) throws Exception {
            var method = Class.forName("com.google.common.collect.CompactHashSet").getDeclaredMethod("create");
            method.setAccessible(true);
            @SuppressWarnings("unchecked") Set<String> set = (Set<String>) method.invoke(null);
            set.add("synthetic-A");
            var out = new ByteArrayOutputStream();
            try (var stream = new ObjectOutputStream(out)) { stream.writeObject(set); }
            byte[] bytes = out.toByteArray();
            int offset = -1;
            for (int i = 0; i + 6 <= bytes.length; i++) {
                if (bytes[i] == 0x77 && bytes[i + 1] == 4 && ByteBuffer.wrap(bytes, i + 2, 4).getInt() == 1) {
                    if (offset != -1) throw new IllegalStateException("ambiguous synthetic size field");
                    offset = i + 2;
                }
            }
            if (offset == -1) throw new IllegalStateException("synthetic size field absent");
            ByteBuffer.wrap(bytes, offset, 4).putInt(0x3fffffff);
            try (var stream = new ObjectInputStream(new ByteArrayInputStream(bytes))) {
                stream.readObject();
                System.exit(43);
            } catch (OutOfMemoryError exhausted) {
                System.exit(42);
            } catch (EOFException truncated) {
                System.out.println("BOUNDED_REJECT");
            } catch (OptionalDataException truncatedBlock) {
                if (!truncatedBlock.eof) throw truncatedBlock;
                System.out.println("BOUNDED_REJECT");
            }
        }
    }
}
