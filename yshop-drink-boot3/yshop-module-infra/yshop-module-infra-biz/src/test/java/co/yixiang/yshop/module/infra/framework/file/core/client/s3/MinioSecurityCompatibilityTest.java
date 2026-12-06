package co.yixiang.yshop.module.infra.framework.file.core.client.s3;

import io.minio.*;
import io.minio.messages.ErrorResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@Isolated("temporarily sets only a synthetic property and restores it")
class MinioSecurityCompatibilityTest {
    @Test
    void remoteXmlKeepsPropertyExpressionsLiteral() throws Exception {
        String key = "river.contract.minio.synthetic";
        String previous = System.getProperty(key);
        try {
            System.setProperty(key, "synthetic-sentinel-not-a-secret");
            var parsed = Xml.unmarshal(ErrorResponse.class,
                    "<Error><Code>SyntheticError</Code><Message>${" + key + "}</Message>"
                            + "<BucketName>synthetic-bucket</BucketName><Key>menu/test.txt</Key>"
                            + "<RequestId>synthetic-request</RequestId><HostId>synthetic-host</HostId></Error>");
            assertEquals("${" + key + "}", parsed.message());
            assertEquals("SyntheticError", parsed.code());
            assertEquals("synthetic-bucket", parsed.bucketName());
        } finally {
            if (previous == null) System.clearProperty(key); else System.setProperty(key, previous);
        }
    }

    @Test
    void projectPresignedUploadKeepsPutSignatureBucketAndObjectWithoutNetwork() throws Exception {
        var config = config();
        var client = new S3FileClient(99L, config);
        // Explicit region prevents SDK's discovery HTTP request. All identifiers are synthetic.
        var sdk = MinioClient.builder().endpoint("https://storage.example.invalid").region("us-east-1")
                .credentials("synthetic-access", "synthetic-value-not-a-credential").build();
        org.springframework.test.util.ReflectionTestUtils.setField(client, "client", sdk);
        var urls = client.getPresignedObjectUrl("menu/test.txt");
        var uri = java.net.URI.create(urls.getUploadUrl());
        assertEquals("https", uri.getScheme());
        assertEquals("storage.example.invalid", uri.getHost());
        assertTrue(uri.getPath().contains("synthetic-bucket"));
        assertTrue(uri.getPath().endsWith("menu/test.txt"));
        assertTrue(uri.getRawQuery().contains("X-Amz-Algorithm=AWS4-HMAC-SHA256"));
        assertTrue(uri.getRawQuery().contains("X-Amz-Expires=600"));
        assertTrue(uri.getRawQuery().contains("X-Amz-Signature="));
        assertEquals("https://files.example.invalid/menu/test.txt", urls.getUrl());
    }

    @Test
    void projectDownloadReturnsExactBytesAndClosesSdkResponse() throws Exception {
        byte[] payload = "synthetic 河岸".getBytes(StandardCharsets.UTF_8);
        var sdk = mock(MinioClient.class);
        var response = spy(new GetObjectResponse(new okhttp3.Headers.Builder().build(),
                "synthetic-bucket", "us-east-1", "menu/test.txt", new ByteArrayInputStream(payload)));
        when(sdk.getObject(any(GetObjectArgs.class))).thenReturn(response);
        var client = new S3FileClient(99L, config());
        org.springframework.test.util.ReflectionTestUtils.setField(client, "client", sdk);
        assertArrayEquals(payload, client.getContent("menu/test.txt"));
        verify(response).close();
    }

    private static S3FileClientConfig config() {
        var config = new S3FileClientConfig();
        config.setBucket("synthetic-bucket");
        config.setDomain("https://files.example.invalid");
        return config;
    }
}
