#!/usr/bin/env bash
# Build script for compiling the embedded MediaMTX (RTMP + SRT) Go mobile wrapper
# into app/libs/mediamtx.aar without modifying the mediamtx git submodule.
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
MEDIAMTX_DIR="$ROOT_DIR/mediamtx"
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

if [[ ! -f "$MEDIAMTX_DIR/go.mod" ]]; then
    echo "Error: mediamtx git submodule is not initialized ($MEDIAMTX_DIR/go.mod not found)." >&2
    echo "Run: git submodule update --init --recursive" >&2
    exit 1
fi

LOCAL_GO_ROOT="$ROOT_DIR/.gradle/go-toolchain"
TOOLS_BIN="$LOCAL_GO_ROOT/bin"
export PATH="$PATH:/opt/homebrew/bin:/usr/local/go/bin:$HOME/go/bin:$LOCAL_GO_ROOT/go/bin"

verify_sha256() {
    local file="$1"
    local expected="$2"
    local actual=""
    if command -v sha256sum >/dev/null 2>&1; then
        actual="$(sha256sum "$file" | awk '{print $1}')"
    elif command -v shasum >/dev/null 2>&1; then
        actual="$(shasum -a 256 "$file" | awk '{print $1}')"
    else
        echo "Error: Neither sha256sum nor shasum found to verify Go download checksum." >&2
        return 1
    fi
    if [[ "$actual" != "$expected" ]]; then
        echo "Error: SHA-256 mismatch for $file" >&2
        echo "  expected: $expected" >&2
        echo "  actual:   $actual" >&2
        return 1
    fi
}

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
    export GOPATH="$LOCAL_GO_ROOT/gopath"
    export PATH="$GOROOT/bin:$PATH"
fi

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

# Resolve ANDROID_NDK_HOME: prefer the pinned NDK_VERSION (matching bond-bunny) for 16KB page alignment.
if [[ -z "${ANDROID_NDK_HOME:-}" ]]; then
    if [[ -d "$ANDROID_HOME/ndk/$NDK_VERSION" ]]; then
        export ANDROID_NDK_HOME="$ANDROID_HOME/ndk/$NDK_VERSION"
    elif [[ -d "$ANDROID_HOME/ndk" ]]; then
        LATEST_NDK=$(ls -1 "$ANDROID_HOME/ndk" | sort -V | tail -n 1)
        if [[ -n "$LATEST_NDK" ]]; then
            echo "Warning: Pinned NDK $NDK_VERSION not found in $ANDROID_HOME/ndk; falling back to $LATEST_NDK." >&2
            export ANDROID_NDK_HOME="$ANDROID_HOME/ndk/$LATEST_NDK"
        fi
    fi
fi

if [[ -z "${ANDROID_NDK_HOME:-}" || ! -d "$ANDROID_NDK_HOME" ]]; then
    echo "Error: Android NDK not found. Install NDK $NDK_VERSION via Android SDK Manager or set ANDROID_NDK_HOME." >&2
    exit 1
fi

echo "Using Go: $(go version)"
echo "Using gomobile: $GOMOBILE_VERSION ($TOOLS_BIN/gomobile)"
echo "Using ANDROID_HOME: $ANDROID_HOME"
echo "Using ANDROID_NDK_HOME: $ANDROID_NDK_HOME"

mkdir -p "$OUT_DIR"

# Temporarily copy mtxmobile.go into mediamtx/pkg/mtxmobile and clean up only what we created
# so the mediamtx submodule working tree stays 100% clean (and any future upstream pkg/ files are untouched).
cleanup() {
    rm -rf "$MEDIAMTX_DIR/pkg/mtxmobile"
    rmdir "$MEDIAMTX_DIR/pkg" 2>/dev/null || true
    mv -f "$MEDIAMTX_DIR/.go.mod.bak" "$MEDIAMTX_DIR/go.mod" 2>/dev/null || true
    mv -f "$MEDIAMTX_DIR/.go.sum.bak" "$MEDIAMTX_DIR/go.sum" 2>/dev/null || true
}
trap cleanup EXIT

cp "$MEDIAMTX_DIR/go.mod" "$MEDIAMTX_DIR/.go.mod.bak"
cp "$MEDIAMTX_DIR/go.sum" "$MEDIAMTX_DIR/.go.sum.bak"
mkdir -p "$MEDIAMTX_DIR/pkg/mtxmobile"
cp "$WRAPPER_DIR/mtxmobile.go" "$MEDIAMTX_DIR/pkg/mtxmobile/mtxmobile.go"

cd "$MEDIAMTX_DIR"

go get "golang.org/x/mobile/bind@${GOMOBILE_VERSION}"

echo "Building $OUT_AAR with 16KB page alignment..."
gomobile bind \
    -v \
    -target=android/arm64,android/arm,android/386,android/amd64 \
    -androidapi 24 \
    -javapkg=com.dimadesu.lifestreamer.mediamtx \
    -trimpath \
    -ldflags="-s -w -buildid= -extldflags '-Wl,-z,max-page-size=16384'" \
    -o "$OUT_AAR" \
    ./pkg/mtxmobile

echo "Successfully built:"
ls -lh "$OUT_AAR"
