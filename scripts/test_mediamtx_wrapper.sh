#!/usr/bin/env bash
# Runs the Go tests for the embedded MediaMTX wrapper (mediamtx-wrapper/).
#
# The tests import MediaMTX internal packages, so they only compile from inside the mediamtx module
# tree. They run against a throwaway copy of the mediamtx git submodule, which keeps the submodule
# working tree untouched (and safe to use while a Gradle build of mediamtx.aar is running).
#
# Usage: scripts/test_mediamtx_wrapper.sh [go test flags...]
# Without arguments it runs: go test -race -count=1 ./pkg/mtxmobile/
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
MEDIAMTX_DIR="$ROOT_DIR/mediamtx"
WRAPPER_DIR="$ROOT_DIR/mediamtx-wrapper"
TOOLCHAIN_FILE="$WRAPPER_DIR/toolchain.env"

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

# Same lookup as build_mediamtx_aar.sh, including the portable Go it bootstraps when 'go' is missing.
export PATH="$PATH:/opt/homebrew/bin:/usr/local/go/bin:$HOME/go/bin:$ROOT_DIR/.gradle/go-toolchain/go/bin"
if ! command -v go >/dev/null 2>&1; then
    echo "Error: 'go' not found. Install Go ${GO_VERSION}+, or run a Gradle build once" >&2
    echo "(./gradlew :app:assembleDebug) so a pinned portable Go is bootstrapped into .gradle/go-toolchain/." >&2
    exit 1
fi

# Fixed path (not mktemp) so Go's build cache, which is path-sensitive for in-module packages,
# stays valid between runs. It lives under the git-ignored .gradle/ and is removed on exit.
WORK_DIR="$ROOT_DIR/.gradle/mediamtx-wrapper-test"
rm -rf "$WORK_DIR"
mkdir -p "$WORK_DIR"
trap 'rm -rf "$WORK_DIR"' EXIT

cp -R "$MEDIAMTX_DIR/." "$WORK_DIR/"
rm -rf "$WORK_DIR/.git" # gitlink to the parent repo, meaningless in the copy
mkdir -p "$WORK_DIR/pkg/mtxmobile"
cp "$WRAPPER_DIR/mtxmobile.go" "$WRAPPER_DIR/mtxmobile_test.go" "$WORK_DIR/pkg/mtxmobile/"

if [[ $# -eq 0 ]]; then
    set -- -race -count=1
fi

echo "Using Go: $(go version)"
cd "$WORK_DIR"
go test ./pkg/mtxmobile/ "$@"
