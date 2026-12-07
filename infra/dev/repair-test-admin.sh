#!/usr/bin/env bash
set -euo pipefail

dev_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
compose=(docker compose --env-file "$dev_dir/.env" -f "$dev_dir/compose.yml")
credentials="$dev_dir/.env.test"

[[ -f "$dev_dir/.env" && -f "$credentials" ]] || {
  echo 'Missing local dev or test credentials file' >&2; exit 1;
}
"${compose[@]}" config -q
db_query() {
  printf '%s\n' "$1" | "${compose[@]}" exec -T mysql sh -c \
    'MYSQL_PWD="$MYSQL_PASSWORD" mysql --batch --skip-column-names -h 127.0.0.1 -u "$MYSQL_USER" "$MYSQL_DATABASE"'
}

[[ "$(db_query 'SELECT DATABASE();')" == somtop_dev ]] || {
  echo 'Expected somtop_dev; stop' >&2; exit 1;
}
old_count="$(db_query "SELECT COUNT(*) FROM system_users WHERE id=127 AND tenant_id=1 AND username='somtop_admin' AND nickname='Local Admin';")"
new_count="$(db_query "SELECT COUNT(*) FROM system_users WHERE id=127 AND tenant_id=1 AND username='somtopadmin' AND nickname='Local Admin';")"
target_count="$(db_query "SELECT COUNT(*) FROM system_users WHERE username='somtopadmin' AND id<>127;")"
[[ "$target_count" == 0 ]] || { echo 'Target username occupied; stop' >&2; exit 1; }
if [[ "$old_count" == 1 && "$new_count" == 0 ]]; then
  db_query "UPDATE system_users SET username='somtopadmin' WHERE id=127 AND tenant_id=1 AND username='somtop_admin' AND nickname='Local Admin';" >/dev/null
elif [[ "$old_count" != 0 || "$new_count" != 1 ]]; then
  echo 'Seeded admin is not in the expected state; stop' >&2; exit 1
fi
[[ "$(db_query "SELECT COUNT(*) FROM system_users WHERE id=127 AND tenant_id=1 AND username='somtopadmin' AND nickname='Local Admin';")" == 1 ]] || {
  echo 'Admin database update did not complete; stop' >&2; exit 1;
}

python3 - "$credentials" <<'PY'
import os
import sys
import tempfile
from pathlib import Path

path = Path(sys.argv[1])
old = path.read_text()
before = 'SOMTOP_TEST_ADMIN_USERNAME=somtop_admin\n'
after = 'SOMTOP_TEST_ADMIN_USERNAME=somtopadmin\n'
if before not in old and after not in old:
    raise SystemExit('Test credentials do not contain the expected admin username; database is already updated')
if before in old:
    fd, tmp = tempfile.mkstemp(prefix='.env.test.', dir=path.parent)
    try:
        os.fchmod(fd, 0o600)
        with os.fdopen(fd, 'w') as output:
            output.write(old.replace(before, after, 1))
        os.replace(tmp, path)
    finally:
        if os.path.exists(tmp):
            os.unlink(tmp)
print('Seeded admin username and local credentials aligned; password unchanged.')
PY
