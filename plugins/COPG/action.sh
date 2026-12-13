#!/system/bin/sh
MODDIR=${0%/*}
echo "COPG 7.7.2 - AXERONDIR=$AXERONDIR"
echo "MODDIR=$MODDIR"
uid=$(id -u 2>/dev/null) || uid=unknown
case "$uid" in
  0) echo "Execution: root (UID 0)" ;;
  2000) echo "Execution: Android shell (UID 2000; not root)" ;;
  *) echo "Execution UID: $uid (not verified as root or Android shell)" ;;
esac
if [ ! -f "$MODDIR/controller" ] || [ ! -x "$MODDIR/controller" ]; then
  echo "COPG controller is missing or not executable; functionality is unavailable."
  exit 1
fi
ls -l "$MODDIR/controller" 2>&1 || exit 1
echo "Controller file exists; this does not verify that it runs or modifies a game."
echo "--- procs ---"
ps -A 2>/dev/null | grep -i copg || ps 2>/dev/null | grep -i copg || echo "no proc"
