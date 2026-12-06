#!/usr/bin/env bash
set -euo pipefail

repo_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
temporary_jdk="/tmp/somtop-jdk17/jdk-17.0.21.1+2/Contents/Home"

if [[ -x "$temporary_jdk/bin/java" ]]; then
  export JAVA_HOME="$temporary_jdk"
else
  export JAVA_HOME="$(/usr/libexec/java_home -v 17)"
fi
[[ -x "$JAVA_HOME/bin/java" ]] || { echo 'JDK 17 not found' >&2; exit 1; }
java_version="$("$JAVA_HOME/bin/java" -version 2>&1)"
[[ "$java_version" == *'"17.'* ]] || { echo "Expected JDK 17, got: $java_version" >&2; exit 1; }
printf '%s\n' "$java_version" | grep -m 1 'version "17\.'

cd "$repo_dir/yshop-drink-boot3"
mvn -B -ntp -pl yshop-server -am -DskipTests package
jar_path="$PWD/yshop-server/target/yshop-server.jar"
[[ -f "$jar_path" ]] || { echo "Maven finished without creating $jar_path" >&2; exit 1; }
echo "Backend package ready: $jar_path"
