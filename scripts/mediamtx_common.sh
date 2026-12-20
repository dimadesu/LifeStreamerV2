#!/usr/bin/env bash
# Shared helper functions for fetching pinned upstream MediaMTX source and verifying SHA-256 checksums.
# Sourced by scripts/build_mediamtx_aar.sh and scripts/test_mediamtx_wrapper.sh.

verify_sha256() {
    local file="$1"
    local expected="$2"
    local actual=""
    if command -v sha256sum >/dev/null 2>&1; then
        actual="$(sha256sum "$file" | awk '{print $1}')"
    elif command -v shasum >/dev/null 2>&1; then
        actual="$(shasum -a 256 "$file" | awk '{print $1}')"
    else
        echo "Error: Neither sha256sum nor shasum found to verify download checksum." >&2
        return 1
    fi
    if [[ "$actual" != "$expected" ]]; then
        echo "Error: SHA-256 mismatch for $file" >&2
        echo "  expected: $expected" >&2
        echo "  actual:   $actual" >&2
        return 1
    fi
}

configure_go_cache() {
    local local_go_root="$ROOT_DIR/.gradle/go-toolchain"
    export GOPATH="$local_go_root/gopath"
    export GOMODCACHE="$local_go_root/gopath/pkg/mod"
    export GOCACHE="$local_go_root/build-cache"
}

require_go_version() {
    local actual_version
    actual_version="$(go env GOVERSION)"
    if [[ "$actual_version" != "go$GO_VERSION" ]]; then
        echo "Error: Go $GO_VERSION is required, but 'go' resolves to $actual_version." >&2
        echo "Install Go $GO_VERSION or remove the conflicting 'go' binary from PATH." >&2
        return 1
    fi
}

# Ensures the pinned upstream MediaMTX source archive is downloaded, verified, and extracted
# into $ROOT_DIR/.gradle/mediamtx-src/$MEDIAMTX_COMMIT/src, setting MEDIAMTX_SRC_DIR.
ensure_mediamtx_source() {
    local cache_root="$ROOT_DIR/.gradle/mediamtx-src/$MEDIAMTX_COMMIT"
    MEDIAMTX_SRC_DIR="$cache_root/src"
    local stamp_file="$cache_root/.verified-sha256"

    if [[ -f "$MEDIAMTX_SRC_DIR/go.mod" && "$(cat "$stamp_file" 2>/dev/null || true)" == "$MEDIAMTX_SHA256" ]]; then
        return 0
    fi

    local archive_url="https://github.com/bluenviron/mediamtx/archive/${MEDIAMTX_COMMIT}.tar.gz"
    echo "Downloading MediaMTX (${MEDIAMTX_COMMIT}) from ${archive_url}..."

    rm -rf "$cache_root"
    mkdir -p "$cache_root"

    local tmp_tar="$cache_root/mediamtx.tar.gz"
    local tmp_extract="$cache_root/extract"
    curl -fsSL "$archive_url" -o "$tmp_tar"
    if ! verify_sha256 "$tmp_tar" "$MEDIAMTX_SHA256"; then
        rm -rf "$cache_root"
        return 1
    fi

    mkdir -p "$tmp_extract"
    tar -C "$tmp_extract" -xzf "$tmp_tar"
    rm -f "$tmp_tar"

    local extracted_dir
    extracted_dir="$(find "$tmp_extract" -mindepth 1 -maxdepth 1 -type d | head -n 1)"
    if [[ -z "$extracted_dir" || ! -f "$extracted_dir/go.mod" ]]; then
        echo "Error: Unexpected MediaMTX archive layout in $archive_url" >&2
        rm -rf "$cache_root"
        return 1
    fi

    mv "$extracted_dir" "$MEDIAMTX_SRC_DIR"
    rmdir "$tmp_extract"
    printf '%s\n' "$MEDIAMTX_SHA256" > "$stamp_file"
}
