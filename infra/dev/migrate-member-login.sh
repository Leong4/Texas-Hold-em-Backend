#!/usr/bin/env bash
set -euo pipefail

dev_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
repo_dir="$(cd "$dev_dir/../.." && pwd)"
sql_file="$repo_dir/yshop-drink-boot3/sql/dev/member-login-schema.sql"
name=member-login-schema-20261207.sql
compose=(docker compose --env-file "$dev_dir/.env" -f "$dev_dir/compose.yml")

case "${1:---plan}" in
  --plan) echo "New-store member login schema: $sql_file"; exit 0 ;;
  --apply) ;;
  *) echo 'Usage: bash infra/dev/migrate-member-login.sh [--plan|--apply]' >&2; exit 2 ;;
esac

[[ -f "$dev_dir/.env" && -f "$sql_file" ]] || { echo 'Missing local env or SQL file' >&2; exit 1; }
"${compose[@]}" config -q
db_query() {
  printf '%s\n' "$1" | "${compose[@]}" exec -T mysql sh -c \
    'MYSQL_PWD="$MYSQL_PASSWORD" mysql --batch --skip-column-names -h 127.0.0.1 -u "$MYSQL_USER" "$MYSQL_DATABASE"'
}

[[ "$(db_query 'SELECT DATABASE();')" == somtop_dev ]] || { echo 'Expected somtop_dev; stop' >&2; exit 1; }
[[ "$(db_query "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='somtop_dev_schema_migration';")" == 1 ]] || {
  echo 'Core migration ledger missing; run migrate-core.sh first' >&2; exit 1;
}
digest="$(shasum -a 256 "$sql_file" | cut -d ' ' -f 1)"
previous="$(db_query "SELECT CONCAT(state, ':', sha256) FROM somtop_dev_schema_migration WHERE name='$name';")"
if [[ "$previous" == "applied:$digest" ]]; then
  echo "$name already applied"
  exit 0
fi
[[ -z "$previous" ]] || { echo "Migration state/hash conflict: $previous; stop" >&2; exit 1; }

schema_conflicts="$(db_query "SELECT
  (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='yshop_user' AND column_name IN ('legacy_source','legacy_member_id','legacy_import_batch'))
  + (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='yshop_member_legacy_claim')
  + (SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name='yshop_user' AND index_name IN ('uk_yshop_user_mobile','uk_yshop_user_routine_openid')); ")"
[[ "$schema_conflicts" == 0 ]] || { echo 'Member login schema is partially present; inspect before migrating' >&2; exit 1; }
blocking="$(db_query "SELECT
  (SELECT COUNT(*) FROM (SELECT mobile FROM yshop_user WHERE mobile IS NOT NULL GROUP BY mobile HAVING COUNT(*)>1) m)
  + (SELECT COUNT(*) FROM yshop_user WHERE mobile IS NOT NULL AND TRIM(mobile)='')
  + (SELECT COUNT(*) FROM (SELECT routine_openid FROM yshop_user WHERE routine_openid IS NOT NULL GROUP BY routine_openid HAVING COUNT(*)>1) r)
  + (SELECT COUNT(*) FROM yshop_user WHERE routine_openid IS NOT NULL AND TRIM(routine_openid)='');")"
[[ "$blocking" == 0 ]] || { echo "Member mobile/OpenID conflicts: $blocking; stop without altering data" >&2; exit 1; }

db_query "INSERT INTO somtop_dev_schema_migration (name,sha256,state) VALUES ('$name','$digest','started');" >/dev/null
if ! "${compose[@]}" exec -T mysql sh -c \
    'MYSQL_PWD="$MYSQL_PASSWORD" mysql -h 127.0.0.1 -u "$MYSQL_USER" "$MYSQL_DATABASE"' < "$sql_file"; then
  echo 'DDL may have committed partially; inspect schema and migration ledger before retrying' >&2
  exit 1
fi
db_query "UPDATE somtop_dev_schema_migration SET state='applied', applied_at=NOW() WHERE name='$name' AND state='started';" >/dev/null
echo 'Member login schema applied to somtop_dev. Restart backend to rerun its startup guard.'
