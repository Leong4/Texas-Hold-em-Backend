-- Local new-store schema only. Do not import or infer any legacy member identity.
ALTER TABLE yshop_user
    ADD COLUMN legacy_source VARCHAR(32) NULL,
    ADD COLUMN legacy_member_id VARCHAR(128) NULL,
    ADD COLUMN legacy_import_batch VARCHAR(128) NULL,
    ADD UNIQUE KEY uk_yshop_user_mobile (mobile),
    ADD UNIQUE KEY uk_yshop_user_routine_openid (routine_openid);

CREATE TABLE yshop_member_legacy_claim (
    id BIGINT NOT NULL AUTO_INCREMENT,
    tenant_id BIGINT NOT NULL DEFAULT 0,
    member_user_id BIGINT NOT NULL,
    legacy_source VARCHAR(32) NOT NULL,
    legacy_member_id VARCHAR(128) NOT NULL,
    legacy_import_batch VARCHAR(128) NOT NULL,
    claim_channel VARCHAR(32) NOT NULL,
    claimed_at DATETIME NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_legacy_claim_member (member_user_id),
    UNIQUE KEY uk_legacy_claim_source_member (tenant_id, legacy_source, legacy_member_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
