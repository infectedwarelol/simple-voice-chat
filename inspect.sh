#!/usr/bin/env bash
set -uo pipefail

cd "$(dirname "$0")" || exit 1

required_java="$(grep -E '^java_version=' gradle.properties | cut -d= -f2)"
java_home_var="JAVA_HOME_${required_java}"
java_home="${!java_home_var:-/usr/lib/jvm/java-${required_java}-openjdk}"
gradle_java_home="${JAVA_HOME_25:-/usr/lib/jvm/java-25-openjdk}"
paper_sources="paper"
checked_sources=(common common-client paper)
errors=0
warnings=0

error() {
    echo "error: $*"
    errors=$((errors + 1))
}

warning() {
    echo "warning: $*"
    warnings=$((warnings + 1))
}

build_log="$(mktemp)"
trap 'rm -f "$build_log"' EXIT

echo "==> Building (Java $required_java)"
if [[ ! -x "$java_home/bin/java" || ! -x "$gradle_java_home/bin/java" ]]; then
    error "JDK $required_java not found at $java_home (set $java_home_var)"
elif ! JAVA_HOME="$gradle_java_home" ./gradlew --configure-on-demand :common:test :paper:build :fabric:build --console=plain >"$build_log" 2>&1; then
    error "gradle build failed: $(grep -m1 -E 'error:|What went wrong' -A1 "$build_log" | tail -n1 || echo 'see gradle output')"
fi
while IFS= read -r line; do
    warning "javac: $line"
done < <(grep -E '/(common|common-client|paper|fabric)/.*\.java:[0-9]+: warning: ' "$build_log")

echo "==> Checking jars"
compgen -G "$paper_sources/build/libs/*.jar" >/dev/null || error "no Paper jar in $paper_sources/build/libs"
compgen -G "fabric/build/libs/*.jar" >/dev/null || error "no Fabric jar in fabric/build/libs"

echo "==> Checking paper-plugin.yml"
plugin_yml="$paper_sources/src/main/resources/paper-plugin.yml"
if [[ ! -f "$plugin_yml" ]]; then
    error "$plugin_yml is missing"
elif ! grep -qE '^folia-supported: true' "$plugin_yml"; then
    error "$plugin_yml does not declare folia-supported: true"
fi

echo "==> Checking Paper sources"
while IFS= read -r line; do
    error "BukkitScheduler use: $line"
done < <(grep -rnE 'getScheduler\(\)|BukkitRunnable|BukkitScheduler' --include=*.java "$paper_sources")

echo "==> Checking screen share sources"
while IFS= read -r line; do
    warning "unfinished: $line"
done < <(grep -rnE 'TODO|FIXME|XXX' --include=*.java "${checked_sources[@]}" | grep -i 'screenshare')

echo "==> $errors error(s), $warnings warning(s)"
[[ $errors -eq 0 && $warnings -eq 0 ]]
