#!/usr/bin/env bash
set -euo pipefail

repo_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
admin_dir="$repo_dir/yshop-drink-vue3"

[[ -f "$admin_dir/.env.development" ]] || {
  echo 'Missing admin local env; copy yshop-drink-vue3/.env.example to .env.development' >&2
  exit 1
}
[[ -f "$admin_dir/node_modules/vite/bin/vite.js" ]] || {
  echo 'Admin dependencies missing; install with pnpm install --frozen-lockfile' >&2
  exit 1
}
cd "$admin_dir"
exec node node_modules/vite/bin/vite.js --mode development --host 127.0.0.1
