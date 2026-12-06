#!/usr/bin/env bash
set -euo pipefail

# The application pins a locally built MyBatis 3.5.19 with a newer shaded OGNL.
# Build it from an exact upstream tag rather than silently using plain 3.5.19.
expected_commit=ee0d4f4831ffdd311b0183c202f4ad6492a3f404
local_version=3.5.19-river-ognl3.4.16
temporary_jdk=/tmp/somtop-jdk17/jdk-17.0.21.1+2/Contents/Home

if [[ -x "$temporary_jdk/bin/java" ]]; then
  export JAVA_HOME="$temporary_jdk"
else
  export JAVA_HOME="$(/usr/libexec/java_home -v 17)"
fi
java_version="$("$JAVA_HOME/bin/java" -version 2>&1)"
[[ "$java_version" == *'version "17.'* ]] || {
  echo 'JDK 17 is required' >&2; exit 1;
}

build_dir="$(mktemp -d /tmp/somtop-mybatis.XXXXXX)"
trap 'rm -rf "$build_dir"' EXIT
cached_source=/tmp/somtop-mybatis-3.5.19
if [[ -d "$cached_source/.git" ]] &&
   [[ "$(git -C "$cached_source" rev-parse HEAD)" == "$expected_commit" ]]; then
  echo 'Using verified local MyBatis source cache.'
  cp -R "$cached_source" "$build_dir/src"
else
  echo 'Local source cache absent; cloning official MyBatis tag.'
  git clone --quiet --depth 1 --branch mybatis-3.5.19 https://github.com/mybatis/mybatis-3.git "$build_dir/src"
fi
actual_commit="$(git -C "$build_dir/src" rev-parse HEAD)"
[[ "$actual_commit" == "$expected_commit" ]] || {
  echo "Unexpected upstream MyBatis commit: $actual_commit" >&2; exit 1;
}

python3 - "$build_dir/src/pom.xml" "$local_version" <<'PY'
from pathlib import Path
import sys

path, local_version = Path(sys.argv[1]), sys.argv[2]
pom = path.read_text()
upstream_version = '<version>3.5.19</version>'
upstream_ognl = '<version>3.4.4</version>'
assert pom.count(upstream_version) == 1, 'unexpected upstream MyBatis version layout'
assert pom.count(upstream_ognl) == 1, 'unexpected upstream OGNL version layout'
path.write_text(pom.replace(upstream_version, f'<version>{local_version}</version>', 1)
                   .replace(upstream_ognl, '<version>3.4.16</version>', 1))
PY

cd "$build_dir/src"
mvn -B -ntp -DskipTests -Dmaven.javadoc.skip=true install

artifact="$HOME/.m2/repository/org/mybatis/mybatis/$local_version/mybatis-$local_version.jar"
[[ -f "$artifact" ]] || { echo "Local MyBatis jar missing: $artifact" >&2; exit 1; }
"$JAVA_HOME/bin/jar" tf "$artifact" > "$build_dir/jar-contents.txt"
grep -q '^org/apache/ibatis/ognl/Ognl.class$' "$build_dir/jar-contents.txt" || {
  echo 'The rebuilt jar does not contain shaded OGNL' >&2; exit 1;
}
echo "Installed local MyBatis $local_version with shaded OGNL. Re-run infra/dev/build-backend.sh."
