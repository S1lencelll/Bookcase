#!/usr/bin/env bash
# Seed the wrapper's cache on a fresh macOS runner before booting the simulator.
set -euo pipefail
properties=gradle/wrapper/gradle-wrapper.properties
grep -Fq 'distributionUrl=https\://services.gradle.org/distributions/gradle-8.9-bin.zip' "$properties" ||
    { ./gradlew --version; exit; }
sha=$(sed -n 's/^distributionSha256Sum=//p' "$properties" | tr -d '\r')
test "${#sha}" = 64
# Gradle 8.9 cache key for the distributionUrl above. Only the wrapper unpacks the archive.
folder="${GRADLE_USER_HOME:-$HOME/.gradle}/wrapper/dists/gradle-8.9-bin/90cnw93cvbtalezasaz0blq0a"
if [[ ! -f "$folder/gradle-8.9-bin.zip.ok" || ! -x "$folder/gradle-8.9/bin/gradle" ]]; then
  mkdir -p "$folder"
  tmp=$(mktemp "$folder/reader.XXXXXX")
  trap 'rm -f -- "$tmp"' EXIT
  for url in \
    https://github.com/gradle/gradle-distributions/releases/download/v8.9.0/gradle-8.9-bin.zip \
    https://downloads.gradle.org/distributions/gradle-8.9-bin.zip \
    https://services.gradle.org/distributions/gradle-8.9-bin.zip; do
    if curl --proto '=https' --proto-redir '=https' -fsSL --retry 2 --retry-all-errors \
        --connect-timeout 15 --max-time 180 -o "$tmp" "$url" &&
        [[ "$(shasum -a 256 "$tmp" | awk '{print $1}')" == "$sha" ]]; then
      mv "$tmp" "$folder/gradle-8.9-bin.zip"
      break
    fi
  done
fi
./gradlew --version
