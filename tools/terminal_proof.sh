#!/usr/bin/env bash
# Terminal proof (_context/terminal.md, step 0): dev relay + linkwell on this laptop, LinkWell Dev on the connected device.
# Usage: tools/terminal_proof.sh start | stop      needs: linkwell-terminal built in $LW (go build -o bin/ ./cmd/...)
set -euo pipefail
LW=${LW:-$HOME/linkwell-terminal/bin}; RUN=${XDG_RUNTIME_DIR:-/tmp}/linkwell-proof; PORT=3900
APP=com.linkwell.app.debug; ACT=$APP/com.linkwell.app.terminalproof.TerminalProofActivity
stop() {
  for p in linkwell devrelay; do [ -f "$RUN/$p.pid" ] && kill "$(cat "$RUN/$p.pid")" 2>/dev/null || true; rm -f "$RUN/$p.pid"; done
  adb reverse --remove tcp:$PORT 2>/dev/null || true
}
case ${1:-} in
  stop) stop ;;
  start)
    stop; mkdir -p "$RUN"; chmod 700 "$RUN"; export LINKWELL_HOME=$RUN/home
    export DEVRELAY_TOKEN; DEVRELAY_TOKEN=$(head -c 18 /dev/urandom | base64 | tr '+/' '-_')
    adb shell am force-stop $APP; adb logcat -c; adb shell am start -n $ACT >/dev/null
    KEY=""; for _ in $(seq 40); do KEY=$(adb logcat -d -s TerminalProof:I | sed -n 's/.*public key: //p' | tail -1 | tr -d '\r'); [ -n "$KEY" ] && break; sleep .5; done
    [ -n "$KEY" ] || { echo "the app gave no key"; exit 1; }
    "$LW/linkwell" dev-setup http://127.0.0.1:$PORT "$DEVRELAY_TOKEN" "$KEY"
    setsid "$LW/devrelay" -addr 127.0.0.1:$PORT >"$RUN/devrelay.log" 2>&1 & echo $! >"$RUN/devrelay.pid"
    setsid "$LW/linkwell" run >"$RUN/linkwell.log" 2>&1 & echo $! >"$RUN/linkwell.pid"
    adb reverse tcp:$PORT tcp:$PORT >/dev/null
    read -r WAKE WKEY < <(python3 -c "import json;c=json.load(open('$LINKWELL_HOME/config.json'));print(c['wakeServer']+'/'+c['wakeTopic'],c['wakeKey'])")
    adb shell am force-stop $APP
    adb shell "am start -n $ACT --es url http://127.0.0.1:$PORT/api/v1/terminal/connect/x --es token '$DEVRELAY_TOKEN' --es fp '$("$LW/linkwell" fingerprint)' --es wake '$WAKE' --es wakeKey '$WKEY'" >/dev/null
    echo "started; logs in $RUN" ;;
  *) echo "usage: $0 start | stop"; exit 2 ;;
esac
