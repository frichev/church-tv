#!/bin/bash
# Puts an "Update Church TVs" icon on the Mac's Desktop. Run once:
#
#   curl -fsSL https://raw.githubusercontent.com/frichev/church-tv/main/tools/install-mac-updater.sh | bash
#
# Double-clicking the icon opens Terminal, fetches the newest update script and
# updates every Church TV. Nothing else to remember.

set -u
DIR="${HOME}/church-tv"
ICON="${HOME}/Desktop/Update Church TVs.command"
mkdir -p "${DIR}"

cat > "${ICON}" <<'EOF'
#!/bin/bash
# Double-click to update every Church TV (made by install-mac-updater.sh).
DIR="${HOME}/church-tv"
mkdir -p "${DIR}"
cd "${DIR}" || exit 1
echo "Getting the newest updater..."
if curl -fsSL -o update-tvs.sh.new "https://raw.githubusercontent.com/frichev/church-tv/main/tools/update-tvs.sh"; then
  mv update-tvs.sh.new update-tvs.sh
else
  rm -f update-tvs.sh.new
  echo "(Couldn't reach GitHub for the newest updater; using the saved copy.)"
fi
if [ -f update-tvs.sh ]; then
  bash update-tvs.sh
else
  echo "No updater saved yet, and GitHub can't be reached. Check the internet connection and try again."
fi
echo
read -n 1 -s -r -p "Press any key to close this window."
echo
EOF
chmod +x "${ICON}"

# Fetch the updater now too, so the icon works even if GitHub is briefly unreachable later.
curl -fsSL -o "${DIR}/update-tvs.sh" "https://raw.githubusercontent.com/frichev/church-tv/main/tools/update-tvs.sh" || true

echo "Done. Double-click \"Update Church TVs\" on your Desktop whenever there's a new version."
echo "(Tip: drag it into the Dock to keep it handy.)"
