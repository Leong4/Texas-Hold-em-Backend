-- Additive upgrade for a pre-audit bar schema. Do not run against a fresh schema.
-- Back up first. MySQL DDL autocommits. Run preflight; resolve existing duplicates manually.
-- Does not change historical quantities/scores or infer unknown score arrival times.
SELECT shop_id,user_id,season_id,biz_type,biz_id,COUNT(*) AS duplicates
FROM bar_score_flow WHERE biz_id IS NOT NULL
GROUP BY shop_id,user_id,season_id,biz_type,biz_id HAVING COUNT(*)>1;
-- STOP if this query returns rows. No automatic deletion or correction is provided.
ALTER TABLE bar_asset_flow ADD COLUMN request_id varchar(64) NULL DEFAULT NULL,
  ADD UNIQUE KEY uk_asset_request (shop_id,user_id,request_id);
ALTER TABLE bar_rank_score ADD COLUMN score_reached_time datetime NULL DEFAULT NULL;
ALTER TABLE bar_score_flow ADD COLUMN requested_delta int NULL DEFAULT NULL,
  ADD UNIQUE KEY uk_score_business (shop_id,user_id,season_id,biz_type,biz_id);
ALTER TABLE bar_tournament MODIFY COLUMN result_json text NULL;
-- Existing requested_delta remains NULL: historical ledger bugs need a reviewed reconciliation.

CREATE TABLE IF NOT EXISTS bar_day_close (
 shop_id bigint NOT NULL,
 season_id bigint NOT NULL,
 biz_date date NOT NULL,
 closed_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
 PRIMARY KEY(shop_id,biz_date)
);
