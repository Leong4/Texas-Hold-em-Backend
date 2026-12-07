#!/usr/bin/env bash
set -euo pipefail

dev_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
compose=(docker compose --env-file "$dev_dir/.env" -f "$dev_dir/compose.yml")

[[ -f "$dev_dir/.env" && -f "$dev_dir/.env.test" ]] || {
  echo 'Local dev or test credentials missing; stop' >&2; exit 1;
}
"${compose[@]}" config -q
db_query() {
  printf '%s\n' "$1" | "${compose[@]}" exec -T mysql sh -c \
    'MYSQL_PWD="$MYSQL_PASSWORD" mysql --batch --skip-column-names -h 127.0.0.1 -u "$MYSQL_USER" "$MYSQL_DATABASE"'
}

[[ "$(db_query 'SELECT DATABASE();')" == somtop_dev ]] || {
  echo 'Expected somtop_dev; stop' >&2; exit 1;
}
[[ "$(db_query "SELECT COUNT(*) FROM yshop_user WHERE id=13 AND tenant_id=1 AND username='somtop_member' AND mobile='19900000002' AND nickname='Local Member' AND status IN (0,1);")" == 1 ]] || {
  echo 'Seeded member 13 is not in the expected state; stop' >&2; exit 1;
}
db_query "UPDATE yshop_user SET status=0 WHERE id=13 AND tenant_id=1 AND username='somtop_member' AND mobile='19900000002' AND nickname='Local Member' AND status=1;" >/dev/null
[[ "$(db_query "SELECT COUNT(*) FROM yshop_user WHERE id=13 AND tenant_id=1 AND username='somtop_member' AND mobile='19900000002' AND status=0;")" == 1 ]] || {
  echo 'Member activation did not complete; stop' >&2; exit 1;
}
echo 'Local test member 13 enabled; password and identity unchanged.'
