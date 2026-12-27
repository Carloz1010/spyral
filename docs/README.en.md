<p align="center"><img src="../branding/spyral-logo.svg" width="88" alt="Spyral logo"></p>

<h1 align="center">Spyral</h1>

<p align="center">
  <a href="../README.md">Español</a> ·
  <b>English</b>
</p>

<p align="center"><b>Your Spotify playlists, like a real radio.</b><br>
Every station keeps playing even when you are not listening: tune in and you land on the song and the second it has reached.<br>
For Windows and Android. Free and open source.</p>

<p align="center">
  <a href="https://github.com/Carloz1010/spyral/releases"><b>Download</b></a> ·
  <a href="#quick-start"><b>Quick start</b></a> ·
  <a href="#how-to-use-it"><b>How to use it</b></a> ·
  <a href="#spyral-on-android"><b>Android</b></a>
</p>

<p align="center">
  <a href="https://github.com/Carloz1010/spyral/releases"><img src="https://img.shields.io/github/v/release/Carloz1010/spyral?include_prereleases&label=release&color=FF3B5C" alt="Latest release"></a>
  <img src="https://img.shields.io/badge/Windows-10%20%C2%B7%2011-3A3A44" alt="Windows 10 and 11">
  <img src="https://img.shields.io/badge/Android-8%2B-3A3A44" alt="Android 8 or newer">
  <img src="https://img.shields.io/badge/Tauri%202-Rust%20%2B%20React-3A3A44" alt="Tauri 2, Rust and React">
  <a href="../LICENSE"><img src="https://img.shields.io/badge/license-MIT-FF3B5C" alt="MIT license"></a>
</p>

<p align="center"><img src="demo.gif" width="900" alt="Moving through the stations in the Spyral strip: the covers slide and each station starts playing"><br>
<sub>Hold Tab and the station strip appears at the top of the screen, over whatever you are doing.</sub></p>

Spyral is a special player that uses Spotify so you can listen to your playlists as **radio stations**. Every station
keeps playing even when you are not listening: tune in and you land on the song and the second it has reached, and you
cannot skip or pick the next one. That way you discover music by chance again, outside what the algorithm always
recommends.

It comes with **11 official Spotify playlists**, from reggaeton and salsa to rock and electronic, so you can find new
songs from day one. They are only a starting point: swap them for your own and make the radio yours with the
[station editor](#changing-the-stations).

> **Beta.** I use it every day, but it can still change. The app and its installer are **only in Spanish** for now.
>
> Spyral is a personal, non-commercial project. It is not made, endorsed or supported by Spotify.

## What you can do

| Feature | What it does |
|---|---|
| **Station strip** | Hold Tab, move with ← →, and stations play as you stop on them. It never takes the focus from your app |
| **Always moving** | Stations advance even when the radio is off, so you never come back to the same spot |
| **Your own stations** | Paste a playlist link to add one; replace, remove and reorder them (up to 40) |
| **What's on now** | Point at a station to see its current song without leaving yours |
| **Like a song** | Press Q in the strip to save the current song to your Liked Songs (optional) |
| **Out of the way** | Lives next to the clock, opens with Windows if you want, and fades between stations |

There is no pause and no skip, on purpose: you change the station or turn the radio off.

| Main window | Station editor |
|---|---|
| ![Main window with the current song and a grid of stations](window.png) | ![Editor to add, replace, remove and reorder stations](stations.png) |

## What you need

Read this first: Spyral takes a few more steps than a normal app, because everyone uses **their own** Spotify access.

- **Windows 10 or 11** (x64).
- **Spotify Premium.** Soloist does not work with free accounts.
- **[Spotify Soloist](https://developer.spotify.com/documentation/soloist)**, Spotify's official player for
  developers. Spyral uses it to play the music. It is not included, because it may not be redistributed.
- **Your own Soloist key**, from the Spotify developer dashboard. It is personal: do not share it.

## Quick start

### 1. Install Spyral

Download the `x64-setup.exe` file from [Releases](https://github.com/Carloz1010/spyral/releases) and open it. It installs
only for your user and does not ask for administrator rights.

> **Windows will probably warn you** ("Windows protected your PC"). The installer is not digitally signed, so this is
> expected. Choose **More info → Run anyway**, and only for the installer downloaded from this repository.

### 2. Follow the assistant

Open Spyral: the first time, an assistant (in Spanish) guides you, one thing per screen.

1. **Descarga Soloist** opens Spotify's official page: download the Windows x86_64 archive and leave it in Downloads.
   Spyral finds it, checks that Spotify signed it and installs it by itself.
2. **Crea tu clave** opens your Spotify dashboard: generate the Soloist key, copy it and press **Pegar** (Paste) in
   Spyral.
3. **Conecta tu Spotify**: open Spotify on the computer or on a phone on the same Wi-Fi, press the devices icon and
   choose **Spyral**.

The first station then starts playing. Hold Tab to change it.

<details>
<summary><b>Updating, uninstalling and expired Soloist versions</b></summary>

- **Update:** install the new version over the old one. Your settings and stations stay.
- **Uninstall:** *Windows Settings → Apps → Spyral*. Your data stays in `%APPDATA%\com.spyral.app`; delete that folder
  if you don't want it. The Soloist key stays in Windows Credential Manager until you remove it there.
- **Soloist expires:** each Soloist build stops working 90 days after it was made. When that happens the assistant
  comes back: download the new one and Spyral replaces it. Your key and your account stay.

</details>

<details>
<summary><b>Turning on Liked Songs (optional)</b></summary>

Saving songs with Q needs your own app in the [Spotify developer dashboard](https://developer.spotify.com/dashboard).
It is free and done once; the same steps are in **Configuración → Me gusta**.

1. Open the dashboard and log in with your Spotify account.
2. Press «Create app». Type Spyral in «App name» and anything in «App description».
3. In «Redirect URIs» type `http://127.0.0.1:8000/callback` and press «Add».
4. Tick «I understand and agree…» and press «Save». Your app's page opens.
5. At the top, under «Client ID», copy the 32-character code (the «Client secret» is not needed), paste it into Spyral
   and press **Conectar**. Accept in the browser: the permission lasts 180 days.

Already made the app on your phone? Use the same one: on its page press «Edit», add the address from step 3 under
«Redirect URIs» with «Add», and press «Save».

</details>

## How to use it

Hold **Tab** for a second to open the strip. A short Tab, Alt+Tab, Ctrl+Tab and Win+Tab keep working as always.

| While holding Tab | |
|---|---|
| <kbd>←</kbd> <kbd>→</kbd> | Change station |
| <kbd>↑</kbd> <kbd>↓</kbd> | Volume |
| <kbd>A</kbd> | Turn the radio off |
| <kbd>R</kbd> | Read the playlists again (the music stops for a few seconds) |
| <kbd>Q</kbd> | Save the song to Liked Songs |

In **Configuración** you can change the key (Tab or F1–F12), the volume step, whether stations play as you go
through them and whether Spyral opens with Windows.

The strip shows over games in borderless mode, but not in exclusive full screen: that is a Windows limit.

### Changing the stations

Press **Editar**, next to "Estaciones". In Spotify use **Share → Copy link to playlist** on any playlist and paste it
under "Agregar estación". When you press **Guardar cambios** the radio restarts for a few seconds. Only public playlists
show their cover. **Volver a las originales** brings back the 11 original stations.

## Spyral on Android

There is also a phone version (**beta**, in Spanish). Instead of a key it has a **thin red bar** on the edge of the
screen: drag it and a menu with your station covers appears, over any app.

| The radio | The side bar | The guide |
|---|---|---|
| <img src="android-radio.png" width="260" alt="Spyral's screen: the current song and the stations"> | <img src="android-bar.png" width="260" alt="The side bar's menu with the station covers"> | <img src="android-guide.png" width="260" alt="Welcome screen with the steps to make the Spotify app"> |

### What you need

- A phone with **Android 8 or newer**.
- **The Spotify app** with your **Premium** account: the music comes from it. Soloist is not used on the phone.
- **Your own app in the Spotify dashboard** (free, done once). If you already made one for Liked Songs on the computer,
  use the same one.

### 1. Install Spyral

From [Releases](https://github.com/Carloz1010/spyral/releases), download the `Spyral-android-….apk` file on your phone
and open it. Android asks you to allow installing apps from that source (the browser or Files): allow it just for this.
When Spyral opens it shows the user agreement and privacy policy; nothing connects to Spotify before you tap **Acepto**.

### 2. Make your Spotify app

Spyral's welcome screen walks you through these same steps, with buttons to copy each value. The dashboard is easier on
a computer: **Enviar los datos** sends you the values (WhatsApp, email…) to have them at hand.

1. Open the [Spotify developer dashboard](https://developer.spotify.com/dashboard) and log in with your Spotify account.
2. Press «Create app». Type Spyral in «App name» and something like «My radio» in «App description». «Website» can stay
   empty.
3. In «Redirect URIs» paste `spyral://callback` and press «Add».
4. Tick «I understand and agree…» and press «Save». Your app's page opens.
5. Next to «App details» press «Edit» and scroll to «Android packages». Paste `com.spyral.app` in «Package name» and the
   **fingerprint** Spyral shows you in «Package SHA1 fingerprint». Press «Add», then «Save» at the bottom of the page.
6. At the top, under «Client ID», copy the 32-character code and paste it into Spyral.

Already have an app (for example, the Liked Songs one on the computer)? Open it, press «Edit» and do only steps 3 and 5.

### 3. Finish the welcome

Tap **Dar permiso a Spotify** and accept on Spotify's screen. After that it rarely comes back: only briefly when
Spyral needs the lengths of new songs. Then allow **Display over
other apps** (that is the side bar; Android shows its own notice about it). On Xiaomi phones set Spyral's battery to **No restrictions** so
the radio keeps playing with the screen off.

### How to use it

- **The red bar:** drag it inwards (or tap it) to open the menu. Swipe the covers; the station you leave in the center
  plays after a moment. **Apagar** (off), **Actualizar** (refresh) and the Liked Songs heart are there too.
- Drag the bar along the edge to move it up or down, and switch it to the left edge in **Configuración**.
- **To remove the bar**, drag it down and drop it on the **X**. The music goes on, and the bar returns when you open
  Spyral.
- **Spyral's screen** shows what is playing and all your stations. Hold a finger on one to see what it is playing
  without switching. **Editar** works like on the computer: paste a playlist link to add it.

Keep in mind:

- **Closing Spotify stops the music** (for example, swiping it away from recents), because the sound comes from Spotify.
  Spyral notices and tunes in again within seconds. To avoid it, lock Spotify in recents (on Xiaomi: long-press its card
  and tap the lock).
- **Closing Spyral's screen does not turn the radio off:** the bar stays. To stop it completely tap
  **Salir** (exit) in the bar's menu.
- **Updating:** install the new `.apk` over the old one; your settings and stations are kept. If you installed a test
  copy built from the source, uninstall it first (it is signed with another key). **Uninstalling** deletes everything
  Spyral saved on the phone.
- Private playlists play, but without their Spotify cover and name: those can only be read for public playlists.

## Privacy

Spyral has no accounts, analytics or telemetry, and no server of its own. In both apps, **Configuración → Tus datos**
shows the same as this section.

**What Spyral never takes:** your password or email (you log in to Spotify, not to Spyral); what you type or do in other
apps (on the computer it only reacts to its own keys; on the phone, only to touches on its bar); your files, photos,
contacts, location, other playlists or history. Nothing goes to the author or to third parties: Spyral only talks to
Spotify.

| | |
|---|---|
| **On your computer** | Settings, stations, and the names and songs of your playlists, in `%APPDATA%\com.spyral.app`; temporary window files in `%LOCALAPPDATA%\com.spyral.app`. Soloist keeps your session in its own folder |
| **In Windows Credential Manager** | Your Soloist key and, if you turned it on, the Liked Songs permission. Never in a file |
| **On the internet** | Only Spotify: Soloist plays the music, and Spyral asks Spotify for covers, whether there is a connection and, if you turned it on, Liked Songs |
| **Keyboard** | Spyral reacts only to its own keys. It never stores or logs what you type |
| **On your phone** | Settings, your Client ID, stations, songs and covers in Spyral's private folder, kept out of Android backups. The Spotify permission lasts an hour and lives only in memory. Liked Songs is always connected: Spyral asks whether each song is there and saves the current one when you tap the heart |

To disconnect Liked Songs, use **Configuración → Me gusta → Desconectar**, or remove the access in your
[Spotify account](https://www.spotify.com/account/apps/). The installer shows the full
[user agreement and privacy policy](../src-tauri/terms.txt) (in Spanish) before installing; on Android it appears the
first time you open Spyral.

## Version history

[Releases](https://github.com/Carloz1010/spyral/releases) only keeps the latest Windows version and the latest Android
one. This is what each version brought.

<details open>
<summary><b>Windows</b></summary>

**0.3.0-beta** · December 27, 2026

- Shorter first steps: a new assistant that opens by itself, one thing per screen.
- Spyral finds Soloist in Downloads, checks that Spotify signed it and installs it, also when it expires.
- The key is pasted with one button, and the first station starts playing at the end.
- While a song plays, all the stations fit in the window without scrolling.
- If a playlist does not answer the first time it is read, Spyral asks for it again.

**0.2.1-beta** · December 21, 2026

- Settings shows **your data**: what Spyral uses and what it never takes.
- Liked Songs steps updated for Spotify's current dashboard, and how to reuse the app you made on the phone.
- User agreement and privacy policy updated to cover the phone too.
- Spyral's buttons only open known Spotify pages.

**0.2.0-beta** · December 14, 2026

- Stations play as you move through them, without letting go of Tab.
- Your own stations: add, replace, remove and reorder playlists.
- New window, with a large cover, song progress, volume and a power-on button.
- See what each station is playing by pointing at it, without leaving yours.
- Assistant to install Soloist and save your key.
- The Liked Songs heart is always visible.
- Clearer notice when Spotify asks to wait.
- User agreement and privacy policy when installing.

**0.1.0-beta** · December 13, 2026

- First version: the strip that opens with Tab, 11 stations that move on their own, and Liked Songs with Q.

</details>

<details open>
<summary><b>Android</b></summary>

**0.1.1-beta** · December 27, 2026

- Fewer notifications: Spyral no longer asks for permission to show its own.
- Drag the bar to an X to remove it; the music goes on.
- "Salir" (Quit) in the bar's menu.
- Fixed: Spyral could say the radio was off while music played if Spotify was slow to wake up.

**0.1.0-beta** · December 21, 2026

- First version: edge bar with the covers, a now-playing screen, station editor, Liked Songs and a step-by-step
  welcome.

</details>

## Development

Spyral is built with [Tauri 2](https://v2.tauri.app): Rust for the keyboard, Soloist and the radio, and React with
TypeScript for the interface. You need [Node.js](https://nodejs.org) LTS, [Rust](https://rustup.rs) and the
[Tauri prerequisites](https://v2.tauri.app/start/prerequisites/).

```powershell
npm install
npx tauri dev     # run it
npx tauri build   # create the installer in src-tauri\target\release\bundle\nsis
```

Before proposing a change, these must pass:

```powershell
npm run build
cd src-tauri
cargo test
cargo clippy -- -D warnings
```

Found a problem or have an idea? [Open an issue](https://github.com/Carloz1010/spyral/issues). Please never paste
your Soloist key there.

## License

The code is under the [MIT license](../LICENSE). It does not cover:

- **Spotify's name, logo, covers and Soloist**, which belong to Spotify and their owners. Using Spyral also means
  following [Spotify's terms](https://developer.spotify.com/terms).
- **The [Barlow](https://github.com/jpt/barlow) font**, under the [SIL Open Font License 1.1](../src/assets/fonts/OFL.txt).
