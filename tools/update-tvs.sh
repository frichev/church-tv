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

# ---------- get adb (downloads Google's platform-tools the first time) ----------
ADB="$(command -v adb || true)"
if [ -z "${ADB}" ]; then
  TOOLS="${HERE}/platform-tools"
  if [ ! -x "${TOOLS}/adb" ]; then
    case "$(uname -s)" in
      Darwin) ZIP=platform-tools-latest-darwin.zip ;;
      Linux)  ZIP=platform-tools-latest-linux.zip ;;
      *) echo "Please install Android platform-tools (adb) first."; exit 1 ;;
    esac
    echo "Downloading Android platform-tools (adb) from Google..."
    curl -fsSL -o "${HERE}/${ZIP}" "https://dl.google.com/android/repository/${ZIP}" || { echo "Download failed."; exit 1; }
    (cd "${HERE}" && unzip -q -o "${ZIP}" && rm -f "${ZIP}")
  fi
  ADB="${TOOLS}/adb"
fi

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
        # The TV answers ping, so it's on. Can this Terminal reach its control page (port 8080)?
        if curl -s -o /dev/null -m 5 "http://${TV}:8080/"; then
          echo "The TV is on and this Mac can reach its control page, but the TV refuses update"
          echo "connections (port 5555) even with ADB Debugging on. Use Downloader on the TV for now,"
          echo "and send Claude this output: there are other ways to update without visiting the TVs."
        else
          echo "macOS is blocking Terminal from devices on the local network (ping works, other connections don't)."
          echo "Fix: System Settings -> Privacy & Security -> Local Network -> turn ON \"Terminal\"."
          echo "Then quit Terminal completely (Terminal menu -> Quit Terminal) and double-click the icon again."
          echo "If Terminal isn't in that list, restart the Mac once and try again: macOS should then ask to allow it."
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
