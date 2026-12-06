#!/usr/bin/env bash
set -euo pipefail

repo_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
temporary_jdk="/tmp/somtop-jdk17/jdk-17.0.21.1+2/Contents/Home"

if [[ -z "${JAVA_HOME:-}" ]]; then
  if [[ -x "$temporary_jdk/bin/java" ]]; then
    export JAVA_HOME="$temporary_jdk"
  else
    export JAVA_HOME="$(/usr/libexec/java_home -v 17)"
  fi
fi
[[ -x "$JAVA_HOME/bin/java" ]] || { echo 'JDK 17 not found' >&2; exit 1; }
java_version="$("$JAVA_HOME/bin/java" -version 2>&1 | head -n 1)"
[[ "$java_version" == *'"17.'* ]] || { echo "Expected JDK 17, got: $java_version" >&2; exit 1; }
echo "$java_version"

cd "$repo_dir/yshop-drink-boot3"
mvn -B -ntp -pl yshop-server -am -DskipTests package
echo "Backend package ready: $PWD/yshop-server/target/yshop-server.jar"
