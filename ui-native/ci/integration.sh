#!/usr/bin/env bash
# The native front end against Pythia's real Backend, served headless by serve_backend.py.
# Activate the Python environment with Pythia installed, then run integration.sh BINARY [--window].
#   1. no Pythia ever ran here: --probe says why and exits 2
#   2. the real Backend: --probe gets hello and get_system_info ok, and the typed get_games and get_running_games read as the
#      schema's types; with the Backend gone it says so and exits 2
#   3. reconnect: --watch sees ready, then the Backend killed (unavailable), then restarted (ready again, in time)
#   4. with --window: the real window under Xvfb, a screenshot, and the window's own log asserted
set -euo pipefail

BIN=$(cd "$(dirname "$1")" && pwd)/$(basename "$1")
WINDOW=${2:-}
# PYTHIA_KEYBOARD_SMOKE: all (default), skip (stop after the empty-library import), only (the keyboard window smoke).
KEYBOARD_SMOKE=${PYTHIA_KEYBOARD_SMOKE:-all}
chmod +x "$BIN"
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
TMP=${RUNNER_TEMP:-/tmp}
OUT=${OUT:-$PWD/integration-out}
mkdir -p "$OUT"
server_pid=""

start_server() { # DATA_DIR LOG
  mkdir -p "$1"
  # Use the installed package, which contains the compiled agent.
  PYTHIA_DATA_DIR="$1" python -I "$ROOT/ui-native/ci/serve_backend.py" >"$2" 2>&1 &
  server_pid=$!
  for _ in $(seq 1 120); do
    grep -q '^ready' "$2" && return 0
    kill -0 "$server_pid" 2>/dev/null || break
    sleep 1
  done
  cat "$2"
  echo "the Backend did not come up"
  return 1
}

wait_for() { # FILE PATTERN SECONDS
  for _ in $(seq 1 "$3"); do
    grep -q "$2" "$1" && return 0
    sleep 1
  done
  echo "never saw '$2' in $1:"
  cat "$1"
  return 1
}

stop_server() {
  kill -9 "$server_pid" 2>/dev/null || true
  wait "$server_pid" 2>/dev/null || true
}
trap stop_server EXIT

if [ "$(uname -s)" = Linux ]; then
  echo "== Shared ES-DE theme reader"
  theme="$ROOT/ui-native/vendor/mytop-ui/gaming-ui/src/main/assets/themes/decaffe-es-de/theme.xml"
  # The integration runner checks out Pythia separately from the native build.
  # Fetch the exact shared UI revision if its theme fixtures are missing.
  if [ ! -s "$theme" ]; then
    git -C "$ROOT" submodule update --init -- ui-native/vendor/mytop-ui
  fi
  test -s "$theme"
  "$BIN" --probe-theme "$theme" | tee "$OUT/theme-probe.txt"
  grep -qx 'probe-theme: systemToSystem=instant' "$OUT/theme-probe.txt"
  grep -qx 'probe-theme: systemToGamelist=fade' "$OUT/theme-probe.txt"
  grep -qx 'probe-theme: gamelistToSystem=fade' "$OUT/theme-probe.txt"
  slate="${theme%/decaffe-es-de/theme.xml}/slate-es-de/theme.xml"
  "$BIN" --probe-theme "$slate" | tee "$OUT/theme-probe-slate.txt"
  grep -qx 'probe-theme: systemToSystem=slide' "$OUT/theme-probe-slate.txt"
  grep -qx 'probe-theme: systemToGamelist=slide' "$OUT/theme-probe-slate.txt"
  grep -qx 'probe-theme: gamelistToSystem=slide' "$OUT/theme-probe-slate.txt"
  (
    theme_data=$(mktemp -d "$TMP/pythia-theme.XXXXXX")
    trap 'rm -rf -- "$theme_data"' EXIT
    cp "$(dirname "$theme")/assets/images/background.png" "$theme_data/pattern.png"
    cp "$theme_data/pattern.png" "$theme_data/fixture.png"
    cp "$(dirname "$theme")/assets/fonts/bold.ttf" "$theme_data/theme-font.ttf"
    cp "$ROOT/ui-native/vendor/mytop-ui/gaming-ui/src/main/assets/ui-sounds/move.wav" "$theme_data/cue.wav"
    cat > "$theme_data/fixture.svg" <<'SVG'
<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 80 40">
  <rect x="10" y="5" width="60" height="30" fill="red"/>
</svg>
SVG
    cat > "$theme_data/theme.xml" <<'XML'
<theme>
  <view name="system">
    <sound name="select"><path>./cue.wav</path></sound>
    <carousel name="systems"><staticImage>./${system.theme}.svg</staticImage><fontPath>theme-font.ttf</fontPath></carousel>
    <image name="background">
      <pos>0 0</pos><size>1 1</size><color>202830</color><tile>true</tile><path>pattern.png</path>
    </image>
    <image name="panel">
      <pos>0 0</pos><size>0.3 0.3</size><path>pattern.png</path>
    </image>
    <text name="label"><zIndex>60</zIndex><text>${system.fullName}</text><fontPath>theme-font.ttf</fontPath></text>
    <clock name="time"><format>%H:%M</format><fontPath>theme-font.ttf</fontPath></clock>
    <systemstatus name="battery"><entries>battery</entries><fontPath>theme-font.ttf</fontPath></systemstatus>
  </view>
  <view name="gamelist">
    <textlist name="games"><fontPath>theme-font.ttf</fontPath></textlist>
    <gamelistinfo name="count"><fontPath>theme-font.ttf</fontPath></gamelistinfo>
    <datetime name="played"><metadata>lastplayed</metadata><fontPath>theme-font.ttf</fontPath></datetime>
    <badges name="flags"><slots>favorite</slots><customBadgeIcon badge="favorite">fixture.png</customBadgeIcon></badges>
    <rating name="stars"><filledPath>fixture.png</filledPath><unfilledPath>pattern.png</unfilledPath></rating>
    <text name="system_name"><text>${system.fullName}</text></text>
    <image name="system_art"><path>./${system.theme}.png</path></image>
  </view>
</theme>
XML
    LIBGL_ALWAYS_SOFTWARE=1 xvfb-run -a -s "-screen 0 1280x800x24" \
      "$BIN" --probe-theme "$theme_data/theme.xml" --expect-assets | tee "$OUT/theme-assets.txt"
    grep -qx "probe-theme: navigation cues=select" "$OUT/theme-assets.txt"
  )
  echo "== Backend launch and running-state check"
  (
    launch_data=$(mktemp -d "$TMP/pythia-launch.XXXXXX")
    trap 'rm -rf -- "$launch_data"' EXIT
    export PYTHIA_DATA_DIR="$launch_data" PYTHIA_DATADIR_OVERRIDE="$launch_data/datadir"
    export XDG_CONFIG_HOME="$launch_data/config" XDG_DATA_HOME="$launch_data/data"
    export XDG_CACHE_HOME="$launch_data/cache" XDG_STATE_HOME="$launch_data/state"
    python -I "$ROOT/ui-native/ci/check_folder_launch.py" "$BIN" | tee "$OUT/folder-launch.txt"
  )
  echo "== Steam handoff through the native launch adapter"
  (
    steam_data=$(mktemp -d "$TMP/pythia-steam.XXXXXX")
    trap 'rm -rf -- "$steam_data"' EXIT
    export PYTHIA_DATA_DIR="$steam_data" PYTHIA_DATADIR_OVERRIDE="$steam_data/datadir"
    export XDG_CONFIG_HOME="$steam_data/config" XDG_DATA_HOME="$steam_data/data"
    export XDG_CACHE_HOME="$steam_data/cache" XDG_STATE_HOME="$steam_data/state"
    python -I "$ROOT/ui-native/ci/check_folder_launch.py" --steam-fixture "$BIN" | tee "$OUT/steam-launch.txt"
  )
fi

echo "== 1. no Pythia has run here"
set +e
PYTHIA_DATA_DIR="$TMP/pythia-none" "$BIN" --probe | tee "$OUT/probe-none.txt"
status=${PIPESTATUS[0]}
set -e
test "$status" -eq 2
grep -q '^unavailable: Pythia has not run on this computer yet' "$OUT/probe-none.txt"

echo "== 2. the real Backend"
DATA="$TMP/pythia-data"
start_server "$DATA" "$OUT/server-probe.log"
PYTHIA_DATA_DIR="$DATA" "$BIN" --probe | tee "$OUT/probe.txt"
grep '^hello: ' "$OUT/probe.txt" | grep -q '"status":"ok"'
grep '^hello: ' "$OUT/probe.txt" | grep -q '"server":"pythia"'
grep '^get_system_info: ' "$OUT/probe.txt" | grep -q '"status":"ok"'
grep '^get_system_info: ' "$OUT/probe.txt" | grep -q '"system_uuid"'
# The typed calls: ok and read as GetGamesResult and GetRunningGamesResult (a malformed answer would have failed the probe).
grep -q '^get_games: ok games=[0-9][0-9]* version=' "$OUT/probe.txt"
grep -q '^get_running_games: ok games=[0-9][0-9]*$' "$OUT/probe.txt"
stop_server
set +e
PYTHIA_DATA_DIR="$DATA" "$BIN" --probe | tee "$OUT/probe-gone.txt"
status=${PIPESTATUS[0]}
set -e
test "$status" -eq 2
grep -q '^unavailable: Pythia is not running' "$OUT/probe-gone.txt"

echo "== 3. reconnect: the Backend is killed and started again while the client runs"
DATA="$TMP/pythia-reconnect"
start_server "$DATA" "$OUT/server-reconnect-1.log"
PYTHIA_DATA_DIR="$DATA" "$BIN" --watch >"$OUT/watch.log" 2>&1 &
watch_pid=$!
wait_for "$OUT/watch.log" '^state: ready' 60
kill -9 "$server_pid"
wait "$server_pid" 2>/dev/null || true
wait_for "$OUT/watch.log" '^state: unavailable' 30
start_server "$DATA" "$OUT/server-reconnect-2.log"
restarted=$SECONDS
for _ in $(seq 1 40); do
  kill -0 "$watch_pid" 2>/dev/null || break
  sleep 1
done
kill -0 "$watch_pid" 2>/dev/null && {
  echo "the client did not come back"
  cat "$OUT/watch.log"
  kill -9 "$watch_pid"
  exit 1
}
wait "$watch_pid"
echo "the client was back $((SECONDS - restarted)) seconds after the Backend said ready"
test $((SECONDS - restarted)) -le 30
cat "$OUT/watch.log"
stop_server

if [ "$WINDOW" = "--window" ]; then
  echo "== 4. the window, under Xvfb, against the live Backend"
  DATA=$(mktemp -d "$TMP/pythia-window.XXXXXX")
  staged_frontend="$DATA/native-ui"
  python -I "$ROOT/packaging/stage_gaming_themes.py" "$staged_frontend"
  window_bin="$staged_frontend/pythia-ui"
  cp "$BIN" "$window_bin"
  if [ -d "$(dirname "$BIN")/lib" ]; then
    cp -a "$(dirname "$BIN")/lib" "$staged_frontend/"
  fi
  export XDG_CONFIG_HOME="$DATA/config" XDG_DATA_HOME="$DATA/data"
  export XDG_CACHE_HOME="$DATA/cache" XDG_STATE_HOME="$DATA/state"
  export PYTHIA_DATADIR_OVERRIDE="$DATA/datadir"
  export PYTHIA_DATA_DIR="$DATA" LIBGL_ALWAYS_SOFTWARE=1 SDL_VIDEODRIVER=x11
  export OUT window_bin ROOT
  rm -f "$OUT/startup-failure-focus-ok"
  window_theme=${PYTHIA_WINDOW_SMOKE_THEME:-decaffe}
  unset PYTHIA_GAMING_THEME PYTHIA_BUNDLED_GAMING_THEME PYTHIA_BUNDLED_PORTRAIT_THEME PYTHIA_BUNDLED_UI_SOUNDS
  case "$window_theme" in
    decaffe) ;;
    slate) export PYTHIA_BUNDLED_GAMING_THEME="$staged_frontend/themes/slate-es-de/theme.xml" ;;
    *) echo "Unknown window smoke theme: $window_theme" >&2; exit 2 ;;
  esac
  if [ "$KEYBOARD_SMOKE" != only ]; then
  (
    empty_data=$(mktemp -d "$TMP/pythia-empty-import.XXXXXX")
    trap 'stop_server; rm -rf -- "$empty_data"' EXIT
    export PYTHIA_DATA_DIR="$empty_data" PYTHIA_DATADIR_OVERRIDE="$empty_data/datadir"
    export XDG_CONFIG_HOME="$empty_data/config" XDG_DATA_HOME="$empty_data/data"
    export XDG_CACHE_HOME="$empty_data/cache" XDG_STATE_HOME="$empty_data/state"
    PYTHIA_SERVE_EMIT=gamesChanged start_server "$empty_data" "$OUT/server-empty-import.log"
    # xvfb-run's intermediate shell may strip exported Bash functions.
    xvfb-run -a -s "-screen 0 1280x800x24" bash -ec "$(declare -f wait_for)"$'\n''
      log="$OUT/empty-import.log"
      "$window_bin" --smoke-empty-import >"$log" 2>&1 &
      app=$!
      trap "kill $app 2>/dev/null || true" EXIT
      wait_for "$log" "^smoke: ready$" 125
      # The empty library uses the fallback shell, not the populated shared shell.
      # Open its real Quick Menu, advance to Plugins and activate a registered plugin.
      python -I "$ROOT/ui-native/ci/select_library.py"
      sleep 1
      python -I "$ROOT/ui-native/ci/select_library.py" --keep-focus F2
      for _ in $(seq 1 12); do
        if grep -q "^ui: empty library QAM plugins ready$" "$log"; then break; fi
        python -I "$ROOT/ui-native/ci/select_library.py" --keep-focus Page_Down
        if wait_for "$log" "^ui: empty library QAM plugins ready$" 1 >/dev/null; then break; fi
      done
      wait_for "$log" "^ui: empty library QAM plugins ready$" 5
      sleep 1
      import -window root "$OUT/empty-qam-plugins.png"
      for _ in $(seq 1 4); do
        python -I "$ROOT/ui-native/ci/select_library.py" --keep-focus Return
        if wait_for "$log" "^ui: empty library QAM plugin detail ready$" 2 >/dev/null; then break; fi
      done
      wait_for "$log" "^ui: empty library QAM plugin detail ready$" 5
      sleep 1
      import -window root "$OUT/empty-qam-plugin-detail.png"
      python -I "$ROOT/ui-native/ci/select_library.py" --keep-focus Escape
      wait_for "$log" "^ui: empty library QAM plugin detail back$" 5
      # Back popped the plugin detail rather than dismissing the whole QAM. The next Back closes the list.
      sleep 1
      python -I "$ROOT/ui-native/ci/select_library.py" --keep-focus Escape
      # The window takes focus and places the empty library focus a few frames after the first key could arrive, so
      # press Return until Import opens; one second apart, so a press can never land twice.
      opened=0
      for _ in $(seq 1 12); do
        python -I "$ROOT/ui-native/ci/select_library.py" Return
        if wait_for "$log" "^ui: opened Import from empty library$" 1 >/dev/null; then opened=1; break; fi
      done
      test "$opened" = 1 || wait_for "$log" "^ui: opened Import from empty library$" 1
      python -I "$ROOT/ui-native/ci/select_library.py" --keep-focus Escape
      wait_for "$log" "^ui: returned from Import to empty library$" 10
      python -I "$ROOT/ui-native/ci/select_library.py" --keep-focus Return
      wait "$app"
      trap - EXIT
      test "$(grep -c "^ui: opened Import from empty library$" "$log")" = 2
      grep -q "^smoke: ok$" "$log"
    '
  )
  fi
  if [ "$KEYBOARD_SMOKE" != only ]; then
  (
    home_data=$(mktemp -d "$TMP/pythia-home.XXXXXX")
    trap 'stop_server; rm -rf -- "$home_data"' EXIT
    export PYTHIA_DATA_DIR="$home_data" PYTHIA_DATADIR_OVERRIDE="$home_data/datadir"
    export XDG_CONFIG_HOME="$home_data/config" XDG_DATA_HOME="$home_data/data"
    export XDG_CACHE_HOME="$home_data/cache" XDG_STATE_HOME="$home_data/state"
    python -I "$ROOT/ui-native/ci/check_folder_launch.py" --seed-only
    PYTHIA_SERVE_EMIT=gamesChanged start_server "$home_data" "$OUT/server-home.log"
    xvfb-run -a -s "-screen 0 1280x800x24" bash -ec "$(declare -f wait_for)"$'\n''
      log="$OUT/home.log"
      "$window_bin" --smoke-home >"$log" 2>&1 &
      app=$!
      trap "kill $app 2>/dev/null || true" EXIT
      wait_for "$log" "^smoke: ready$" 125
      grep -q "^ui: showing shared Home" "$log"
      import -window root "$OUT/home.png" || true
      wait "$app" || { cat "$log"; exit 1; }
      trap - EXIT
      grep -q "^smoke: ok$" "$log"
      "$window_bin" --smoke-home-game >"$OUT/game.log" 2>&1 &
      app=$!
      trap "kill $app 2>/dev/null || true" EXIT
      wait_for "$OUT/game.log" "^smoke: ready$" 125
      import -window root "$OUT/game.png" || true
      wait "$app" || { cat "$OUT/game.log"; exit 1; }
      "$window_bin" --smoke-home-pc >"$OUT/pc.log" 2>&1 &
      app=$!
      trap "kill $app 2>/dev/null || true" EXIT
      wait_for "$OUT/pc.log" "^smoke: ready$" 125
      import -window root "$OUT/pc.png" || true
      wait "$app" || { cat "$OUT/pc.log"; exit 1; }
      trap - EXIT
    '
  )
  fi
  if [ "$KEYBOARD_SMOKE" = skip ]; then
    echo "integration: ok (the keyboard window smoke runs as its own step)"
    exit 0
  fi
  PYTHIA_DATA_DIR="$DATA" python -I "$ROOT/ui-native/ci/check_folder_launch.py" --seed-only
  PYTHIA_SERVE_EMIT=gamesChanged PYTHIA_WINDOW_EXIT_FIXTURE=1 start_server "$DATA" "$OUT/server-window.log"
  xvfb-run -a -s "-screen 0 1280x800x24" bash -c '
    "$window_bin" --smoke-keyboard >"$OUT/ui.log" 2>&1 &
    app=$!
    for _ in $(seq 1 150); do
      grep -q "^smoke: " "$OUT/ui.log" && break
      kill -0 "$app" 2>/dev/null || break
      sleep 1
    done
    if grep -q "^smoke: ready" "$OUT/ui.log"; then
      drive_keyboard() {
        if python -I "$ROOT/ui-native/ci/select_library.py" "$@"; then return; fi
        kill "$app" 2>/dev/null || true
        wait "$app" 2>/dev/null || true
        echo "Keyboard driver failed" >"$OUT/ui.exit"
        exit 0
      }
      wait_for_ui() {
        for _ in $(seq 1 "${WAIT_TENTHS:-250}"); do
          sed -n "${2:-1},\$p" "$OUT/ui.log" | grep "$1" >/dev/null && return 0
          kill -0 "$app" 2>/dev/null || return 1
          sleep 0.1
        done
        return 1
      }
      # Without a window manager nothing focuses the window, and the Home view places its focus only once the window
      # is focused, so focus it first (no keys) and wait for Home before the first key; an earlier key is dropped.
      drive_keyboard
      if WAIT_TENTHS=300 wait_for_ui "^ui: focused Home system=collection:all$"; then
        drive_keyboard F4
        if wait_for_ui "^ui: focused Home search$"; then
          drive_keyboard --keep-focus l a u
          if wait_for_ui "^ui: Home search found game id=launch-fixture$"; then
            drive_keyboard --keep-focus Down
            if wait_for_ui "^ui: Home search selected game id=launch-fixture$"; then
              drive_keyboard --keep-focus Up
              wait_for_ui "^ui: Home search returned cursor to field$"
            fi
          fi
          drive_keyboard --keep-focus Escape
        fi
        drive_keyboard Return
        if wait_for_ui "^ui: opened Home system list=collection:all$" &&
          wait_for_ui "^ui: focused themed library game=launch-fixture group=collection:all$"; then
          drive_keyboard F6
          if wait_for_ui "^ui: reached Library list options$"; then
            # The themed list options open on Jump to letter (Sort by is skipped), then Random game, Refresh, Close.
            drive_keyboard --keep-focus Down Down Return
            if wait_for_ui "^ui: refreshed themed library group=collection:all$"; then
              # The options dialog is still closing; an Escape sent now can be dropped.
              sleep 2
              drive_keyboard Escape
              wait_for_ui "^ui: restored Home system focus=collection:all$"
            fi
          fi
        fi
      fi
      drive_keyboard F4
      if wait_for_ui "^ui: focused Home search again$"; then
        drive_keyboard --keep-focus l a u Return
      fi
      if wait_for_ui "^ui: rendered ungrouped library$" &&
        wait_for_ui "^ui: focused library search result id=launch-fixture$" &&
        drive_keyboard F4 &&
        wait_for_ui "^ui: focused ungrouped library search$"; then
        next_result_line=$(( $(wc -l <"$OUT/ui.log") + 1 ))
        drive_keyboard --keep-focus Return
        if wait_for_ui "^ui: focused library search result id=launch-fixture$" "$next_result_line"; then
          drive_keyboard F2 Page_Down
        fi
        if wait_for_ui "^ui: reached Quick Menu Downloads$"; then
          next_list_options_line=$(( $(wc -l <"$OUT/ui.log") + 1 ))
          drive_keyboard Escape
          # F6 is only heard once the Library has its focus back from the Quick Menu.
          wait_for_ui "^ui: focused library game=launch-fixture$" "$next_list_options_line"
          drive_keyboard F6
          if wait_for_ui "^ui: reached Library list options$" "$next_list_options_line"; then
            # The list options open on Jump to letter.
            drive_keyboard --keep-focus Return
            if wait_for_ui "^ui: reached Library letter picker$"; then
              drive_keyboard --keep-focus Escape
              if wait_for_ui "^ui: restored Library letter action focus$"; then
                drive_keyboard --keep-focus Up Up Return
              fi
            fi
          fi
          if wait_for_ui "^ui: reached Library filters$"; then
            # System is the first facet. The library card always has a system, including Unknown.
            next_filter_focus_line=$(( $(wc -l <"$OUT/ui.log") + 1 ))
            drive_keyboard --keep-focus Return Return
            if ! wait_for_ui "^ui: changed System filter selected=true$" "$next_filter_focus_line"; then
              kill "$app" 2>/dev/null || true
              wait "$app" 2>/dev/null || true
              echo "Keyboard did not activate a nested System filter" >"$OUT/ui.exit"
              exit 0
            fi
            drive_keyboard --keep-focus Escape
            if sed -n "${next_filter_focus_line},\$p" "$OUT/ui.log" | grep -q "^ui: restored Library filter focus$"; then
              kill "$app" 2>/dev/null || true
              wait "$app" 2>/dev/null || true
              echo "Back from a nested filter closed the filter sheet" >"$OUT/ui.exit"
              exit 0
            fi
            drive_keyboard --keep-focus Escape
            if wait_for_ui "^ui: restored Library filter focus$" "$next_filter_focus_line"; then
              next_focus_line=$(( $(wc -l <"$OUT/ui.log") + 1 ))
              # Focus stays on the Filter control and Up/Down do not leave it; Return from the search field reaches the game.
              sleep 2
              drive_keyboard F4
              wait_for_ui "^ui: focused ungrouped library search$" "$next_focus_line"
              drive_keyboard --keep-focus Return
              if wait_for_ui "^ui: focused library game=launch-fixture$" "$next_focus_line"; then
                drive_keyboard Return
                if wait_for_ui "^ui: rendered game detail id=launch-fixture tab=OVERVIEW$" &&
                  wait_for_ui "^ui: focused game detail Play id=launch-fixture$"; then
                  fixture="$PYTHIA_DATA_DIR/launch-fixture/Fixture.sh"
                  cp "$fixture" "$PYTHIA_DATA_DIR/original-fixture"
                  restore_startup_fixture() {
                    rm -f "$PYTHIA_DATA_DIR/wait-for-fixture-exit"
                    cat "$PYTHIA_DATA_DIR/original-fixture" >"$fixture"
                  }
                  trap restore_startup_fixture EXIT
                  printf "#!/bin/sh\nexit 7\n" >"$fixture"
                  touch "$PYTHIA_DATA_DIR/wait-for-fixture-exit"
                  next_startup_line=$(( $(wc -l <"$OUT/ui.log") + 1 ))
                  drive_keyboard F3
                  if ! wait_for_ui "^ui: launch failure ready id=launch-fixture message=Game exited during startup (code 7).$" "$next_startup_line"; then
                    restore_startup_fixture
                    trap - EXIT
                    kill "$app" 2>/dev/null || true
                    wait "$app" 2>/dev/null || true
                    echo "Startup failure dialog did not appear" >"$OUT/ui.exit"
                    exit 0
                  fi
                  restore_startup_fixture
                  trap - EXIT
                  next_play_line=$(( $(wc -l <"$OUT/ui.log") + 1 ))
                  drive_keyboard --keep-focus Escape
                  if wait_for_ui "^ui: focused game detail Play id=launch-fixture$" "$next_play_line"; then
                    touch "$OUT/startup-failure-focus-ok"
                  fi
                  # Allow the completed dialog exit motion before sending the next tab key.
                  sleep 2
                  drive_keyboard Page_Down
                  if wait_for_ui "^ui: rendered game detail id=launch-fixture tab=VERSIONS$"; then
                    drive_keyboard F2
                    if wait_for_ui "^ui: opened Quick Menu over game detail id=launch-fixture$"; then
                      drive_keyboard F1
                      if wait_for_ui "^ui: opened Main Menu over game detail id=launch-fixture$"; then
                        next_close_line=$(( $(wc -l <"$OUT/ui.log") + 1 ))
                        # ShellMenuState replaces Quick Menu with Main Menu. One Back closes the active overlay.
                        drive_keyboard Escape
                        if ! wait_for_ui "^ui: dismissed shell menu on game detail id=launch-fixture$" "$next_close_line"; then
                          kill "$app" 2>/dev/null || true
                          wait "$app" 2>/dev/null || true
                          echo "Main Menu Back did not restore the game detail" >"$OUT/ui.exit"
                          exit 0
                        fi
                      fi
                    fi
                    drive_keyboard F5
                    if wait_for_ui "^ui: game options ready id=launch-fixture$"; then
                      next_options_line=$(( $(wc -l <"$OUT/ui.log") + 1 ))
                      drive_keyboard --keep-focus hold:Escape
                      if wait_for_ui "^ui: overlay blocked repeat action=B$" "$next_options_line"; then
                        if sed -n "${next_options_line},\$p" "$OUT/ui.log" | grep -q "^ui: restored game focus id=launch-fixture$"; then
                          kill "$app" 2>/dev/null || true
                          wait "$app" 2>/dev/null || true
                          echo "Held Back leaked through the game options overlay" >"$OUT/ui.exit"
                          exit 0
                        fi
                        reopen_line=$(( $(wc -l <"$OUT/ui.log") + 1 ))
                        drive_keyboard F5
                        if wait_for_ui "^ui: game options ready id=launch-fixture$" "$reopen_line"; then
                          drive_keyboard --keep-focus Return
                        fi
                      fi
                    fi
                    if wait_for_ui "^ui: launch feedback cleared id=launch-fixture$" &&
                      wait_for_ui "^ui: retained game detail Play focus while running id=launch-fixture$" &&
                      wait_for_ui "^ui: running game detail input ready id=launch-fixture$"; then
                      drive_keyboard F5
                      if wait_for_ui "^ui: focused running-game sheet id=launch-fixture$"; then
                        # The sheet rebuilds on each running-status refresh; keys sent in that moment are dropped.
                        sleep 2
                        drive_keyboard --keep-focus Down
                        # Keep the existing bounded attempts while the running-game sheet settles and checks quit state.
                        for _ in 1 2 3 4 5 6 7 8; do
                          sleep 1
                          drive_keyboard --keep-focus Return
                          sleep 1
                          grep -q "^ui: game detail quit confirmation id=launch-fixture$" "$OUT/ui.log" && break
                        done
                        if wait_for_ui "^ui: game detail quit confirmation id=launch-fixture$"; then
                          next_hold_line=$(( $(wc -l <"$OUT/ui.log") + 1 ))
                          drive_keyboard --keep-focus hold:Escape
                          wait_for_ui "^ui: cancelled game detail quit id=launch-fixture$"
                          if sed -n "${next_hold_line},\$p" "$OUT/ui.log" | grep -q "^ui: restored game focus id=launch-fixture$"; then
                            kill "$app" 2>/dev/null || true
                            wait "$app" 2>/dev/null || true
                            echo "Held Cancel leaked through the quit confirmation" >"$OUT/ui.exit"
                            exit 0
                          fi
                        fi
                      fi
                      drive_keyboard Escape
                      if wait_for_ui "^ui: restored game focus id=launch-fixture$"; then
                        drive_keyboard F2 Page_Up
                        if wait_for_ui "^ui: Quick Menu running game id=launch-fixture$"; then
                          drive_keyboard Down
                          if wait_for_ui "^ui: Quick Menu focused running game id=launch-fixture$"; then
                            drive_keyboard F3
                            if wait_for_ui "^ui: Quick Menu quit confirmation id=launch-fixture$"; then
                              drive_keyboard --keep-focus Down Return
                            fi
                            if wait_for_ui "^ui: Quick Menu stopped game id=launch-fixture$"; then
                              # The quit dialog is still closing; tab keys sent now are dropped.
                              sleep 2
                              drive_keyboard Page_Down
                              sleep 1
                              drive_keyboard Page_Down
                              if wait_for_ui "^ui: Quick Menu returned to Downloads after stopping id=launch-fixture$"; then
                                drive_keyboard Down Down
                                if wait_for_ui "^ui: Quick Downloads focused \(View activity\|Manage downloads\)$"; then
                                  drive_keyboard Page_Up Down
                                  if wait_for_ui "^ui: Quick Menu focused System tile=Settings$"; then
                                    drive_keyboard Right
                                    if wait_for_ui "^ui: Quick Menu focused System tile=Activity$"; then
                                      drive_keyboard Return
                                      if wait_for_ui "^ui: rendered Activity$"; then
                                        # The Quick Menu is still closing and focus has not reached the page; an Escape now is dropped.
                                        sleep 2
                                        drive_keyboard Escape
                                        if wait_for_ui "^ui: returned from Activity to Library$"; then
                                          sleep 2
                                          drive_keyboard Escape
                                          wait_for_ui "^ui: returned from Library to Home$"
                                        fi
                                      fi
                                    fi
                                  fi
                                fi
                              fi
                            fi
                          fi
                        fi
                      fi
                    fi
                  fi
                fi
              fi
            fi
          fi
        fi
      fi
    fi
    import -window root "$OUT/screen.png" || true
    set +e
    wait "$app"
    echo "exit=$?" >"$OUT/ui.exit"
  '
  cat "$OUT/ui.log"
  cat "$OUT/ui.exit"
  grep -q '^ui: overlay blocked repeat action=B$' "$OUT/ui.log"
  grep -q '^ui: rendered library games=1$' "$OUT/ui.log"
  grep -q '^ui: loaded bundled Gaming Mode theme$' "$OUT/ui.log"
  grep -q '^ui: focused Home search$' "$OUT/ui.log"
  grep -q '^ui: Home search found game id=launch-fixture$' "$OUT/ui.log"
  grep -q '^ui: focused library search result id=launch-fixture$' "$OUT/ui.log"
  grep -q '^ui: focused ungrouped library search$' "$OUT/ui.log"
  grep -q '^ui: Home search returned cursor to field$' "$OUT/ui.log"
  grep -q '^ui: reached Quick Menu Downloads$' "$OUT/ui.log"
  grep -Eq '^ui: Quick Downloads focused (View activity|Manage downloads)$' "$OUT/ui.log"
  grep -q '^ui: reached Library list options$' "$OUT/ui.log"
  grep -q '^ui: refreshed themed library group=collection:all$' "$OUT/ui.log"
  grep -q '^ui: restored Library letter action focus$' "$OUT/ui.log"
  grep -q '^ui: reached Library filters$' "$OUT/ui.log"
  grep -q '^ui: restored Library filter focus$' "$OUT/ui.log"
  grep -q '^ui: rendered game detail id=launch-fixture tab=VERSIONS$' "$OUT/ui.log"
  grep -q '^ui: opened Quick Menu over game detail id=launch-fixture$' "$OUT/ui.log"
  grep -q '^ui: opened Main Menu over game detail id=launch-fixture$' "$OUT/ui.log"
  grep -q '^ui: dismissed shell menu on game detail id=launch-fixture$' "$OUT/ui.log"
  grep -q '^ui: activated game options primary action id=launch-fixture$' "$OUT/ui.log"
  grep -q '^ui: launch failure ready id=launch-fixture message=Game exited during startup (code 7).$' "$OUT/ui.log"
  test -f "$OUT/startup-failure-focus-ok"
  grep -q '^ui: backend reports running game id=launch-fixture$' "$OUT/ui.log"
  grep -q '^ui: retained game detail Play focus while running id=launch-fixture$' "$OUT/ui.log"
  grep -q '^ui: launch feedback cleared id=launch-fixture$' "$OUT/ui.log"
  grep -q '^ui: cancelled game detail quit id=launch-fixture$' "$OUT/ui.log"
  grep -q '^ui: restored game focus id=launch-fixture$' "$OUT/ui.log"
  grep -q '^ui: Quick Menu running game id=launch-fixture$' "$OUT/ui.log"
  grep -q '^ui: Quick Menu quit confirmation id=launch-fixture$' "$OUT/ui.log"
  grep -q '^ui: Quick Menu stopped game id=launch-fixture$' "$OUT/ui.log"
  grep -q '^ui: Quick Menu returned to Downloads after stopping id=launch-fixture$' "$OUT/ui.log"
  grep -q '^ui: Quick Menu focused System tile=Settings$' "$OUT/ui.log"
  grep -q '^ui: Quick Menu focused System tile=Activity$' "$OUT/ui.log"
  grep -q '^ui: rendered Activity$' "$OUT/ui.log"
  grep -q '^ui: returned from Library to Home$' "$OUT/ui.log"
  grep -q '^ui: restored Home system focus=collection:all$' "$OUT/ui.log"
  if [ "$window_theme" = slate ]; then
    grep -qx 'ui: completed themed slide=systemToGamelist' "$OUT/ui.log"
    grep -qx 'ui: completed themed slide=gamelistToSystem' "$OUT/ui.log"
  else
    grep -qx 'ui: swapped themed view at full fade=systemToGamelist' "$OUT/ui.log"
    grep -qx 'ui: swapped themed view at full fade=gamelistToSystem' "$OUT/ui.log"
  fi
  grep -q '^smoke: ok' "$OUT/ui.log"
  # The patched compose-native ends the window cleanly (the stock one raised BadWindow on teardown, exit 1).
  grep -q '^exit=0' "$OUT/ui.exit"
  test -s "$OUT/screen.png"
fi
echo "integration: ok"
