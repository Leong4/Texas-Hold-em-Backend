#!/usr/bin/env bash
set -euo pipefail

dev_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
compose=(docker compose --env-file "$dev_dir/.env" -f "$dev_dir/compose.yml")

[[ -f "$dev_dir/.env.test" && -f "$dev_dir/.env" ]] || {
  echo 'Local test shop or dev environment missing; stop' >&2; exit 1;
}
"${compose[@]}" config -q
db_query() {
  printf '%s\n' "$1" | "${compose[@]}" exec -T mysql sh -c \
    'MYSQL_PWD="$MYSQL_PASSWORD" mysql --batch --skip-column-names -h 127.0.0.1 -u "$MYSQL_USER" "$MYSQL_DATABASE"'
}

[[ "$(db_query 'SELECT DATABASE();')" == somtop_dev ]] || {
  echo 'Expected somtop_dev; stop' >&2; exit 1;
}
[[ "$(db_query "SELECT COUNT(*) FROM system_users WHERE id=127 AND username='somtopadmin' AND tenant_id=1;")" == 1 ]] || {
  echo 'Expected repaired local admin 127; stop' >&2; exit 1;
}
existing="$(db_query "SELECT COUNT(*) FROM system_oauth2_client WHERE client_id='default' AND deleted=b'0';")"
if [[ "$existing" == 1 ]]; then
  [[ "$(db_query "SELECT COUNT(*) FROM system_oauth2_client WHERE client_id='default' AND name='Local Test Login' AND status=0 AND deleted=b'0';")" == 1 ]] || {
    echo 'Nonlocal default OAuth2 client exists; stop' >&2; exit 1;
  }
  echo 'Local default OAuth2 client already exists.'
  exit 0
fi
[[ "$existing" == 0 ]] || { echo 'Multiple default OAuth2 clients found; stop' >&2; exit 1; }
[[ "$(db_query "SELECT COUNT(*) FROM system_oauth2_client WHERE client_id='default';")" == 0 ]] || {
  echo 'A deleted default OAuth2 client exists; stop for review' >&2; exit 1;
}

secret="$(openssl rand -hex 24)"
db_query "INSERT INTO system_oauth2_client
  (client_id,secret,name,logo,status,access_token_validity_seconds,
   refresh_token_validity_seconds,redirect_uris,authorized_grant_types,scopes)
VALUES ('default','$secret','Local Test Login','',0,7200,2592000,
        '[]','[\"password\",\"refresh_token\"]','[]');" >/dev/null
echo 'Local OAuth2 client created for admin and member API login.'
