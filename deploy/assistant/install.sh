#!/usr/bin/env bash
# Install the prepared assistant or lay out its files in a new staging directory.
set -euo pipefail
export LC_ALL=C

usage() { echo 'Usage: install.sh [--stage NEW_DIRECTORY] BUILD_DIRECTORY DOMAIN' >&2; exit 2; }
die() { printf '%s\n' "$*" >&2; exit 1; }

stage=false
root=''
if [[ ${1:-} == --stage ]]; then
    (( $# == 4 )) || usage
    stage=true
    root=$2
    shift 2
fi
(( $# == 2 )) || usage
build=$1
domain=$2
label='[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?'
[[ ${#domain} -le 253 && $domain =~ ^($label\.)+$label$ && $domain =~ [a-z]$ && $domain != assistant.example.com ]] || die 'Specify a real lowercase DNS hostname.'

here=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)
model=Qwen3-4B-Q4_K_M.gguf
model_sha=7485fe6f11af29433bc51cab58009521f205840f5b4ae3a32fa7f92e8534fdf5
[[ -f "$build/llama-server" && -x "$build/llama-server" ]] || die 'The prepared llama-server executable is missing.'
[[ -f "$build/$model" && $(sha256sum < "$build/$model") == "$model_sha  -" ]] || die 'The prepared model is missing or its SHA-256 does not match.'

if "$stage"; then
    mkdir -m 0700 -- "$root" || die 'The staging directory must not already exist.'
else
    (( EUID == 0 )) || die 'Run the installation with sudo.'
    [[ -d /run/systemd/system && -d /etc/nginx/conf.d ]] || die 'Systemd and Nginx must be installed and systemd must be running.'
    tls=/etc/letsencrypt/live/$domain
    [[ -s "$tls/fullchain.pem" && -s "$tls/privkey.pem" ]] || die "Install the TLS certificate and key in $tls first."
    command -v nginx >/dev/null || die 'Nginx is not available.'
    exec {lock}>/run/axmanager-assistant-install.lock
    flock -n "$lock" || die 'Another AxManager assistant installation is running.'
fi

app=$root/opt/axmanager-assistant
config=$root/etc/axmanager-assistant
unit=$root/etc/systemd/system/axmanager-assistant.service
site=$root/etc/nginx/conf.d/axmanager-assistant.conf
tmp=$(mktemp -d)
pending=''
cleanup() {
    if [[ -n $pending ]]; then rm -f -- "$pending"; fi
    rm -rf -- "$tmp"
}
trap cleanup EXIT
sed "s/assistant\.example\.com/$domain/g" "$here/nginx.conf" > "$tmp/site.conf"

same_or_absent() {
    local src=$1 dst=$2
    if [[ -e $dst || -L $dst ]]; then
        [[ ! -L $dst && -f $dst ]] && cmp -s -- "$src" "$dst" || die "Existing file differs: $dst. Review it before installing."
    fi
}

same_or_absent "$build/llama-server" "$app/llama-server"
same_or_absent "$build/$model" "$app/$model"
same_or_absent "$here/serve.sh" "$app/serve.sh"
same_or_absent "$here/axmanager-assistant.service" "$unit"
same_or_absent "$tmp/site.conf" "$site"
key=$config/api-key
if [[ -e $key || -L $key ]]; then
    [[ ! -L $key && -f $key && $(cat -- "$key") =~ ^[0-9a-f]{64}$ ]] || die 'The existing API key file is invalid.'
fi

if "$stage"; then install -d -m 0755 -- "$(dirname -- "$unit")" "$(dirname -- "$site")"; fi
install -d -m 0755 -- "$app"
install -d -m 0700 -- "$config"
copy_new() {
    local mode=$1 src=$2 dst=$3 sha=${4:-}
    if [[ ! -e $dst ]]; then
        pending=$(mktemp -- "$dst.XXXXXXXX")
        install -m "$mode" -- "$src" "$pending"
        [[ -z $sha || $(sha256sum < "$pending") == "$sha  -" ]] || die "Checksum mismatch while copying $dst."
        mv -T -- "$pending" "$dst"
        pending=''
    fi
}

copy_new 0755 "$build/llama-server" "$app/llama-server"
copy_new 0644 "$build/$model" "$app/$model" "$model_sha"
copy_new 0755 "$here/serve.sh" "$app/serve.sh"
if [[ ! -e $key ]]; then
    openssl rand -hex 32 > "$tmp/key"
    copy_new 0600 "$tmp/key" "$key"
fi
chmod 0600 -- "$key"
copy_new 0644 "$here/axmanager-assistant.service" "$unit"
site_existed=false
if [[ -e $site ]]; then site_existed=true; fi
copy_new 0644 "$tmp/site.conf" "$site"

if "$stage"; then
    printf 'Staged under %s; no services were started.\n' "$root"
else
    if ! nginx -t; then
        if ! "$site_existed"; then rm -f -- "$site"; fi
        die 'Nginx configuration did not pass validation.'
    fi
    systemctl daemon-reload
    systemctl enable --now axmanager-assistant.service
    ready=false
    for ((i = 0; i < 90; i++)); do
        if curl -fsS --noproxy '*' --max-time 2 http://127.0.0.1:8081/health >/dev/null 2>&1; then ready=true; break; fi
        sleep 1
    done
    "$ready" || die 'Model not ready; inspect journalctl -u axmanager-assistant.service.'
    systemctl is-active --quiet axmanager-assistant.service || die 'Inference service is not running.'
    systemctl reload-or-restart nginx.service
    systemctl enable nginx.service
    printf 'AxManager URL: https://%s/v1/chat/completions\nAPI key file: %s\n' "$domain" "$key"
fi
