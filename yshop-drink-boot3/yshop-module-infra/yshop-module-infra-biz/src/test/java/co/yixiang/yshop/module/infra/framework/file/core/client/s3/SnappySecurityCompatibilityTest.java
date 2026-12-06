package co.yixiang.yshop.module.infra.framework.file.core.client.s3;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.xerial.snappy.Snappy;
import org.xerial.snappy.SnappyInputStream;
import org.xerial.snappy.SnappyOutputStream;
import java.io.*;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import static org.junit.jupiter.api.Assertions.*;

class SnappySecurityCompatibilityTest {
    @TempDir Path temporary;

    @Test
    void nativeByteTypedAndStreamingRoundTripsRemainExact() throws Exception {
        byte[] bytes = "synthetic 上水".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        assertArrayEquals(bytes, Snappy.uncompress(Snappy.compress(bytes)));
        long[] ids = {Long.MIN_VALUE, -1, 0, Long.MAX_VALUE};
        assertArrayEquals(ids, Snappy.uncompressLongArray(Snappy.compress(ids)));
        var buffer = new ByteArrayOutputStream();
        try (var output = new SnappyOutputStream(buffer)) { output.write(bytes); }
        try (var input = new SnappyInputStream(new ByteArrayInputStream(buffer.toByteArray()))) {
            assertArrayEquals(bytes, input.readAllBytes());
        }
    }

    @Test void zeroLengthCopyStillRejectsAnInvalidOffset() throws Exception { child("copy"); }
    @Test void impossibleDeclaredLengthDoesNotAllocateBeyondBoundedChildHeap() throws Exception { child("decode"); }

    @Test
    void redissonCodecPreservesHistoricalStringBytes() throws Exception {
        // Redisson 4.8.0 + Snappy 1.1.10.7, generated offline from synthetic data.
        byte[] golden = java.util.HexFormat.of().parseHex(
                "399873796e74686574696320e4b88ae6b0b4202d3932323333373230333638353437373538303820394214000037");
        String value = "synthetic 上水 -9223372036854775808 9223372036854775807";
        var codec = new org.redisson.codec.SnappyCodecV2(org.redisson.client.codec.StringCodec.INSTANCE);
        var input = io.netty.buffer.Unpooled.wrappedBuffer(golden);
        try {
            assertEquals(value, codec.getValueDecoder().decode(input, new org.redisson.client.handler.State()));
        } finally {
            input.release();
        }
        var output = codec.getValueEncoder().encode(value);
        try {
            byte[] bytes = new byte[output.readableBytes()];
            output.getBytes(output.readerIndex(), bytes);
            assertArrayEquals(golden, bytes);
        } finally {
            output.release();
        }
    }

    private void child(String mode) throws Exception {
        var process = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Xmx48m", "-XX:ErrorFile=" + temporary.resolve("hs-error-%p.log"), "-cp",
                System.getProperty("surefire.test.class.path", System.getProperty("java.class.path")),
                BoundaryProbe.class.getName(), mode).directory(temporary.toFile()).redirectErrorStream(true).start();
        try {
            assertTrue(process.waitFor(10, TimeUnit.SECONDS));
            assertEquals(0, process.exitValue(), "malformed input must be rejected without OOM/native crash");
            assertEquals("BOUNDED_REJECT", new String(process.getInputStream().readAllBytes(),
                    java.nio.charset.StandardCharsets.UTF_8).trim());
        } finally {
            if (process.isAlive()) { process.destroyForcibly(); assertTrue(process.waitFor(5, TimeUnit.SECONDS)); }
        }
    }

    public static class BoundaryProbe {
        public static void main(String[] args) throws Exception {
            try {
                if ("copy".equals(args[0])) {
                    // Zero copy length: checks range validation without asking native memcpy to dereference bad memory.
                    Snappy.arrayCopy(new byte[2], -1, 0, new byte[2], 0);
                } else if ("decode".equals(args[0])) {
                    Snappy.uncompress(new byte[]{(byte)255,(byte)255,(byte)255,(byte)255,7});
                } else { System.exit(45); }
                System.exit(43);
            } catch (OutOfMemoryError exhausted) {
                System.exit(42);
            } catch (IOException | IllegalArgumentException | IndexOutOfBoundsException rejected) {
                System.out.println("BOUNDED_REJECT");
            }
        }
    }
}
