#!/usr/bin/env bash
set -euo pipefail
if (( $# != 3 )); then
    echo 'Usage: serve.sh LLAMA_SERVER MODEL_GGUF KEY_FILE' >&2
    exit 2
fi
server=$1
model=$2
key_file=$3
if [[ ! -r "$key_file" ]] || [[ ! $(cat -- "$key_file") =~ ^[0-9a-f]{64}$ ]]; then
    echo 'A readable file containing one 32-byte hex API key is required' >&2
    exit 1
fi
# No inference URL, shell tool, or Android control surface is exposed here.
exec "$server" --host 127.0.0.1 --port "${AX_INFERENCE_PORT:-8081}" \
    --model "$model" --alias qwen3-4b --api-key-file "$key_file" \
    --offline --no-webui --ctx-size 8192 --parallel 2 --n-predict 384 \
    --no-context-shift --reasoning off --cache-ram 0 --timeout 115 \
    --threads "${AX_INFERENCE_THREADS:-4}" --n-gpu-layers "${AX_INFERENCE_GPU_LAYERS:-0}"
