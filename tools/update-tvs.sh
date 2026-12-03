#!/bin/bash
# Church TV - update every TV in one go, from a Mac on the church network.
#
#   bash update-tvs.sh                      (updates the TVs listed below)
#   bash update-tvs.sh 192.168.1.154        (or just the TVs you name)
#
# Each TV needs ADB Debugging ON (Settings -> My Fire TV -> Developer Options).
# The first time this Mac connects to a TV, that TV shows "Allow USB debugging?":
# tick "Always allow from this computer" and choose OK. After that, no TV needs touching.
# Announcements, settings, PINs and colors are kept.

set -u
TVS="192.168.1.154 192.168.1.129"       # Connections Room TV, Lobby TV
[ $# -gt 0 ] && TVS="$*"
REPO="frichev/church-tv"
PKG="org.heartofthefather.churchtv"
HERE="$(cd "$(dirname "$0")" && pwd)"

# ---------- get adb ----------
# Always use our own up-to-date copy of Google's platform-tools (kept next to this script), not
# whatever adb may already be installed on the Mac: an older copy elsewhere can be blocked from the
# local network by macOS ("No route to host") even when this one works.
TOOLS="${HERE}/platform-tools"
case "$(uname -s)" in
  Darwin) ZIP=platform-tools-latest-darwin.zip ;;
  Linux)  ZIP=platform-tools-latest-linux.zip ;;
  *) echo "This updater runs on a Mac."; exit 1 ;;
esac
# Refresh it once a month so it stays current.
if [ ! -x "${TOOLS}/adb" ] || [ -n "$(find "${TOOLS}/adb" -mtime +30 2>/dev/null)" ]; then
  echo "Downloading Android platform-tools (adb) from Google..."
  if curl -fsSL -o "${HERE}/${ZIP}" "https://dl.google.com/android/repository/${ZIP}"; then
    rm -rf "${TOOLS}"
    (cd "${HERE}" && unzip -q -o "${ZIP}" && rm -f "${ZIP}")
    touch "${TOOLS}/adb" 2>/dev/null
  else
    rm -f "${HERE}/${ZIP}"
    [ -x "${TOOLS}/adb" ] || { echo "Couldn't download adb from Google."; exit 1; }
    echo "(Couldn't refresh adb; using the saved copy.)"
  fi
fi
ADB="${TOOLS}/adb"
# Stop any adb helper started by a different adb copy, so ours is the one talking to the TVs.
"${ADB}" kill-server >/dev/null 2>&1
echo "Using $("${ADB}" version 2>/dev/null | head -1) (${ADB})"

# ---------- download the newest app ----------
# Ask GitHub for the newest commit and download that exact file, so a just-published
# update is never missed because of GitHub's 5-minute download cache.
SHA="$(curl -fsSL "https://api.github.com/repos/${REPO}/commits/main" 2>/dev/null | grep -m1 '"sha"' | sed 's/.*"sha": *"\([0-9a-f]*\)".*/\1/')"
if [ -n "${SHA}" ]; then URL="https://raw.githubusercontent.com/${REPO}/${SHA}/ChurchTV.apk"
else URL="https://github.com/${REPO}/raw/main/ChurchTV.apk"; fi
APK="${HERE}/ChurchTV-latest.apk"
echo "Downloading the newest Church TV app..."
curl -fsSL -o "${APK}" "${URL}" || { echo "Couldn't download the app from GitHub."; exit 1; }

ok=0; failed=""
for TV in ${TVS}; do
  echo
  echo "=== ${TV} ==="
  "${ADB}" disconnect "${TV}:5555" >/dev/null 2>&1
  # Is anything answering at that address at all? (A TV that's off or asleep doesn't.)
  if ping -c 1 -W 2000 "${TV}" >/dev/null 2>&1 || ping -c 1 -W 2 "${TV}" >/dev/null 2>&1; then REACH=yes; else REACH=no; fi
  CONNECT="$("${ADB}" connect "${TV}:5555" 2>&1 | tr -d '\r')"
  case "${CONNECT}" in
    *"No route to host"*)
      "${ADB}" kill-server >/dev/null 2>&1; sleep 1
      CONNECT="$("${ADB}" connect "${TV}:5555" 2>&1 | tr -d '\r')" ;;
  esac
  STATE=""
  case "${CONNECT}" in
    *"connected to"*)
      for i in $(seq 1 20); do
        STATE="$("${ADB}" -s "${TV}:5555" get-state 2>&1 | tr -d '\r' || true)"
        [ "${STATE}" = "device" ] && break
        [ "${i}" = "2" ] && echo "Waiting for permission... The TV should be showing \"Allow USB debugging?\": tick \"Always allow from this computer\" and choose OK."
        sleep 2
      done ;;
  esac
  if [ "${STATE}" != "device" ]; then
    case "${CONNECT}${STATE}" in
      *unauthorized*|*"connected to"*)
        echo "Not allowed yet: the TV didn't approve this Mac. Make sure the TV is ON, run this again, and when the TV asks"
        echo "\"Allow USB debugging?\", tick \"Always allow from this computer\" and choose OK." ;;
      *refused*)
        echo "The TV is on the network but ADB Debugging is OFF."
        echo "On the TV: Settings -> My Fire TV -> Developer Options -> ADB Debugging -> ON. Then run this again." ;;
      *"No route to host"*)
        # adb says "no route", but can Apple's own tools reach the TV's update port? Then macOS is
        # blocking adb itself (Local Network privacy), not the network or the TV.
        if nc -z -G 3 "${TV}" 5555 >/dev/null 2>&1 || nc -z -w 3 "${TV}" 5555 >/dev/null 2>&1; then
          echo "The TV is ready for updates, but macOS is blocking the update tool (adb) from the local network."
          echo "Fix: System Settings -> Privacy & Security -> Local Network: turn ON \"Terminal\" (and \"adb\" if listed)."
          echo "Then quit Terminal completely (Terminal menu -> Quit Terminal) and double-click the icon again."
          echo "If neither is listed, restart the Mac once and try again; macOS should then ask to allow it."
        else
          echo "This Mac can't reach the TV's update port (5555). Check the TV is on and ADB Debugging is ON."
        fi ;;
      *)
        if [ "${REACH}" = "no" ]; then
          echo "No answer from ${TV}: the TV is probably off or asleep. Turn it on (from version 2.2 it can"
          echo "stay reachable in standby) and run this again. Also check this Mac is on the church network."
        else
          echo "The TV answers but not for updates. Check ADB Debugging is ON in Developer Options, then run this again."
        fi ;;
    esac
    echo "(details: ${CONNECT} ${STATE})"
    failed="${failed} ${TV}"; continue
  fi
  BEFORE="$("${ADB}" -s "${TV}:5555" shell dumpsys package "${PKG}" 2>/dev/null | tr -d '\r' | grep -m1 versionName | sed 's/.*versionName=//')"
  RESULT="$("${ADB}" -s "${TV}:5555" install -r "${APK}" 2>&1 | tr -d '\r' | tail -1)"
  AFTER="$("${ADB}" -s "${TV}:5555" shell dumpsys package "${PKG}" 2>/dev/null | tr -d '\r' | grep -m1 versionName | sed 's/.*versionName=//')"
  if [ "${RESULT}" = "Success" ]; then
    # Bring Church TV back on screen (the update closes it).
    "${ADB}" -s "${TV}:5555" shell am start -n "${PKG}/.MainActivity" >/dev/null 2>&1
    echo "Updated: version ${BEFORE:-not installed} -> ${AFTER}"
    ok=$((ok + 1))
  else
    echo "Update failed: ${RESULT}"
    failed="${failed} ${TV}"
  fi
done

echo
if [ -z "${failed}" ]; then echo "Done: ${ok} TV(s) updated."
else echo "Updated ${ok} TV(s). Not updated:${failed}"; exit 1; fi
