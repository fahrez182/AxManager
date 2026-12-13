#!/system/bin/sh
# Restore the current user's saved mode. Recovery data remains if restoration fails.
DIR=${0%/*}
user_id=$(cmd activity get-current-user 2>/dev/null) || exit 1
case "$user_id" in ''|*[!0-9]*) exit 1 ;; esac
state_dir="${AXERONDIR:-$DIR}/codm_performance_state/$user_id"
failed=0
for package in com.activision.callofduty.shooter com.garena.game.codm com.tencent.tmgp.kr.codm com.vng.codmvn; do
    if [ -f "$state_dir/$package.mode" ]; then
        sh "$DIR/system/bin/codm-mode" restore "$package" "$user_id" || failed=1
    fi
done
exit "$failed"
