package co.yixiang.yshop.framework.redis.config;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.serializer.RedisSerializer;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RedisSerializerMigrationContractTest {

    // Synthetic golden captured from the current production serializer on the Boot 3 baseline.
    private static final String SYNTHETIC_LEGACY_GOLDEN = "{\"@class\":\"co.yixiang.yshop.framework.redis.config.RedisSerializerMigrationContractTest$ContractPayload\",\"fixture\":\"synthetic-river-cache-v1\",\"items\":[\"java.util.ArrayList\",[{\"@class\":\"co.yixiang.yshop.framework.redis.config.RedisSerializerMigrationContractTest$ContractItem\",\"label\":\"alpha\",\"quantity\":7},{\"@class\":\"co.yixiang.yshop.framework.redis.config.RedisSerializerMigrationContractTest$ContractItem\",\"label\":\"beta\",\"quantity\":-9}]],\"longMin\":-9223372036854775808,\"longMax\":9223372036854775807,\"aboveSafePositive\":9007199254740992,\"belowSafeNegative\":-9007199254740992,\"occurredAt\":[2024,2,29,13,14,15,123000000],\"optionalText\":null}";

    private static final ObjectMapper JSON = new ObjectMapper();

    @Test
    void readsSyntheticHistoricalBytesAsTypedValues() {
        Object decoded = redisSerializer().deserialize(SYNTHETIC_LEGACY_GOLDEN.getBytes(java.nio.charset.StandardCharsets.UTF_8));

        assertThat(decoded).isInstanceOf(ContractPayload.class);
        ContractPayload payload = (ContractPayload) decoded;
        assertThat(payload.fixture).isEqualTo("synthetic-river-cache-v1");
        assertThat(payload.items).isInstanceOf(ArrayList.class).hasSize(2);
        assertThat(payload.items.get(0)).isInstanceOf(ContractItem.class);
        assertThat(payload.items.get(0).label).isEqualTo("alpha");
        assertThat(payload.items.get(0).quantity).isEqualTo(7);
        assertThat(payload.items.get(1).label).isEqualTo("beta");
        assertThat(payload.items.get(1).quantity).isEqualTo(-9);
        assertThat(payload.longMin).isEqualTo(Long.MIN_VALUE);
        assertThat(payload.longMax).isEqualTo(Long.MAX_VALUE);
        assertThat(payload.aboveSafePositive).isEqualTo(9_007_199_254_740_992L);
        assertThat(payload.belowSafeNegative).isEqualTo(-9_007_199_254_740_992L);
        assertThat(payload.occurredAt).isEqualTo(LocalDateTime.of(2024, 2, 29, 13, 14, 15, 123_000_000));
        assertThat(payload.optionalText).isNull();
    }

    @Test
    void writesJsonTreeEquivalentToSyntheticHistoricalGolden() throws IOException {
        byte[] written = redisSerializer().serialize(payload());
        JsonNode expected = JSON.readTree(SYNTHETIC_LEGACY_GOLDEN);
        JsonNode actual = JSON.readTree(written);

        assertThat(actual).isEqualTo(expected);
    }

    @Test
    void preservesEmptyValueSemantics() {
        RedisSerializer<Object> serializer = redisSerializer();

        assertThat(serializer.serialize(null)).isEmpty();
        assertThat(serializer.deserialize(null)).isNull();
        assertThat(serializer.deserialize(new byte[0])).isNull();
    }

    private static ContractPayload payload() {
        ContractPayload payload = new ContractPayload();
        payload.fixture = "synthetic-river-cache-v1";
        payload.items = new ArrayList<>(List.of(new ContractItem("alpha", 7), new ContractItem("beta", -9)));
        payload.longMin = Long.MIN_VALUE;
        payload.longMax = Long.MAX_VALUE;
        payload.aboveSafePositive = 9_007_199_254_740_992L;
        payload.belowSafeNegative = -9_007_199_254_740_992L;
        payload.occurredAt = LocalDateTime.of(2024, 2, 29, 13, 14, 15, 123_000_000);
        payload.optionalText = null;
        return payload;
    }

    @SuppressWarnings("unchecked")
    private static RedisSerializer<Object> redisSerializer() {
        return (RedisSerializer<Object>) YshopRedisAutoConfiguration.buildRedisSerializer();
    }

    public static class ContractPayload {
        public String fixture;
        public List<ContractItem> items;
        public Long longMin;
        public Long longMax;
        public Long aboveSafePositive;
        public Long belowSafeNegative;
        public LocalDateTime occurredAt;
        public String optionalText;
    }

    public static class ContractItem {
        public String label;
        public int quantity;

        public ContractItem() {
        }

        public ContractItem(String label, int quantity) {
            this.label = label;
            this.quantity = quantity;
        }
    }
}
