# Church TV

A Fire TV app for the Heart of the Father Ministry building TV. It:

- **Starts by itself** when the TV powers up or wakes from standby.
- **Loops announcement videos and images** that you upload from any computer or phone on the building network.
- **Switches to the YouTube livestream automatically** when [@heartofthefatherministry](https://www.youtube.com/@heartofthefatherministry) goes live, and back to announcements when the stream ends.

On a normal Sunday nobody has to touch the TV.

---

## One-time setup (about 20 minutes)

You need: the TV, a phone with the **Amazon Fire TV** app (to use as the remote), and the Mac Mini (or any Mac) on the same network.

### 1. Take control of the TV with your phone
1. Install the **Amazon Fire TV** app on your phone (App Store / Google Play) and join the building Wi-Fi.
2. Open the app. It should find the TCL TV. Tap it and type the 4-digit code shown on the TV.
3. Your phone now works as the remote.

### 2. Note the TV's network address
Go to **Settings → My Fire TV → About → Network**. Write down the **IP address** (for example `192.168.1.50`).

> **Tip:** Ask whoever manages the router to give the TV a *reserved* or *static* IP address (often called a "DHCP reservation"). Otherwise the address can change after a power outage, and the control page bookmark will stop working.

### 3. Turn on Developer Options
1. Go to **Settings → My Fire TV → About**.
2. Highlight the first line (the TV's name) and press **Select 7 times**, until it says "You are now a developer."
3. Go back one screen and open **Developer Options**.
4. Turn **ADB Debugging** **ON**.

### 4. Install Church TV
**Option A — from the Mac (easiest).** Open **Terminal** on the Mac and paste the two lines below, putting your TV's IP address at the end:

```bash
curl -fsSL -o setup-tv.sh https://raw.githubusercontent.com/frichev/church-tv/main/tools/setup-tv.sh
```

```bash
bash setup-tv.sh 192.168.1.50
```

When the TV shows **"Allow USB debugging?"**, tick **Always allow from this computer** and choose **OK**.

The script installs the app, turns off the screensaver, de-bloats the TV, and opens Church TV. (On newer Fire OS 8 TVs it also grants a permission Church TV needs to come on screen by itself. Your Fire OS 7 TV doesn't need it.)

**Option B — with the Downloader app on the TV.**
1. On the TV, search for and install **Downloader** (orange icon, by AFTVnews).
2. In **Developer Options**, open **Install unknown apps** and turn **Downloader** **ON**.
3. Open Downloader, type `https://github.com/frichev/church-tv/raw/main/ChurchTV.apk`, press **Go**, then **Install**.
4. Open **Church TV** once from **Your Apps**. Running the Mac script afterward is optional; it does the de-bloating.

### 5. Put the tile up front (optional)
Press **Home**, go to **Your Apps**, highlight **Church TV**, press **Menu (☰) → Move to front**.

### 6. Turn off Amazon's autoplay and tracking (on the TV)
- **Settings → Preferences → Featured Content:** turn **Allow Video Autoplay** and **Allow Audio Autoplay** **OFF**.
- **Settings → Preferences → Privacy Settings:** turn **Device Usage Data**, **Collect App Usage Data** and **Interest-based Ads** **OFF**.

---

## Everyday use: the control page

On any computer or phone on the building network, open **`http://<TV IP>:8080`** (for example `http://192.168.1.154:8080`) and bookmark it.

**PIN:** the first time anyone opens the control page, it asks them to **create a PIN** (4 to 8 digits), so do this yourself straight after installing. After that, each new computer or phone has to enter the PIN once and then stays signed in. You can change the PIN, or sign a device out, under **Security** at the bottom of the page. Changing the PIN signs out every other device. After 5 wrong PINs, sign-in is locked for 5 minutes. The TV itself never needs the PIN.

- **Duplicate:** show the same slide more than once in the loop (desktop: **Duplicate** button; phone: **⋯ → Duplicate**). The copy appears right after the original; drag it wherever you like. It's the same file, so updating it updates every appearance, and deleting one appearance leaves the others (the file is only erased with its last appearance).
- **Updating a graphic:** just upload the new version **with the same file name**. It replaces the old one in the same spot in the loop (no need to delete it first, and no need for new names like "women-1b.jpg"). The same works for countdown and signage items, which keep their cues and links.
- **Announcements:** drag videos or images in. Use ↑ ↓ to reorder and **Delete** to remove. MP4 videos work best.
- **Reorder** by dragging the ⠿ handle (mouse or finger; hold near the top or bottom edge to scroll), or with ↑ ↓.
- **Mode** dropdown: **Automatic** (normal setting): announcements loop until the channel goes live, then the TV switches to the stream. It switches back when the stream ends.
- **Mode → Show livestream / Show announcements:** a manual override. It lasts until the stream starts or stops, then the TV goes back to Automatic.
- **Check for livestream now:** the TV checks YouTube once a minute; this checks immediately.
- **Restart TV screen:** reloads the TV display if anything looks stuck.

For privacy, the TV never shows the control page address on screen. If you forget it, find the TV's IP address under **Settings → My Fire TV → About → Network** and add `:8080` to the end.

---

## Making changes while the TV is off

With **This TV → Reachable while the TV is off** set to **On** (the default), the app keeps the TV's processor and Wi-Fi awake in standby, so you can open the control page and upload without turning the TV on. The top of the page then says the TV is off, and your changes are on screen when it's turned on. This uses a little extra power in standby. If Fire OS shuts the TV down more completely than this allows, the control page won't load while it's off. The Diagnostics log shows "TV went to standby" and "TV turned on" entries to help check. Unplugging the TV or a power cut always turns everything off.

## Look: colors, title bars and layout

Click **Edit look** at the top of the control page:

- **Color scheme:** Church Yellow, Ocean Blue, Forest Green, Sunset, Light & Bright, or Classic (no title bars). Pick one as a starting point.
- **Page background**, **All panels**, **All title bars**, **Buttons & highlights:** fine-tune the whole page.
- Each section has its own **Bar** and **Panel** color boxes in its top-right corner.
- **Title bars** on/off, **Layout** (one column, or two side by side on wide screens), **Corners** (rounded or square), **Text size** (normal or large).

Text switches between light and dark automatically so it stays readable. Click **Done editing** when you're finished. The look is saved on that TV, so every computer and phone sees it; each TV can have its own. **Reset to the original look** goes back to the defaults (yellow title bars).

## Two TVs: copying announcements

You only upload to **one** TV (the Connections Room TV). On the other TV's control page, under **This TV**:

1. Set the **Name** (for example "Lobby TV") and, for an announcements-only TV, set **Livestream switching** to **Off**. Click **Save**.
2. Under **Copy announcements from another TV**, enter the address of the TV you upload to (for example `192.168.1.154`) and that TV's PIN. Click **Start copying**.

Every minute, the second TV copies new announcements and special content, removes anything you deleted, and follows the order and loop settings. Its own page shows what it copied and when. If you change the PIN on the main TV, the second TV asks for the new PIN.

Give **both** TVs reserved addresses in the router, so they can always find each other.

## Countdown and special signage

Under **Countdown & special signage** on the main TV, upload your countdown video and any signage graphics. They never play in the normal loop. For each item, choose:

- **Play once:** for example, the countdown. Each TV goes back to normal when it ends. A TV with livestream switching on then picks up the stream as soon as it starts.
- **Stay on screen:** for example, sale signage. It stays until you click **Back to announcements** or send the "back" cue.

There are three ways to put an item on screen:

- **Show now**, on the control page. This is the discreet way from a phone, since nothing appears on the TV except the switch itself.
- **ProPresenter (Rosstalk):** add a Rosstalk device pointing at the TV's address on port **7788**, and type the command you send (for example `CC 1:5`) into the item's **Rosstalk command** box. To trigger both TVs, add one Rosstalk device per TV.
- **Companion (web link):** add a **Generic HTTP** connection, and have the button send a GET request to the item's **Web link**. Copy the link from the control page; it contains a secret key.

**Recent cues** on the control page lists every Rosstalk message and web link the TV received, exactly as it arrived. That's the quickest way to check what ProPresenter is sending. If the same cue arrives twice within 10 seconds (for example from ProPresenter and from Companion), the second one is ignored.

---

## Troubleshooting

| Problem | Fix |
|---|---|
| The TV shows the Amazon home screen after turning on | Run `bash setup-tv.sh <TV IP>` again from the Mac; it re-grants the permission. Also check the warning at the top of the control page. |
| The stream shows an error or black screen inside Church TV | On the control page, under **Settings → Play the livestream**, choose **In the YouTube app**. |
| The control page won't load | Check the TV is on and on the network, and that the IP hasn't changed (Settings → My Fire TV → About → Network). |
| The TV didn't switch to the stream | Make sure the stream is **public** (not unlisted). Click **Check for livestream now**. |
| Forgot the PIN | From the Mac, in the folder where you ran the setup script: `bash reset-pin.sh <TV IP>` (download it first with `curl -fsSL -o reset-pin.sh https://raw.githubusercontent.com/frichev/church-tv/main/tools/reset-pin.sh`). ADB Debugging must be on. Your announcements and settings are kept; the next visit asks for a new PIN. |
| Undo the de-bloat | `bash undo-debloat.sh <TV IP>` turns everything back on. A factory reset also restores the TV. |

## Updating the app

**Both TVs at once, from the Mac (recommended).** Once, open Terminal on the Mac and run:

```bash
curl -fsSL https://raw.githubusercontent.com/frichev/church-tv/main/tools/install-mac-updater.sh | bash
```

That puts an **Update Church TVs** icon on the Desktop (drag it into the Dock if you like). Whenever there's a new version, **double-click it**. A Terminal window opens and updates every TV; press any key to close it when it's done. The icon always fetches the newest update script first, so it never needs to be reinstalled.

It downloads the newest app and installs it on the Connections Room TV (192.168.1.154) and the Lobby TV (192.168.1.129), then brings Church TV back on screen and reports each TV's old and new version. Announcements, settings, PINs and colors are kept. To update just one TV from Terminal, run `bash ~/church-tv/update-tvs.sh 192.168.1.129`.

Each TV needs **ADB Debugging** turned on (Settings → My Fire TV → Developer Options). The first time the Mac connects to a TV, the TV asks **"Allow USB debugging?"**: tick **Always allow from this computer** and choose **OK**. After that, updates never need anyone at the TVs.

**Or, on each TV:** Downloader with the same link as the first install. Your announcements and settings are kept either way.
