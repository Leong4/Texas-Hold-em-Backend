#!/usr/bin/env bash
set -euo pipefail

dev_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
repo_dir="$(cd "$dev_dir/../.." && pwd)"
jar_path="$repo_dir/yshop-drink-boot3/yshop-server/target/yshop-server.jar"
temporary_jdk=/tmp/somtop-jdk17/jdk-17.0.21.1+2/Contents/Home

[[ -f "$jar_path" ]] || { echo 'Backend jar missing; run infra/dev/build-backend.sh first' >&2; exit 1; }
[[ -f "$dev_dir/.env" ]] || { echo 'Missing infra/dev/.env' >&2; exit 1; }

if [[ -x "$temporary_jdk/bin/java" ]]; then
  export JAVA_HOME="$temporary_jdk"
else
  export JAVA_HOME="$(/usr/libexec/java_home -v 17)"
fi
java_version="$("$JAVA_HOME/bin/java" -version 2>&1)"
[[ "$java_version" == *'version "17.'* ]] || {
  echo 'JDK 17 is required' >&2; exit 1;
}

set -a
source "$dev_dir/.env"
set +a
exec "$JAVA_HOME/bin/java" --add-opens=java.base/java.io=ALL-UNNAMED \
  -jar "$jar_path" --spring.profiles.active=local --logging.file.name=/tmp/somtop-backend.log
