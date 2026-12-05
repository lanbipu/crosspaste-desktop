#!/usr/bin/env bash
# Build CrossPaste from source (PRODUCTION env) and install it into /Applications.
#
# Local-only helper for running a personal build on this Mac. Official releases
# are packaged by Conveyor on macOS 26 CI; this script reproduces the parts of
# that result a plain `app:createDistributable` misses:
#
#   * Gradle runs on the pinned JBR from app/jbr.yaml (downloaded and
#     checksum-verified here), because Compose packaging rejects Homebrew JDKs.
#   * The jlink-trimmed runtime lacks java.sql / java.management / jdk.unsupported,
#     so the bundle's runtime is replaced with the full JBR (as shipped officially).
#   * Compose packaging sets compose.application.resources.dir=$APPDIR/resources
#     (Contents/app/resources), whereas MacosAppPathProvider expects Conveyor's
#     Contents/Resources layout to derive both the .app root and runtime lib dir.
#     The script rewrites it to $APPDIR/../Resources, places libcrypto.3.dylib in
#     Contents/runtime/Contents/Home/lib (without it pairing v3 is disabled), and
#     bundles app/script/mac_start.sh as Contents/bin/start.sh for in-app restart.
#   * MacosApi.swift uses macOS 26 SDK APIs (NSGlassEffectView). With an older
#     SDK the dylib is compiled from a copy that drops the Liquid Glass branch
#     (falls back to NSVisualEffectView, which is what macOS < 26 uses anyway).
#   * Java ignores HTTPS_PROXY, so a detected proxy is passed to Gradle, and
#     dependency downloads are retried on flaky networks.
#   * Gradle outputs an intermediate app/build/compose/binaries/main/app/crosspaste.app
#     bundle that macOS Spotlight indexes as a duplicate "crosspaste" entry.
#     The script moves it under a .noindex cache directory so Spotlight ignores
#     it while --skip-build can still reuse it.
#   * The result is signed (no hardened runtime) for local use with the fixed
#     identity from scripts/create-local-codesign-identity.sh, so the Accessibility
#     grant survives reinstalls. Without it the bundle is ad-hoc signed, and every
#     reinstall needs it granted again.
#   * A self-signed build has no Team ID, so the keychain trusts it by cdhash, which
#     changes on every build. The bundle therefore sets
#     -Dcrosspaste.localSecretStore=file: the AES key that encrypts secure.data moves
#     from the keychain to encrypt/secure.key (mode 0600) on first launch (one last
#     keychain prompt), so later reinstalls don't prompt. Any process running as this
#     user can read that file.
#
# Usage: scripts/install-local-macos.sh [--no-launch] [--skip-build]
#   --no-launch   install but do not start the app
#   --skip-build  reuse the last app:createDistributable output
#
# Environment:
#   INSTALL_DIR        install location (default /Applications)
#   CROSSPASTE_PROXY   host:port for Gradle/curl, or "none" (default: HTTPS_PROXY,
#                      then the macOS system HTTPS proxy)
#   GRADLE_RETRIES     Gradle attempts on network errors (default 5)
#   CODESIGN_IDENTITY  signing identity (default "CrossPaste Local"; "-" forces ad-hoc)

set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

INSTALL_DIR="${INSTALL_DIR:-/Applications}"
APP_NAME="CrossPaste.app"
GRADLE_RETRIES="${GRADLE_RETRIES:-5}"
LAUNCH=1
SKIP_BUILD=0

for arg in "$@"; do
    case "$arg" in
        --no-launch) LAUNCH=0 ;;
        --skip-build) SKIP_BUILD=1 ;;
        -h | --help)
            awk 'NR == 1 { next } /^#/ { sub(/^# ?/, ""); print; next } { exit }' "$0"
            exit 0
            ;;
        *)
            echo "Unknown option: $arg" >&2
            exit 2
            ;;
    esac
done

log() { printf '\n==> %s\n' "$*"; }
warn() { printf 'WARN: %s\n' "$*" >&2; }
die() {
    printf 'ERROR: %s\n' "$*" >&2
    exit 1
}

[ "$(uname -s)" = "Darwin" ] || die "macOS only"
command -v swiftc > /dev/null || die "swiftc not found; install Xcode Command Line Tools (xcode-select --install)"

case "$(uname -m)" in
    arm64)
        JBR_KEY=osx-aarch64
        OPENSSL_TARGET=macos-arm64
        SWIFT_TARGET=arm64-apple-macos11
        ARCH_DIR=darwin-aarch64
        ;;
    x86_64)
        JBR_KEY=osx-x64
        OPENSSL_TARGET=macos-x64
        SWIFT_TARGET=x86_64-apple-macos10.15
        ARCH_DIR=darwin-x86-64
        ;;
    *) die "unsupported architecture $(uname -m)" ;;
esac

WORK="$(mktemp -d -t crosspaste-install)"
trap 'rm -rf "$WORK"' EXIT
BUILD_LOG="$ROOT/app/build/local-install-gradle.log"

# region Proxy
detect_proxy() {
    if [ -n "${CROSSPASTE_PROXY:-}" ]; then
        [ "$CROSSPASTE_PROXY" = "none" ] || echo "$CROSSPASTE_PROXY"
        return
    fi
    local p="${HTTPS_PROXY:-${https_proxy:-}}"
    if [ -n "$p" ]; then
        p="${p#*://}"
        p="${p%%/*}"
        echo "${p##*@}"
        return
    fi
    local sys
    sys="$(scutil --proxy 2> /dev/null || true)"
    if echo "$sys" | awk '$1 == "HTTPSEnable" { e = $3 } END { exit e != 1 }'; then
        local host port
        host="$(echo "$sys" | awk '$1 == "HTTPSProxy" { print $3 }')"
        port="$(echo "$sys" | awk '$1 == "HTTPSPort" { print $3 }')"
        if [ -n "$host" ] && [ -n "$port" ]; then
            echo "$host:$port"
        fi
    fi
    return 0
}

PROXY="$(detect_proxy)"
GRADLE_ARGS=(
    -Dorg.gradle.internal.repository.max.retries=10
    -Dorg.gradle.internal.repository.initial.backoff=2000
)
CURL_ARGS=(-fL --retry 5 --retry-all-errors)
if [ -n "$PROXY" ]; then
    PROXY_HOST="${PROXY%:*}"
    PROXY_PORT="${PROXY##*:}"
    GRADLE_ARGS+=(
        "-Dhttp.proxyHost=$PROXY_HOST" "-Dhttp.proxyPort=$PROXY_PORT"
        "-Dhttps.proxyHost=$PROXY_HOST" "-Dhttps.proxyPort=$PROXY_PORT"
        "-Dhttp.nonProxyHosts=localhost|127.0.0.1|*.local"
    )
    CURL_ARGS+=(--proxy "http://$PROXY")
    echo "Using proxy $PROXY"
fi
# endregion

# region JBR
# Reads `<field>` under the two-space-indented `<key>:` block of a yaml file.
yaml_field() {
    awk -v key="  $2:" -v field="$3:" '
        $0 == key { found = 1; next }
        found && /^  [^ ]/ { exit }
        found && $1 == field { print $2; exit }
    ' "$1"
}

JBR_URL="$(yaml_field app/jbr.yaml "$JBR_KEY" url)"
JBR_SHA512="$(yaml_field app/jbr.yaml "$JBR_KEY" sha512)"
[ -n "$JBR_URL" ] && [ -n "$JBR_SHA512" ] || die "no $JBR_KEY entry in app/jbr.yaml"
JBR_TAR="app/jbr/$(basename "$JBR_URL")"
JBR_DIR="app/jbr/extracted/$(basename "$JBR_URL" .tar.gz)"

mkdir -p app/jbr/extracted
if [ ! -f "$JBR_TAR" ]; then
    log "Downloading $(basename "$JBR_URL")"
    curl "${CURL_ARGS[@]}" -o "$JBR_TAR.part" "$JBR_URL"
    mv "$JBR_TAR.part" "$JBR_TAR"
fi
echo "$JBR_SHA512  $JBR_TAR" | shasum -a 512 -c - > /dev/null || {
    rm -f "$JBR_TAR"
    die "JBR checksum mismatch; deleted $JBR_TAR, rerun to download again"
}
if [ ! -x "$JBR_DIR/Contents/Home/bin/java" ]; then
    log "Extracting JBR"
    rm -rf "$JBR_DIR"
    tar -xzf "$JBR_TAR" -C app/jbr/extracted
fi
[ -x "$JBR_DIR/Contents/Home/bin/java" ] || die "JBR not found at $JBR_DIR after extraction"
export JAVA_HOME="$ROOT/$JBR_DIR/Contents/Home"
# endregion

if [ "$SKIP_BUILD" -eq 0 ]; then
    # region Swift dylib
    log "Compiling libMacosApi.dylib"
    SWIFT_SRC="app/src/desktopMain/swift/MacosApi.swift"
    SWIFT_OUT="app/build/generated/swift/$ARCH_DIR/libMacosApi.dylib"
    mkdir -p "$(dirname "$SWIFT_OUT")"
    if ! swiftc -emit-library "$SWIFT_SRC" -target "$SWIFT_TARGET" -o "$SWIFT_OUT" 2> "$WORK/swift.log"; then
        grep -q 'NSGlassEffect' "$WORK/swift.log" || {
            cat "$WORK/swift.log" >&2
            die "swiftc failed"
        }
        warn "SDK $(xcrun --show-sdk-version) lacks macOS 26 Liquid Glass APIs; building without them"
        sed 's/#if arch(arm64)/#if compiler(>=6.2)/' "$SWIFT_SRC" > "$WORK/MacosApi.swift"
        swiftc -emit-library "$WORK/MacosApi.swift" -target "$SWIFT_TARGET" -o "$SWIFT_OUT"
    fi
    # endregion

    # region Gradle
    log "Building app (PRODUCTION), log: $BUILD_LOG"
    mkdir -p "$(dirname "$BUILD_LOG")"
    built=0
    for ((attempt = 1; attempt <= GRADLE_RETRIES; attempt++)); do
        if ./gradlew "${GRADLE_ARGS[@]}" \
            app:createDistributable app:prepareOpenSslLibs -x compileSwift \
            -PappEnv=PRODUCTION "-PopenSslTargets=$OPENSSL_TARGET" \
            --console=plain > "$BUILD_LOG" 2>&1; then
            built=1
            break
        fi
        if ! grep -qE 'Could not (GET|HEAD|resolve|download)|handshake|Connection reset|timed out' "$BUILD_LOG"; then
            grep -v '^w: ' "$BUILD_LOG" | grep -A20 'What went wrong' >&2 || tail -40 "$BUILD_LOG" >&2
            die "Gradle build failed"
        fi
        warn "network error on attempt $attempt/$GRADLE_RETRIES, retrying"
    done
    [ "$built" -eq 1 ] || die "Gradle build kept failing on network errors; see $BUILD_LOG"
    ./gradlew --stop > /dev/null 2>&1 || true
    # endregion
fi

# region Stage bundle
BUILT_APP="app/build/compose/binaries/main/app/crosspaste.app"
CACHED_APP="app/build/local-install.noindex/crosspaste.app"
LIBCRYPTO="app/openssl/$OPENSSL_TARGET/libcrypto.3.dylib"
LSREGISTER="/System/Library/Frameworks/CoreServices.framework/Frameworks/LaunchServices.framework/Support/lsregister"
if [ -d "$BUILT_APP" ]; then
    # Move the intermediate Gradle .app out of Spotlight-indexed directories
    # while keeping it cached for --skip-build.
    [ -x "$LSREGISTER" ] && "$LSREGISTER" -u "$ROOT/$BUILT_APP" > /dev/null 2>&1 || true
    rm -rf "$CACHED_APP"
    mkdir -p "$(dirname "$CACHED_APP")"
    mv "$BUILT_APP" "$CACHED_APP"
fi
[ -d "$CACHED_APP" ] || die "$CACHED_APP not found; run without --skip-build"
[ -f "$LIBCRYPTO" ] || die "$LIBCRYPTO not found; run without --skip-build"

log "Assembling $APP_NAME"
STAGE="$WORK/$APP_NAME"
cp -R "$CACHED_APP" "$STAGE"
rm -rf "$STAGE/Contents/runtime"
cp -R "$JBR_DIR" "$STAGE/Contents/runtime"
chmod -R u+w "$STAGE"
rm -rf "$STAGE/Contents/runtime/Contents/Home/"{jmods,include,demo,man}
cp "$LIBCRYPTO" "$STAGE/Contents/runtime/Contents/Home/lib/"
mkdir -p "$STAGE/Contents/bin"
cp "app/script/mac_start.sh" "$STAGE/Contents/bin/start.sh"
chmod +x "$STAGE/Contents/bin/start.sh"
if [ -d "$STAGE/Contents/app/resources" ]; then
    cp -Rn "$STAGE/Contents/app/resources/." "$STAGE/Contents/Resources/" 2> /dev/null || true
fi
APP_CFG="$STAGE/Contents/app/crosspaste.cfg"
[ -f "$APP_CFG" ] || die "$APP_CFG not found"
grep -q '^\[JavaOptions\]$' "$APP_CFG" || die "no [JavaOptions] section in $APP_CFG"
sed -i '' 's|^java-options=-Dcompose\.application\.resources\.dir=\$APPDIR/resources$|java-options=-Dcompose.application.resources.dir=$APPDIR/../Resources|' "$APP_CFG"
grep -q '^java-options=-Dcompose\.application\.resources\.dir=\$APPDIR/\.\./Resources$' "$APP_CFG" ||
    die "unexpected compose.application.resources.dir entry in $APP_CFG"
grep -q 'crosspaste.localSecretStore=' "$APP_CFG" ||
    echo 'java-options=-Dcrosspaste.localSecretStore=file' >> "$APP_CFG"
xattr -cr "$STAGE"
SIGN_IDENTITY="${CODESIGN_IDENTITY:-CrossPaste Local}"
if [ "$SIGN_IDENTITY" != "-" ] &&
    ! security find-identity -v -p codesigning | grep -qF "\"$SIGN_IDENTITY\""; then
    warn "no code-signing identity \"$SIGN_IDENTITY\"; signing ad-hoc, so this install needs" \
        "Accessibility and keychain access granted again (run scripts/create-local-codesign-identity.sh once)"
    SIGN_IDENTITY="-"
fi
codesign --force --deep --sign "$SIGN_IDENTITY" "$STAGE" 2> "$WORK/codesign.log" || {
    cat "$WORK/codesign.log" >&2
    die "codesign failed"
}
codesign --verify --deep --strict "$STAGE" || die "code signature verification failed"
# endregion

# region Install
TARGET="$INSTALL_DIR/$APP_NAME"
if pgrep -f "$TARGET/Contents/MacOS/" > /dev/null; then
    log "Quitting running CrossPaste"
    osascript -e 'quit app "CrossPaste"' > /dev/null 2>&1 || true
    for _ in 1 2 3 4 5 6 7 8 9 10; do
        pgrep -f "$TARGET/Contents/MacOS/" > /dev/null || break
        sleep 1
    done
    pkill -f "$TARGET/Contents/MacOS/" || true
    sleep 1
fi
launchctl bootout "gui/$(id -u)/com.crosspaste.mac" > /dev/null 2>&1 || true

log "Installing to $TARGET"
rm -rf "$TARGET"
ditto "$STAGE" "$TARGET"
# endregion

if [ "$LAUNCH" -eq 0 ]; then
    echo "Installed. Start it with: open \"$TARGET\""
    exit 0
fi

# region Launch check
APP_LOG="$HOME/Library/Application Support/CrossPaste/logs/crosspaste.log"
start_line=0
[ -f "$APP_LOG" ] && start_line="$(wc -l < "$APP_LOG" | tr -d ' ')"
log "Launching"
open "$TARGET"

new_lines() { [ -f "$APP_LOG" ] && tail -n "+$((start_line + 1))" "$APP_LOG" || true; }
started=0
for _ in $(seq 1 60); do
    if new_lines | grep -q 'Server started at port'; then
        started=1
        break
    fi
    sleep 1
done

[ "$started" -eq 1 ] || die "app did not report 'Server started' within 60s; check $APP_LOG"
new_lines | grep -q 'pairing v3 libcrypto loaded' ||
    warn "pairing v3 libcrypto not loaded; check $APP_LOG"
errors="$(new_lines | grep -c ' ERROR ' || true)"
echo "CrossPaste is running ($(new_lines | grep -o 'Server started at port [0-9]*' | head -1)); ERROR lines since launch: $errors"
# endregion
