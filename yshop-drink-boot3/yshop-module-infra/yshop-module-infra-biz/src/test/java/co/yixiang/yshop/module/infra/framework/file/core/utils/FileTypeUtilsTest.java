package co.yixiang.yshop.module.infra.framework.file.core.utils;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class FileTypeUtilsTest {

    @Test
    void detectsMimeTypeWithAllOverloadsAndUsesUnknownFallback() {
        byte[] mp4Header = mp4Header();

        assertEquals("video/mp4", FileTypeUtils.getMineType(mp4Header));
        assertEquals("video/mp4", FileTypeUtils.getMineType("clip.mp4"));
        assertEquals("video/mp4", FileTypeUtils.getMineType(mp4Header, "clip.mp4"));

        byte[] empty = new byte[0];
        assertEquals("application/octet-stream", FileTypeUtils.getMineType(empty));
        assertEquals("application/octet-stream", FileTypeUtils.getMineType("unknown.extension"));
        assertEquals("application/octet-stream", FileTypeUtils.getMineType(empty, "unknown.extension"));
    }

    @Test
    void writesCompleteVideoBodyWithMatchingLengthAndNoUnsupportedRangeHeaders() throws IOException {
        byte[] content = mp4Header();
        MockHttpServletResponse response = new MockHttpServletResponse();

        FileTypeUtils.writeAttachment(response, "clip.mp4", content);

        assertEquals(200, response.getStatus());
        assertEquals("video/mp4", response.getContentType());
        assertEquals("attachment;filename=clip.mp4", response.getHeader("Content-Disposition"));
        assertEquals(Integer.toString(content.length), response.getHeader("Content-Length"));
        assertArrayEquals(content, response.getContentAsByteArray());
        assertNull(response.getHeader("Content-Range"));
        assertNull(response.getHeader("Accept-Ranges"));
    }

    @Test
    void writesEmptyAttachmentWithZeroLengthAndNoUnsupportedRangeHeaders() throws IOException {
        byte[] content = new byte[0];
        MockHttpServletResponse response = new MockHttpServletResponse();

        FileTypeUtils.writeAttachment(response, "empty.bin", content);

        assertEquals(200, response.getStatus());
        assertEquals("application/octet-stream", response.getContentType());
        assertEquals(Integer.toString(content.length), response.getHeader("Content-Length"));
        assertArrayEquals(content, response.getContentAsByteArray());
        assertNull(response.getHeader("Content-Range"));
        assertNull(response.getHeader("Accept-Ranges"));
    }

    private static byte[] mp4Header() {
        return ByteBuffer.allocate(24)
                .putInt(24)
                .put("ftyp".getBytes(StandardCharsets.US_ASCII))
                .put("mp42".getBytes(StandardCharsets.US_ASCII))
                .putInt(0)
                .put("isom".getBytes(StandardCharsets.US_ASCII))
                .put("mp42".getBytes(StandardCharsets.US_ASCII))
                .array();
    }
}
