#!/usr/bin/env bash
set -euo pipefail

dev_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
compose=(docker compose --env-file "$dev_dir/.env" -f "$dev_dir/compose.yml")

"${compose[@]}" config -q
"${compose[@]}" up -d --wait

"${compose[@]}" exec -T mysql sh -c \
  'MYSQL_PWD="$MYSQL_PASSWORD" mysql -h 127.0.0.1 -u "$MYSQL_USER" "$MYSQL_DATABASE"' <<'SQL'
CREATE TEMPORARY TABLE somtop_dev_smoke (value INT NOT NULL);
INSERT INTO somtop_dev_smoke (value) VALUES (42);
SELECT IF(COUNT(*) = 1 AND MIN(value) = 42, 'mysql read/write OK', 'mysql read/write FAILED') AS smoke FROM somtop_dev_smoke;
SELECT COUNT(*) AS installed_tables FROM information_schema.tables WHERE table_schema = DATABASE();
SQL

"${compose[@]}" exec -T redis redis-cli ping
