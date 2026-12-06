#!/usr/bin/env bash
set -euo pipefail

dev_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
repo_dir="$(cd "$dev_dir/../.." && pwd)"
sql_dir="$repo_dir/yshop-drink-boot3/sql"
compose=(docker compose --env-file "$dev_dir/.env" -f "$dev_dir/compose.yml")

# These are dependencies of the existing store/order/dealer code. Keep migrations
# which repair legacy records, grant old assets, or seed old shops out of this list.
migrations=(
  bar-menu-20261013.sql
  dealer-flow-20261101.sql
  bar-dealer-trace-20261103.sql
  order-create-idempotency-20261017.sql
  order-drink-card-payment-20261018.sql
  water-card-price-20261018.sql
  order-cancel-status-20261117.sql
  bar-admin-pages-20261017.sql
)

case "${1:---plan}" in
  --plan)
    printf 'New-store core migrations (in order):\n'
    printf '  %s\n' "${migrations[@]}"
    exit 0
    ;;
  --apply) ;;
  *) echo 'Usage: bash infra/dev/migrate-core.sh [--plan|--apply]' >&2; exit 2 ;;
esac

[[ -f "$dev_dir/.env" ]] || { echo 'Missing infra/dev/.env' >&2; exit 1; }
"${compose[@]}" config -q

db_query() {
  printf '%s\n' "$1" | "${compose[@]}" exec -T mysql sh -c \
    'MYSQL_PWD="$MYSQL_PASSWORD" mysql --batch --skip-column-names -h 127.0.0.1 -u "$MYSQL_USER" "$MYSQL_DATABASE"'
}

database_name="$(db_query 'SELECT DATABASE();')"
[[ "$database_name" == somtop_dev ]] || { echo "Unexpected database: $database_name" >&2; exit 1; }

db_query 'CREATE TABLE IF NOT EXISTS somtop_dev_schema_migration (
  name varchar(120) NOT NULL PRIMARY KEY,
  sha256 char(64) NOT NULL,
  state varchar(12) NOT NULL,
  started_at datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  applied_at datetime NULL
) ENGINE=InnoDB;' >/dev/null

applied_count="$(db_query 'SELECT COUNT(*) FROM somtop_dev_schema_migration;')"
if [[ "$applied_count" == 0 ]]; then
  baseline_count="$(db_query "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name<>'somtop_dev_schema_migration';")"
  [[ "$baseline_count" == 115 ]] || { echo "Expected 115 base tables, found $baseline_count; stop for review" >&2; exit 1; }
  existing_data="$(db_query 'SELECT (SELECT COUNT(*) FROM system_users)+(SELECT COUNT(*) FROM yshop_user)+(SELECT COUNT(*) FROM bar_shop)+(SELECT COUNT(*) FROM yshop_store_order);')"
  [[ "$existing_data" == 0 ]] || { echo 'Store/user/order data already exists; stop for review' >&2; exit 1; }
  conflicting_menu="$(db_query 'SELECT COUNT(*) FROM system_menu WHERE id BETWEEN 6000 AND 6199;')"
  [[ "$conflicting_menu" == 0 ]] || { echo 'Bar menu ID range is already occupied; stop for review' >&2; exit 1; }
fi

for name in "${migrations[@]}"; do
  file="$sql_dir/$name"
  [[ -f "$file" ]] || { echo "Missing migration: $name" >&2; exit 1; }
  digest="$(shasum -a 256 "$file" | cut -d ' ' -f 1)"
  previous="$(db_query "SELECT CONCAT(state, ':', sha256) FROM somtop_dev_schema_migration WHERE name='$name';")"
  if [[ "$previous" == "applied:$digest" ]]; then
    echo "skip $name (applied)"
    continue
  fi
  [[ -z "$previous" ]] || { echo "Stop: $name has state/hash $previous; inspect before retrying" >&2; exit 1; }
  echo "apply $name"
  db_query "INSERT INTO somtop_dev_schema_migration (name,sha256,state) VALUES ('$name','$digest','started');" >/dev/null
  if ! "${compose[@]}" exec -T mysql sh -c \
      'MYSQL_PWD="$MYSQL_PASSWORD" mysql -h 127.0.0.1 -u "$MYSQL_USER" "$MYSQL_DATABASE"' < "$file"; then
    echo "Stopped at $name; MySQL DDL may have committed partially. Inspect the database; do not reset the volume or blindly rerun." >&2
    exit 1
  fi
  db_query "UPDATE somtop_dev_schema_migration SET state='applied', applied_at=NOW() WHERE name='$name' AND state='started';" >/dev/null
done
echo 'Core migrations applied. Test accounts and business data have not been created.'
