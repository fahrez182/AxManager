#!/system/bin/sh
ui_print() {
  echo "$1"
}

abort() {
  ui_print "$1"
  [ -n "$PLUGPATH" ] && rm -rf "$PLUGPATH"
  rm -rf "$TMPDIR"
  exit 1
}

print_title() {
  local len line1len line2len bar
  line1len=$(echo -n "$1" | wc -c)
  line2len=$(echo -n "$2" | wc -c)
  len=$line2len
  [ "$line1len" -gt "$line2len" ] && len=$line1len
  len=$((len + 2))
  bar=$(printf "%${len}s" | tr ' ' '*')
  ui_print "$bar"
  ui_print " $1 "
  [ "$2" ] && ui_print " $2 "
  ui_print "$bar"
}


grep_prop() {
  local REGEX="s/^$1=//p"
  shift
  local FILES=$@
  [ -z "$FILES" ] && FILES='/system/build.prop'
  cat "$FILES" 2>/dev/null | dos2unix | sed -n "$REGEX" | head -n 1
}

grep_get_prop() {
  result=$(grep_prop "$@")
  if [ -z "$result" ]; then
    # Fallback to getprop
    getprop "$1"
  else
    echo "$result"
  fi
}

#PLUGIN_INSTALLER

api_level_arch_detect() {
  API=$(grep_get_prop ro.build.version.sdk)
  ABI=$(grep_get_prop ro.product.cpu.abi)
  if [ "$ABI" = "arm64-v8a" ]; then
    ARCH=arm64
    ABI32=armeabi-v7a
    IS64BIT=true
  elif [ "$ABI" = "x86_64" ]; then
    ARCH=x64
    ABI32=x86
    IS64BIT=true
  elif [ "$ABI" = "armeabi-v7a" ]; then
    ARCH=arm
    ABI32=armeabi-v7a
    IS64BIT=false
  elif [ "$ABI" = "x86" ]; then
    ARCH=x86
    ABI32=x86
    IS64BIT=false
  elif [ "$ABI" = "riscv64" ]; then
    ARCH=riscv64
    ABI32=riscv32
    IS64BIT=true
  fi
}

set_perm() {
  chown "$2":"$3" "$1" || return 1
  chmod "$4" "$1" || return 1
}

# $1 = MODPATH
set_perm_recursive() {
  find "$1" -type d 2>/dev/null | while read -r dir; do
    set_perm "$dir" "$2" "$3" "$4" "$6"
  done
  find "$1" -type f -o -type l 2>/dev/null | while read -r file; do
    set_perm "$file" "$2" "$3" "$5" "$6"
  done
}

reset_manager() {
  local debug=$1

  print_title "Resetting AxManager"
  ui_print
  ui_print "$AXERONDIR"
  ui_print "- Removing plugins"

  for plugin in "$AXERONDIR"/plugins/*; do
      [ -d "$plugin" ] || continue

      echo "- Mark to remove $plugin"
      touch "$plugin/remove"
  done

  export CLASSPATH="${AXERONBIN}/ax_reignite.dex";
  export CLASSPATH="${AXERONBIN}/ax_reignite1.dex";
  export CLASSPATH="${AXERONBIN}/ax_reignite2.dex";
  export CLASSPATH="${AXERONBIN}/ax_reignite3.dex";
  export CLASSPATH="${AXERONBIN}/ax_reignite4.dex";
  export CLASSPATH="${AXERONBIN}/ax_reignite5.dex";
  export CLASSPATH="${AXERONBIN}/ax_reignite6.dex";
  export CLASSPATH="${AXERONBIN}/ax_reignite7.dex";
  export CLASSPATH="${AXERONBIN}/ax_reignite8.dex";
  export CLASSPATH="${AXERONBIN}/ax_reignite9.dex";
  export CLASSPATH="${AXERONBIN}/ax_reignite10.dex";
  export CLASSPATH="${AXERONBIN}/ax_reignite11.dex";
  export CLASSPATH="${AXERONBIN}/ax_reignite12.dex";
  export CLASSPATH="${AXERONBIN}/ax_reignite13.dex";
  export CLASSPATH="${AXERONBIN}/ax_reignite14.dex";
  export CLASSPATH="${AXERONBIN}/ax_reignite15.dex";
  export CLASSPATH="${AXERONBIN}/ax_reignite16.dex";
  export CLASSPATH="${AXERONBIN}/ax_reignite17.dex";
  export CLASSPATH="${AXERONBIN}/ax_reignite18.dex";
  export CLASSPATH="${AXERONBIN}/ax_reignite19.dex";
  export CLASSPATH="${AXERONBIN}/ax_reignite20.dex";
  export CLASSPATH="${AXERONBIN}/ax_reignite21.dex";
  export CLASSPATH="${AXERONBIN}/ax_reignite22.dex";
  export CLASSPATH="${AXERONBIN}/ax_reignite23.dex";
  export CLASSPATH="${AXERONBIN}/ax_reignite24.dex";
  app_process / frb.axeron.reignite.Igniter "$debug"

  rm -rf "$AXERONDIR"

  ui_print "Complete"
}

uninstall_axmanager() {
  local debug=$1
  local package=$2

  print_title "Uninstalling AxManager"
  ui_print

  for plugin in "$AXERONDIR"/plugins/*; do
      [ -d "$plugin" ] || continue

      echo "- Mark to remove $plugin"
      touch "$plugin/remove"
  done

  export CLASSPATH="${AXERONBIN}/ax_reignite.dex";
  app_process / frb.axeron.reignite.Igniter "$debug"

  rm -rf "$AXERONDIR"

  echo "GoodBye :)"

  sleep 3

  pm uninstall "$package"
  pkill -f axeron_server
}

install_plugin() {
  local AUTO_ENABLE=$1
  [ -n "$AXERONDIR" ] && [ "$AXERONDIR" != / ] || { ui_print '! Invalid AxManager directory'; exit 1; }
  # Keep the caller's cache directory and its unrelated contents intact.
  [ -n "$TMPDIR" ] && [ "$TMPDIR" != / ] || { ui_print '! Invalid temporary directory'; exit 1; }
  TMPDIR="$TMPDIR/install"
  mkdir -p "$TMPDIR" || { ui_print '! Cannot prepare temporary directory'; exit 1; }
  TMPDIR=$(mktemp -d "$TMPDIR/job.XXXXXXXX") || { ui_print '! Cannot create temporary directory'; exit 1; }
  PLUGPATH=
  cd "$TMPDIR" || exit
  
  api_level_arch_detect

  # Reject corrupt archives before moving an installed plugin out of the way.
  unzip -t "$ZIPFILE" >/dev/null 2>&1 || abort '! Invalid or corrupt plugin archive'
  
  TMPPROP=$TMPDIR/module.prop
  unzip -o "$ZIPFILE" module.prop -d "$TMPDIR" >&2
  [ ! -f "$TMPPROP" ] && abort "! Error: module.prop not detected!"

  local MODROOT="$AXERONDIR/plugins"
  local MODROOT_UPDATE="$AXERONDIR/plugins_update"
  MODID=$(grep_prop id "$TMPPROP")
  MODNAME=$(grep_prop name "$TMPPROP")
  MODAUTH=$(grep_prop author "$TMPPROP")
  MODPLUGIN=$(grep_prop axeronPlugin "$TMPPROP")

  # The module ID is used as a directory name; enforce the documented contract
  # before touching any installed plugin or update state.
  printf '%s\n' "$MODID" | grep -Eq '^[a-zA-Z][a-zA-Z0-9._-]+$' || abort '! Invalid plugin ID'
  case "$MODPLUGIN" in ''|*[!0-9]*) abort '! Invalid or missing axeronPlugin version' ;; esac

  [ "$MODPLUGIN" -gt "$AXERONVER" ] && abort "! This module need AxManager Version >= $MODPLUGIN!"

  MODPATH=$MODROOT/$MODID
  MODPATH_UPDATE=$MODROOT_UPDATE/$MODID

  # Keep the old plugin outside the scanned plugin directory while installing.
  # A pre-existing transaction may contain the only copy after an interruption.
  local TRANSACTION_ROOT="$AXERONDIR/plugin_install_transactions"
  local TRANSACTION="$TRANSACTION_ROOT/$MODID"
  mkdir -p "$MODROOT" "$MODROOT_UPDATE" "$TRANSACTION_ROOT" || abort '! Cannot prepare plugin directories'
  mkdir "$TRANSACTION" 2>/dev/null || abort '! Installation already in progress or recovery is required'
  local OLD_MOVED=0 NEW_CREATED=0 UPDATE_MOVED=0 UPDATE_CREATED=0 INSTALL_COMMITTED=0
  plugin_install_cleanup() {
    local result=$?
    trap - EXIT HUP INT TERM
    cd / || :
    if [ "$INSTALL_COMMITTED" != 1 ]; then
      [ "$result" -ne 0 ] || result=1
      if [ "$NEW_CREATED" = 1 ]; then
        rm -rf "$MODPATH" || ui_print "! Could not remove failed install: $MODPATH"
      fi
      if [ "$OLD_MOVED" = 1 ]; then
        if [ -e "$MODPATH" ] || [ -L "$MODPATH" ] || ! mv "$TRANSACTION/previous" "$MODPATH"; then
          ui_print "! Previous plugin retained at $TRANSACTION/previous"
        fi
      fi
      if [ "$UPDATE_CREATED" = 1 ]; then
        rm -rf "$MODPATH_UPDATE" || ui_print "! Could not remove failed update marker: $MODPATH_UPDATE"
      fi
      if [ "$UPDATE_MOVED" = 1 ]; then
        if [ -e "$MODPATH_UPDATE" ] || [ -L "$MODPATH_UPDATE" ] || ! mv "$TRANSACTION/previous-update" "$MODPATH_UPDATE"; then
          ui_print "! Previous update state retained at $TRANSACTION/previous-update"
        fi
      fi
    fi
    rm -rf "$TMPDIR"
    # Never delete recovery data if moving a previous directory back failed.
    if [ ! -e "$TRANSACTION/previous" ] && [ ! -L "$TRANSACTION/previous" ] &&
       [ ! -e "$TRANSACTION/previous-update" ] && [ ! -L "$TRANSACTION/previous-update" ]; then
      rm -rf "$TRANSACTION"
    fi
    exit "$result"
  }
  trap 'plugin_install_cleanup' EXIT
  trap 'exit 1' HUP INT TERM
  if [ -e "$MODPATH" ] || [ -L "$MODPATH" ]; then
    mv "$MODPATH" "$TRANSACTION/previous" || abort '! Could not preserve previous plugin'
    OLD_MOVED=1
  fi
  mkdir "$MODPATH" || abort '! Cannot create plugin directory'
  NEW_CREATED=1
  
  print_title "$MODNAME" "by $MODAUTH"
  print_title "Powered by AxManager"

  unzip -o "$ZIPFILE" customize.sh -d "$MODPATH" >&2

  if ! grep -q '^SKIPUNZIP=1$' "$MODPATH"/customize.sh 2>/dev/null; then
    ui_print "- Extracting module files"
    unzip -o "$ZIPFILE" -x 'META-INF/*' -d "$MODPATH" >&2 || abort '! Plugin archive extraction failed'
    set_perm_recursive "$MODPATH" 2000 2000 0755 0755
  fi

  # Load customization script
  if [ -f "$MODPATH/customize.sh" ]; then
    . "$MODPATH/customize.sh" || abort '! Plugin customization failed'
  fi
  
  rm -rf \
  "$MODPATH"/system/placeholder "$MODPATH"/customize.sh \
  "$MODPATH"/README.md "$MODPATH"/.git*
  rmdir -p "$MODPATH" 2>/dev/null
  
  cd /
  rm -rf "$TMPDIR"

  if [ -e "$MODPATH_UPDATE" ] || [ -L "$MODPATH_UPDATE" ]; then
    mv "$MODPATH_UPDATE" "$TRANSACTION/previous-update" || abort '! Cannot preserve previous update state'
    UPDATE_MOVED=1
  fi
  mkdir "$MODPATH_UPDATE" || abort '! Cannot create update marker directory'
  UPDATE_CREATED=1
  touch "$MODPATH"/update "$MODPATH_UPDATE"/update_install || abort '! Cannot create update markers'
  if [ -n "$AUTO_ENABLE" ] && [ "$AUTO_ENABLE" != "true" ]; then
    touch "$MODPATH/disable" || abort '! Cannot disable the installed plugin'
  fi

  INSTALL_COMMITTED=1
  # Installation completed: only now discard the superseded version.
  rm -rf "$TRANSACTION/previous" "$TRANSACTION/previous-update"
  trap - EXIT HUP INT TERM
  if [ ! -e "$TRANSACTION/previous" ] && [ ! -L "$TRANSACTION/previous" ] &&
     [ ! -e "$TRANSACTION/previous-update" ] && [ ! -L "$TRANSACTION/previous-update" ]; then
    rm -rf "$TRANSACTION"
  else
    ui_print "! Previous installation retained at $TRANSACTION"
  fi
  ui_print "- Done"
}

BOOTMODE=true
