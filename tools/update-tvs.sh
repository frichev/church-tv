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
  "${ADB}" connect "${TV}:5555" >/dev/null 2>&1
  STATE=""
  for i in $(seq 1 15); do
    STATE="$("${ADB}" -s "${TV}:5555" get-state 2>/dev/null || true)"
    [ "${STATE}" = "device" ] && break
    [ "${i}" = "2" ] && echo "Waiting for the TV... (if it shows \"Allow USB debugging?\", tick Always allow and choose OK)"
    sleep 2
  done
  if [ "${STATE}" != "device" ]; then
    echo "Couldn't connect. Is the TV on, and is ADB Debugging ON in Developer Options?"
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
