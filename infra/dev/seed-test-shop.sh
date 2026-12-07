#!/usr/bin/env bash
set -euo pipefail

dev_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
compose=(docker compose --env-file "$dev_dir/.env" -f "$dev_dir/compose.yml")
credentials="$dev_dir/.env.test"

[[ -f "$dev_dir/.env" ]] || { echo 'Missing infra/dev/.env' >&2; exit 1; }
[[ ! -e "$credentials" ]] || { echo 'Test credentials already exist; refusing to overwrite them' >&2; exit 1; }
command -v openssl >/dev/null && command -v htpasswd >/dev/null || {
  echo 'Requires openssl and htpasswd to generate local-only BCrypt credentials' >&2; exit 1;
}

db_query() {
  printf '%s\n' "$1" | "${compose[@]}" exec -T mysql sh -c \
    'MYSQL_PWD="$MYSQL_PASSWORD" mysql --batch --skip-column-names -h 127.0.0.1 -u "$MYSQL_USER" "$MYSQL_DATABASE"'
}

[[ "$(db_query 'SELECT DATABASE();')" == somtop_dev ]] || { echo 'Not the isolated somtop_dev database' >&2; exit 1; }
[[ "$(db_query "SELECT COUNT(*) FROM somtop_dev_schema_migration WHERE state='applied';")" == 8 ]] || {
  echo 'Core migrations must be applied before seeding' >&2; exit 1;
}
[[ "$(db_query 'SELECT (SELECT COUNT(*) FROM system_users)+(SELECT COUNT(*) FROM system_role)+(SELECT COUNT(*) FROM system_oauth2_client)+(SELECT COUNT(*) FROM yshop_user)+(SELECT COUNT(*) FROM yshop_store_shop)+(SELECT COUNT(*) FROM bar_shop)+(SELECT COUNT(*) FROM bar_table)+(SELECT COUNT(*) FROM bar_seat);')" == 0 ]] || {
  echo 'Test data or other data already exists; refusing to seed' >&2; exit 1;
}

admin_password="$(openssl rand -hex 8)"
member_password="$(openssl rand -hex 8)"
oauth_secret="$(openssl rand -hex 24)"
admin_hash="$(printf '%s\n' "$admin_password" | htpasswd -niB -C 10 somtopadmin | cut -d: -f2)"
member_hash="$(printf '%s\n' "$member_password" | htpasswd -niB -C 10 somtop_member | cut -d: -f2)"
[[ "$admin_hash" == \$2* && "$member_hash" == \$2* ]] || { echo 'BCrypt hashing failed' >&2; exit 1; }

db_query "START TRANSACTION;
INSERT INTO system_role (name,code,sort,data_scope,status,type,remark,tenant_id)
VALUES ('Local Admin','super_admin',1,1,0,1,'somtop_dev only',1);
SET @test_role_id = LAST_INSERT_ID();
INSERT INTO system_users (username,password,nickname,status,tenant_id)
VALUES ('somtopadmin','$admin_hash','Local Admin',0,1);
SET @test_admin_id = LAST_INSERT_ID();
INSERT INTO system_user_role (user_id,role_id,tenant_id)
VALUES (@test_admin_id,@test_role_id,1);
INSERT INTO system_oauth2_client
  (client_id,secret,name,logo,status,access_token_validity_seconds,
   refresh_token_validity_seconds,redirect_uris,authorized_grant_types,scopes)
VALUES
  ('default','$oauth_secret','Local Test Login','',0,7200,2592000,
   '[]','[\"password\",\"refresh_token\"]','[]');
INSERT INTO system_role_menu (role_id,menu_id,tenant_id)
SELECT @test_role_id,id,1 FROM system_menu WHERE deleted=b'0';
INSERT INTO yshop_user (username,mobile,password,nickname,real_name,status,tenant_id,login_type)
VALUES ('somtop_member','19900000002','$member_hash','Local Member','Local Member',0,1,'h5');
SET @test_member_id = LAST_INSERT_ID();
INSERT INTO yshop_store_shop
  (name,mobile,images,address,address_map,start_time,end_time,lng,lat,status,admin_id)
VALUES
  ('Local Test Shop','19900000001','[]','Local development only','Local development only',
   '2000-01-01 00:00:00','2000-01-01 23:59:00','0','0',1,CAST(@test_admin_id AS CHAR));
SET @test_mall_shop_id = LAST_INSERT_ID();
INSERT INTO bar_shop (id,name,status,mall_shop_id)
VALUES (1,'Local Test Shop',0,@test_mall_shop_id);
INSERT INTO bar_table (shop_id,table_code,name,status)
VALUES (1,'T1','Test Table 1',0);
SET @test_table_id = LAST_INSERT_ID();
INSERT INTO bar_seat (shop_id,table_id,seat_no,status)
VALUES (1,@test_table_id,1,0),(1,@test_table_id,2,0),(1,@test_table_id,3,0),
       (1,@test_table_id,4,0),(1,@test_table_id,5,0),(1,@test_table_id,6,0),
       (1,@test_table_id,7,0),(1,@test_table_id,8,0),(1,@test_table_id,9,0);
COMMIT;
SELECT CONCAT('admin=',@test_admin_id,' member=',@test_member_id,
              ' mall_shop=',@test_mall_shop_id,' bar_shop=1 table=',@test_table_id);
"

umask 077
printf 'SOMTOP_TEST_ADMIN_USERNAME=somtopadmin\nSOMTOP_TEST_ADMIN_PASSWORD=%s\nSOMTOP_TEST_MEMBER_MOBILE=19900000002\nSOMTOP_TEST_MEMBER_PASSWORD=%s\n' \
  "$admin_password" "$member_password" > "$credentials"
echo "Local test credentials saved to $credentials (git-ignored, mode 0600)."
echo 'These are API test accounts only. Mini-program WeChat login is disabled in the local profile.'
