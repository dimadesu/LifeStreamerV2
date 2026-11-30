#!/usr/bin/env bash
# Build script for compiling the embedded MediaMTX (RTMP + SRT) Go mobile wrapper
# into app/libs/mediamtx.aar without modifying the mediamtx git submodule.
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
MEDIAMTX_DIR="$ROOT_DIR/mediamtx"
WRAPPER_DIR="$ROOT_DIR/mediamtx-wrapper"
OUT_DIR="$ROOT_DIR/app/libs"
OUT_AAR="$OUT_DIR/mediamtx.aar"

LOCAL_GO_ROOT="$ROOT_DIR/.gradle/go-toolchain"
export PATH="$PATH:/opt/homebrew/bin:/usr/local/go/bin:$HOME/go/bin:$LOCAL_GO_ROOT/go/bin:$LOCAL_GO_ROOT/gopath/bin"

# Auto-bootstrap a local portable Go toolchain inside .gradle/go-toolchain if 'go' is not installed
if ! command -v go >/dev/null 2>&1; then
    GO_VERSION="1.27.4"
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

    GO_TARBALL="go${GO_VERSION}.${OS}-${GO_ARCH}.tar.gz"
    GO_URL="https://go.dev/dl/${GO_TARBALL}"

    echo "'go' not found on system. Bootstrapping local Go ${GO_VERSION} (${OS}/${GO_ARCH}) into $LOCAL_GO_ROOT..."
    mkdir -p "$LOCAL_GO_ROOT"
    TMP_TAR="$LOCAL_GO_ROOT/$GO_TARBALL"
    curl -fL "$GO_URL" -o "$TMP_TAR"
    rm -rf "$LOCAL_GO_ROOT/go"
    tar -C "$LOCAL_GO_ROOT" -xzf "$TMP_TAR"
    rm -f "$TMP_TAR"

    export GOROOT="$LOCAL_GO_ROOT/go"
    export GOPATH="$LOCAL_GO_ROOT/gopath"
    export PATH="$GOROOT/bin:$GOPATH/bin:$PATH"
fi

# Ensure GOPATH/bin is in PATH so newly installed gomobile/gobind are found
export PATH="$(go env GOPATH)/bin:$PATH"

if ! command -v gomobile >/dev/null 2>&1 || ! command -v gobind >/dev/null 2>&1; then
    echo "Installing gomobile and gobind..."
    go install golang.org/x/mobile/cmd/gomobile@latest
    go install golang.org/x/mobile/cmd/gobind@latest
    gomobile init
fi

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

# Ensure ANDROID_NDK_HOME points to an installed NDK (prefer 28+ or 29+ for 16KB page size alignment)
if [[ -z "${ANDROID_NDK_HOME:-}" && -d "$ANDROID_HOME/ndk" ]]; then
    LATEST_NDK=$(ls -1 "$ANDROID_HOME/ndk" | sort -V | tail -n 1)
    if [[ -n "$LATEST_NDK" ]]; then
        export ANDROID_NDK_HOME="$ANDROID_HOME/ndk/$LATEST_NDK"
    fi
fi

echo "Using Go: $(go version)"
echo "Using ANDROID_HOME: $ANDROID_HOME"
echo "Using ANDROID_NDK_HOME: ${ANDROID_NDK_HOME:-default}"

mkdir -p "$OUT_DIR"

# Temporarily copy mtxmobile.go into mediamtx/pkg/mtxmobile and clean it up on exit
# so the mediamtx submodule working tree stays 100% clean and unmodified.
cleanup() {
    rm -rf "$MEDIAMTX_DIR/pkg"
    mv -f "$MEDIAMTX_DIR/.go.mod.bak" "$MEDIAMTX_DIR/go.mod" 2>/dev/null || true
    mv -f "$MEDIAMTX_DIR/.go.sum.bak" "$MEDIAMTX_DIR/go.sum" 2>/dev/null || true
}
trap cleanup EXIT

cp "$MEDIAMTX_DIR/go.mod" "$MEDIAMTX_DIR/.go.mod.bak"
cp "$MEDIAMTX_DIR/go.sum" "$MEDIAMTX_DIR/.go.sum.bak"
mkdir -p "$MEDIAMTX_DIR/pkg/mtxmobile"
cp "$WRAPPER_DIR/mtxmobile.go" "$MEDIAMTX_DIR/pkg/mtxmobile/mtxmobile.go"

cd "$MEDIAMTX_DIR"

go get golang.org/x/mobile/bind@latest

echo "Building $OUT_AAR with 16KB page alignment..."
gomobile bind \
    -v \
    -target=android/arm64,android/arm,android/386,android/amd64 \
    -androidapi 24 \
    -javapkg=com.dimadesu.lifestreamer.mediamtx \
    -trimpath \
    -ldflags="-s -w -extldflags '-Wl,-z,max-page-size=16384'" \
    -o "$OUT_AAR" \
    ./pkg/mtxmobile

echo "Successfully built:"
ls -lh "$OUT_AAR"
