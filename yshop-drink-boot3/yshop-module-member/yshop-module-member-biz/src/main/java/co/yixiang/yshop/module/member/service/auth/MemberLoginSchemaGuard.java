package co.yixiang.yshop.module.member.service.auth;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 手机号快捷登录 schema 启动自检。
 *
 * 背景（2026-11-16 真机第三轮）：候选库缺少 20261105 历史会员认领迁移的 legacy_* 列与
 * yshop_member_legacy_claim 表，登录链路在 selectByMobileForUpdate 处抛
 * SQLSyntaxErrorException，又被通用 catch 静默吞成 1004004002，导致「手机号快捷登录」
 * 反复报「手机号换取失败」。启动时把 schema 漂移显性化，避免同类问题再次静默上线。
 */
@Component
@Slf4j
public class MemberLoginSchemaGuard implements ApplicationRunner {

    private static final String MIGRATION_SCRIPT =
            "yshop-drink-boot3/sql/20261105_legacy_member_claim_isolated_schema.sql";

    @Resource
    private JdbcTemplate jdbcTemplate;

    @Override
    public void run(ApplicationArguments args) {
        List<String> missing = new ArrayList<>();
        try {
            Integer legacyColumns = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() "
                            + "AND table_name = 'yshop_user' "
                            + "AND column_name IN ('legacy_source','legacy_member_id','legacy_import_batch')",
                    Integer.class);
            if (legacyColumns == null || legacyColumns < 3) {
                missing.add("yshop_user.legacy_source/legacy_member_id/legacy_import_batch");
            }
            Integer claimTable = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() "
                            + "AND table_name = 'yshop_member_legacy_claim'",
                    Integer.class);
            if (claimTable == null || claimTable == 0) {
                missing.add("yshop_member_legacy_claim");
            }
        } catch (RuntimeException probeFailure) {
            // 自检本身失败不阻塞启动：仅提示，不影响登录以外的功能。
            log.warn("[schema] member login schema 自检无法执行: {}", probeFailure.getClass().getSimpleName());
            return;
        }
        if (missing.isEmpty()) {
            log.info("[schema] 手机号登录 schema 自检通过");
            return;
        }
        log.error("[schema] 手机号登录 schema 缺失: {} —— 手机号快捷登录将返回 1004004002；请先执行 {}",
                missing, MIGRATION_SCRIPT);
    }
}
