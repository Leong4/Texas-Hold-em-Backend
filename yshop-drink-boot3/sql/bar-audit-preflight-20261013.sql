-- READ-ONLY: review each result before applying the additive upgrade.
-- No row returned here is permission to delete, adjust or forge historic ledger rows.
SELECT shop_id,user_id,season_id,biz_type,biz_id,COUNT(*) AS duplicates
FROM bar_score_flow WHERE biz_id IS NOT NULL
GROUP BY shop_id,user_id,season_id,biz_type,biz_id HAVING COUNT(*)>1;

SELECT id,shop_id,user_id,season_id,biz_type,biz_date,delta,after_score
FROM bar_score_flow WHERE biz_date > DATE(DATE_SUB(NOW(),INTERVAL 12 HOUR));

SELECT r.shop_id,r.user_id,r.season_id,r.score,COALESCE(f.net,0) AS ledger_net
FROM bar_rank_score r LEFT JOIN
 (SELECT shop_id,user_id,season_id,SUM(delta) net FROM bar_score_flow WHERE deleted=0 GROUP BY shop_id,user_id,season_id) f
 ON f.shop_id=r.shop_id AND f.user_id=r.user_id AND f.season_id=r.season_id
WHERE r.deleted=0 AND r.score<>COALESCE(f.net,0);

SELECT id,shop_id,user_id,delta,after_qty,remark FROM bar_asset_flow
WHERE asset_type='DRINK_CARD' AND biz_type='GRANT' AND remark LIKE '段位礼包:%';

SELECT id,shop_id,user_id,asset_type,item_id,qty FROM bar_member_asset
WHERE qty<0 OR (asset_type<>'TICKET' AND item_id<>0) OR (asset_type='DRINK_CARD' AND MOD(qty,5)<>0);

SELECT a.id,a.shop_id,a.item_id FROM bar_member_asset a LEFT JOIN bar_ticket_item t ON t.id=a.item_id
WHERE a.asset_type='TICKET' AND (t.id IS NULL OR t.shop_id<>a.shop_id);

SELECT shop_id,user_id,COUNT(*) occupied FROM bar_seat
WHERE deleted=0 AND status=1 AND user_id IS NOT NULL GROUP BY shop_id,user_id HAVING COUNT(*)>1;

SELECT id,shop_id,start_time,end_time FROM bar_season
WHERE TIME(start_time)<>'12:00:00' OR TIME(end_time)<>'12:00:00' OR end_time<=start_time;
SELECT a.id AS season_a,b.id AS season_b,a.shop_id FROM bar_season a JOIN bar_season b
 ON a.shop_id=b.shop_id AND a.id<b.id AND a.start_time<b.end_time AND b.start_time<a.end_time
WHERE a.deleted=0 AND b.deleted=0;
