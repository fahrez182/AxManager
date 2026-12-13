#!/usr/bin/env bash
# Build the same llama.cpp revision and verify the same model as AxManager.
set -euo pipefail
if (( $# != 2 )) || [[ $2 != cpu && $2 != cuda ]]; then
    echo 'Usage: prepare.sh OUTPUT_DIRECTORY cpu|cuda' >&2
    exit 2
fi
out=$1
backend=$2
revision=441d0459869d534e94919e61c2193b4b7e8ef4a4
archive_sha=9d543271e42ad5581572b59a0925be20e15a5454c0d2141e76e463782e8eb6a6
model_sha=7485fe6f11af29433bc51cab58009521f205840f5b4ae3a32fa7f92e8534fdf5
model=Qwen3-4B-Q4_K_M.gguf
mkdir -p -- "$out"
work=$(mktemp -d)
trap 'rm -rf -- "$work"' EXIT
download() {
    curl --proto '=https' --proto-redir '=https' --fail --silent --show-error --location \
        --retry 3 --output "$2" "$1"
}
verify() {
    [[ $(sha256sum < "$2") == "$1  -" ]]
}
if [[ ! -f "$out/$model" ]]; then
    pending=$(mktemp "$out/.model.XXXXXXXX")
    trap 'rm -f -- "$pending"; rm -rf -- "$work"' EXIT
    model_url=https://huggingface.co/Qwen/Qwen3-4B-GGUF/resolve/bc640142c66e1fdd12af0bd68f40445458f3869b
    download "$model_url/$model" "$pending"
    verify "$model_sha" "$pending" || { echo 'Model checksum mismatch' >&2; exit 1; }
    mv -- "$pending" "$out/$model"
fi
verify "$model_sha" "$out/$model" || { echo 'Existing model checksum mismatch' >&2; exit 1; }
download "https://codeload.github.com/ggml-org/llama.cpp/tar.gz/$revision" "$work/source.tgz"
verify "$archive_sha" "$work/source.tgz" || { echo 'Source checksum mismatch' >&2; exit 1; }
mkdir "$work/source"
tar -xzf "$work/source.tgz" --strip-components=1 -C "$work/source"
cuda=OFF
if [[ $backend == cuda ]]; then cuda=ON; fi
cmake -S "$work/source" -B "$work/build" -DCMAKE_BUILD_TYPE=Release \
    -DBUILD_SHARED_LIBS=OFF -DLLAMA_BUILD_TESTS=OFF -DLLAMA_BUILD_EXAMPLES=OFF \
    -DLLAMA_BUILD_APP=OFF -DLLAMA_BUILD_TOOLS=ON -DLLAMA_BUILD_SERVER=ON \
    -DLLAMA_BUILD_UI=OFF -DLLAMA_USE_PREBUILT_UI=OFF -DLLAMA_OPENSSL=OFF \
    -DGGML_OPENMP=OFF -DGGML_CUDA="$cuda"
cmake --build "$work/build" --target llama-server --parallel "${AX_BUILD_JOBS:-2}"
install -m 0755 "$work/build/bin/llama-server" "$out/llama-server"
