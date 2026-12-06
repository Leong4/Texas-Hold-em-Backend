-- Schema draft validated on disposable synthetic MySQL 8 only; no real database migration in T1.
-- First review the aggregate result from 20261105_legacy_member_claim_preflight.sql.
-- Stop on any mobile/OpenID duplicate or blank value; do not merge or clean records.
-- Confirm the existing single-column unique mobile index before using this schema.
-- Only legacy_source='legacy_h5' with nonblank legacy_member_id and
-- legacy_import_batch is eligible. Never infer or backfill it from login_type,
-- mark, or a public-account OpenID.

ALTER TABLE yshop_user
    ADD COLUMN legacy_source VARCHAR(32) NULL,
    ADD COLUMN legacy_member_id VARCHAR(128) NULL,
    ADD COLUMN legacy_import_batch VARCHAR(128) NULL,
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
