package co.yixiang.yshop.module.bar.service;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;

/** Server-managed binding only: never infer staff from matching member/admin IDs or phones. */
@Data
@Component
@ConfigurationProperties(prefix = "yshop.bar.staff")
public class BarStaffProperties {
    private boolean enabled;
    private Map<Long, Binding> bindings = new HashMap<>();

    @Data
    public static class Binding {
        private Long adminUserId;
        private Long tenantId;
    }
}
