#!/usr/bin/env bash
# Create ordered gzip fragments from the exact model supported by AxManager.
set -euo pipefail
if [[ $# -ne 2 ]]; then
    printf 'Usage: %s Qwen3-4B-Q4_K_M.gguf NEW_OUTPUT_DIRECTORY\n' "$0" >&2
    exit 2
fi
source_file=$1
output_dir=$2
expected=7485fe6f11af29433bc51cab58009521f205840f5b4ae3a32fa7f92e8534fdf5
if [[ -e "$output_dir" ]]; then
    printf 'Output path already exists: %s\n' "$output_dir" >&2
    exit 1
fi
printf '%s  %s\n' "$expected" "$source_file" | sha256sum --check --status || {
    printf 'The source model does not match the supported Qwen3-4B file.\n' >&2
    exit 1
}
parent=$(dirname -- "$output_dir")
mkdir -p -- "$parent"
work_dir=$(mktemp -d "$parent/.ax-qwen-parts.XXXXXXXX")
trap 'rm -rf -- "$work_dir"' EXIT
gzip -6 -n -c -- "$source_file" | split -b 50M -d -a 3 - "$work_dir/Qwen3-4B-Q4_K_M.gguf.gz.part"
actual=$(cat "$work_dir"/*.part[0-9][0-9][0-9] | gzip -dc | sha256sum)
if [[ ${actual%% *} != "$expected" ]]; then
    printf 'Reconstructed model checksum did not match.\n' >&2
    exit 1
fi
# Refuse to replace a destination created while processing was underway.
if [[ -e "$output_dir" ]]; then
    printf 'Output path appeared during creation: %s\n' "$output_dir" >&2
    exit 1
fi
mv -nT -- "$work_dir" "$output_dir"
if [[ -d "$work_dir" ]]; then
    printf 'Could not create output directory: %s\n' "$output_dir" >&2
    exit 1
fi
printf 'Created verified parts in %s\n' "$output_dir"
