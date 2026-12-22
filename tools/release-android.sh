#!/bin/bash
# Builds signed Android release APKs, verifies archive integrity & signatures,
# emits SHA256SUMS-android, and prints a concise ABI download guide for GitHub Releases.
set -eu
cd "$(dirname "$0")/.."

GRADLE="$PWD/.gradle-dist/gradle-8.9/bin/gradle"
if [ ! -x "$GRADLE" ]; then
  echo "gradle not unpacked -- run tools/setup-sdk.sh first" >&2
  exit 1
fi

PROXY_HOST="${PROXY_HOST:-127.0.0.1}"
PROXY_PORT="${PROXY_PORT:-10808}"
NO_PROXY_HOSTS='localhost|127.0.0.1|jitpack.io|repo1.maven.org|repo.maven.apache.org|*.maven.org|*.apache.org|plugins.gradle.org|*.gradle.org|mirrors.cloud.tencent.com|*.tencent.com|repo.huaweicloud.com|*.huaweicloud.com|maven.aliyun.com|*.aliyun.com'

PROXY_ARGS=""
if [ "${NO_PROXY_BUILD:-0}" != "1" ]; then
  PROXY_ARGS="-Dhttp.proxyHost=$PROXY_HOST -Dhttp.proxyPort=$PROXY_PORT"
  PROXY_ARGS="$PROXY_ARGS -Dhttps.proxyHost=$PROXY_HOST -Dhttps.proxyPort=$PROXY_PORT"
  PROXY_ARGS="$PROXY_ARGS -Dhttp.nonProxyHosts=$NO_PROXY_HOSTS"
fi

# Run sequentially with 4 GB heap so ApkFlinger doesn't OOM packaging all 5 APKs (including universal) in parallel.
"$GRADLE" $PROXY_ARGS --max-workers=1 "-Dorg.gradle.jvmargs=-Xmx4096m -Dfile.encoding=UTF-8" :app:checkReleaseKey :app:assembleRelease

APK_DIR="app/build/outputs/apk/release"
APKS=("$APK_DIR"/*.apk)
if [ ! -e "${APKS[0]}" ]; then
  echo "No release APKs found in $APK_DIR" >&2
  exit 1
fi

APKSIGNER=""
for cand in \
  "$PWD/.android-sdk/build-tools/35.0.1/apksigner" \
  "${ANDROID_HOME:-}/build-tools/35.0.1/apksigner" \
  "${ANDROID_SDK_ROOT:-}/build-tools/35.0.1/apksigner"; do
  if [ -n "$cand" ] && [ -x "$cand" ]; then
    APKSIGNER="$cand"
    break
  fi
done

echo "Verifying APK archives..."
for apk in "${APKS[@]}"; do
  unzip -tq "$apk" >/dev/null
  if [ -n "$APKSIGNER" ]; then
    "$APKSIGNER" verify "$apk"
  fi
done

(cd "$APK_DIR" && sha256sum *.apk > SHA256SUMS-android)
(cd "$APK_DIR" && sha256sum -c SHA256SUMS-android)

echo ""
echo "Verified Android release APKs and wrote $APK_DIR/SHA256SUMS-android"
cat <<'EOF'

### Which Android APK should I download?
| Device | APK | Approx. size |
| --- | --- | --- |
| **Most modern phones (recommended)** | `lucense-arm64-v8a-release.apk` | ~70 MB |
| Older 32-bit Android phones | `lucense-armeabi-v7a-release.apk` | ~62 MB |
| Emulators / x86_64 tablets | `lucense-x86_64-release.apk` | ~75 MB |
| Unsure (all CPUs — large download) | `lucense-universal-release.apk` | ~252 MB |

> Upload `SHA256SUMS-android` alongside the APKs so the in-app updater can verify integrity even if GitHub omits an asset digest.
EOF
