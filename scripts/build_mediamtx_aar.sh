#!/usr/bin/env bash
# Build script for compiling the embedded MediaMTX (RTMP + SRT) Go mobile wrapper
# into app/libs/mediamtx.aar against the pinned upstream MediaMTX source archive.
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
WRAPPER_DIR="$ROOT_DIR/mediamtx-wrapper"
TOOLCHAIN_FILE="$WRAPPER_DIR/toolchain.env"
OUT_DIR="$ROOT_DIR/app/libs"
OUT_AAR="$OUT_DIR/mediamtx.aar"

if [[ ! -f "$TOOLCHAIN_FILE" ]]; then
    echo "Error: Missing toolchain config: $TOOLCHAIN_FILE" >&2
    exit 1
fi
# shellcheck source=../mediamtx-wrapper/toolchain.env
source "$TOOLCHAIN_FILE"
# shellcheck source=./mediamtx_common.sh
source "$SCRIPT_DIR/mediamtx_common.sh"

ensure_mediamtx_source

LOCAL_GO_ROOT="$ROOT_DIR/.gradle/go-toolchain"
TOOLS_BIN="$LOCAL_GO_ROOT/bin"
export PATH="$PATH:/opt/homebrew/bin:/usr/local/go/bin:$HOME/go/bin:$LOCAL_GO_ROOT/go/bin"

# Keep modules and compiled packages under the path restored by CI.
configure_go_cache

# Auto-bootstrap a local portable Go toolchain inside .gradle/go-toolchain if 'go' is not installed
if ! command -v go >/dev/null 2>&1; then
    OS="$(uname -s | tr '[:upper:]' '[:lower:]')"
    ARCH="$(uname -m)"
    case "$ARCH" in
        x86_64|amd64) GO_ARCH="amd64" ;;
        arm64|aarch64) GO_ARCH="arm64" ;;
        *)
            echo "Error: Unsupported architecture '$ARCH' for automatic Go bootstrap." >&2
            exit 1
            ;;
    esac

    SHA_VAR="GO_SHA256_$(printf '%s_%s' "$OS" "$GO_ARCH" | tr '[:lower:]' '[:upper:]')"
    EXPECTED_SHA256="${!SHA_VAR:-}"
    if [[ -z "$EXPECTED_SHA256" ]]; then
        echo "Error: No pinned SHA-256 checksum for Go ${GO_VERSION} (${OS}/${GO_ARCH}) in $TOOLCHAIN_FILE." >&2
        echo "Install Go ${GO_VERSION}+ manually or add ${SHA_VAR} to $TOOLCHAIN_FILE." >&2
        exit 1
    fi

    GO_TARBALL="go${GO_VERSION}.${OS}-${GO_ARCH}.tar.gz"
    GO_URL="https://go.dev/dl/${GO_TARBALL}"

    echo "'go' not found on system. Bootstrapping local Go ${GO_VERSION} (${OS}/${GO_ARCH}) into $LOCAL_GO_ROOT..."
    mkdir -p "$LOCAL_GO_ROOT"
    TMP_TAR="$LOCAL_GO_ROOT/$GO_TARBALL"
    curl -fsSL "$GO_URL" -o "$TMP_TAR"
    if ! verify_sha256 "$TMP_TAR" "$EXPECTED_SHA256"; then
        rm -f "$TMP_TAR"
        exit 1
    fi
    rm -rf "$LOCAL_GO_ROOT/go"
    tar -C "$LOCAL_GO_ROOT" -xzf "$TMP_TAR"
    rm -f "$TMP_TAR"

    export GOROOT="$LOCAL_GO_ROOT/go"
    export PATH="$GOROOT/bin:$PATH"
fi

require_go_version

# Install pinned gomobile and gobind into an isolated project-local bin dir
# so builds do not depend on whatever version happens to be in global GOPATH/bin.
TOOLS_STAMP="$TOOLS_BIN/.gomobile-version"
mkdir -p "$TOOLS_BIN"
if [[ ! -x "$TOOLS_BIN/gomobile" || ! -x "$TOOLS_BIN/gobind" || "$(cat "$TOOLS_STAMP" 2>/dev/null || true)" != "$GOMOBILE_VERSION" ]]; then
    echo "Installing pinned gomobile and gobind (${GOMOBILE_VERSION}) into $TOOLS_BIN..."
    GOBIN="$TOOLS_BIN" go install "golang.org/x/mobile/cmd/gomobile@${GOMOBILE_VERSION}"
    GOBIN="$TOOLS_BIN" go install "golang.org/x/mobile/cmd/gobind@${GOMOBILE_VERSION}"
    "$TOOLS_BIN/gomobile" init
    printf '%s\n' "$GOMOBILE_VERSION" > "$TOOLS_STAMP"
fi
export PATH="$TOOLS_BIN:$PATH"

# Resolve ANDROID_HOME from environment, local.properties, or standard macOS location
if [[ -z "${ANDROID_HOME:-}" ]]; then
    if [[ -f "$ROOT_DIR/local.properties" ]]; then
        SDK_DIR=$(grep '^sdk\.dir=' "$ROOT_DIR/local.properties" | cut -d'=' -f2- | tr -d '\r')
        if [[ -n "$SDK_DIR" && -d "$SDK_DIR" ]]; then
            export ANDROID_HOME="$SDK_DIR"
        fi
    fi
fi
if [[ -z "${ANDROID_HOME:-}" && -d "$HOME/Library/Android/sdk" ]]; then
    export ANDROID_HOME="$HOME/Library/Android/sdk"
fi

if [[ -z "${ANDROID_HOME:-}" || ! -d "$ANDROID_HOME" ]]; then
    echo "Error: ANDROID_HOME not found. Set ANDROID_HOME or configure sdk.dir in local.properties." >&2
    exit 1
fi

# Resolve ANDROID_NDK_HOME: always use the pinned NDK_VERSION (matching bond-bunny) for 16KB
# page alignment, even when a hosted runner preconfigures ANDROID_NDK_HOME to another version.
if [[ -d "$ANDROID_HOME/ndk/$NDK_VERSION" ]]; then
    if [[ -n "${ANDROID_NDK_HOME:-}" && "$ANDROID_NDK_HOME" != "$ANDROID_HOME/ndk/$NDK_VERSION" ]]; then
        echo "Warning: ANDROID_NDK_HOME is set to $ANDROID_NDK_HOME; using pinned NDK $NDK_VERSION instead." >&2
    fi
    export ANDROID_NDK_HOME="$ANDROID_HOME/ndk/$NDK_VERSION"
fi

if [[ -z "${ANDROID_NDK_HOME:-}" || ! -d "$ANDROID_NDK_HOME" ]]; then
    echo "Error: Android NDK $NDK_VERSION not found. Install it via Android SDK Manager." >&2
    exit 1
fi
NDK_PROPERTIES="$ANDROID_NDK_HOME/source.properties"
NDK_REVISION=""
if [[ -f "$NDK_PROPERTIES" ]]; then
    NDK_REVISION="$(sed -n 's/^Pkg\.Revision = //p' "$NDK_PROPERTIES" | head -n 1)"
fi
if [[ "$NDK_REVISION" != "$NDK_VERSION" ]]; then
    echo "Error: ANDROID_NDK_HOME must use NDK $NDK_VERSION, but resolved to $ANDROID_NDK_HOME." >&2
    echo "Install NDK $NDK_VERSION or unset ANDROID_NDK_HOME." >&2
    exit 1
fi

echo "Using MediaMTX: $MEDIAMTX_COMMIT ($MEDIAMTX_SRC_DIR)"
echo "Using Go: $(go version)"
echo "Using gomobile: $GOMOBILE_VERSION ($TOOLS_BIN/gomobile)"
echo "Using ANDROID_HOME: $ANDROID_HOME"
echo "Using ANDROID_NDK_HOME: $ANDROID_NDK_HOME"

mkdir -p "$OUT_DIR"

# Stage into a dedicated build worktree under .gradle/ so the cached upstream source stays pristine
# (and safe if test_mediamtx_wrapper.sh runs concurrently).
WORK_DIR="$ROOT_DIR/.gradle/mediamtx-aar-build"
rm -rf "$WORK_DIR"
mkdir -p "$WORK_DIR"
trap 'rm -rf "$WORK_DIR"' EXIT

cp -R "$MEDIAMTX_SRC_DIR/." "$WORK_DIR/"
mkdir -p "$WORK_DIR/pkg/mtxmobile"
cp "$WRAPPER_DIR/mtxmobile.go" "$WORK_DIR/pkg/mtxmobile/mtxmobile.go"

cd "$WORK_DIR"

go get "golang.org/x/mobile/bind@${GOMOBILE_VERSION}"

echo "Building $OUT_AAR with 16KB page alignment..."
gomobile bind \
    -v \
    -target=android/arm64,android/arm,android/amd64 \
    -androidapi 24 \
    -javapkg=com.dimadesu.lifestreamer.mediamtx \
    -trimpath \
    -ldflags="-s -w -buildid= -extldflags '-Wl,-z,max-page-size=16384'" \
    -o "$OUT_AAR" \
    ./pkg/mtxmobile

echo "Successfully built:"
ls -lh "$OUT_AAR"
