<p align="center"><img src="../branding/spyral-logo.svg" width="88" alt="Spyral logo"></p>

<h1 align="center">Spyral</h1>

<p align="center">
  <a href="../README.md">Español</a> ·
  <b>English</b>
</p>

<p align="center"><b>Turn your Spotify playlists into radio stations on your desktop.</b><br>
Hold a key, pick a station, let go. No skipping, no choosing the next song.<br>
For Windows 10 and 11. Free and open source.</p>

<p align="center">
  <a href="https://github.com/Carloz1010/spyral/releases"><b>Download</b></a> ·
  <a href="#quick-start"><b>Quick start</b></a> ·
  <a href="#how-to-use-it"><b>How to use it</b></a>
</p>

<p align="center">
  <a href="https://github.com/Carloz1010/spyral/releases"><img src="https://img.shields.io/github/v/release/Carloz1010/spyral?include_prereleases&label=release&color=FF3B5C" alt="Latest release"></a>
  <img src="https://img.shields.io/badge/Windows-10%20%C2%B7%2011-3A3A44" alt="Windows 10 and 11">
  <img src="https://img.shields.io/badge/Tauri%202-Rust%20%2B%20React-3A3A44" alt="Tauri 2, Rust and React">
  <a href="../LICENSE"><img src="https://img.shields.io/badge/license-MIT-FF3B5C" alt="MIT license"></a>
</p>

<p align="center"><img src="demo.gif" width="900" alt="Moving through the stations in the Spyral strip: the covers slide and each station starts playing"><br>
<sub>Hold Tab and the station strip appears at the top of the screen, over whatever you are doing.</sub></p>

I made Spyral to discover music again without having to look for it. Each **station** is a Spotify playlist that keeps
moving on its own, like a real radio, even while you are not listening: tune in and you land in the middle of whatever
is on.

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

### 2. Add Soloist and your key

Open Spyral from its icon next to the clock. An assistant takes you through three steps:

1. **Abrir la descarga** opens Spotify's official page. Download the Windows (x86_64) archive.
2. **Abrir la carpeta** creates and opens the `Soloist` folder in your user folder. Unzip everything there.
3. **Abrir mi panel** opens your Spotify dashboard. Create the Soloist key, paste it into Spyral and press **Guardar**.

Then press **Comprobar** to check it.

### 3. Connect your Spotify account

Open Spotify on the same computer, press the devices icon and choose **Spyral**. That's it: hold Tab.

<details>
<summary><b>Updating, uninstalling and expired Soloist versions</b></summary>

- **Update:** install the new version over the old one. Your settings and stations stay.
- **Uninstall:** *Windows Settings → Apps → Spyral*. Your data stays in `%APPDATA%\com.spyral.app`; delete that folder
  if you don't want it. The Soloist key stays in Windows Credential Manager until you remove it there.
- **Soloist expires:** each Soloist build stops working 90 days after it was made. When that happens the assistant
  comes back: download the new one and replace the files in the `Soloist` folder.

</details>

<details>
<summary><b>Turning on Liked Songs (optional)</b></summary>

Saving songs with Q needs your own app in the Spotify developer dashboard:

1. In Spyral open **Configuración → Me gusta** and follow the steps there. Create an app with the redirect URI
   `http://127.0.0.1:8000/callback` and the **Web API**.
2. Copy its **Client ID** (the client secret is not needed), paste it into Spyral and press **Conectar**.
3. Accept in the browser. The permission lasts 180 days.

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

## Privacy

Spyral has no accounts, analytics or telemetry, and no server of its own.

| | |
|---|---|
| **On your computer** | Settings, stations, and the names and songs of your playlists, in `%APPDATA%\com.spyral.app`; temporary window files in `%LOCALAPPDATA%\com.spyral.app`. Soloist keeps your session in its own folder |
| **In Windows Credential Manager** | Your Soloist key and, if you turned it on, the Liked Songs permission. Never in a file |
| **On the internet** | Only Spotify: Soloist plays the music, and Spyral asks Spotify for covers, whether there is a connection and, if you turned it on, Liked Songs |
| **Keyboard** | Spyral reacts only to its own keys. It never stores or logs what you type |

To disconnect Liked Songs, use **Configuración → Me gusta → Desconectar**, or remove the access in your
[Spotify account](https://www.spotify.com/account/apps/). The installer shows the full
[user agreement and privacy policy](../src-tauri/terms.txt) (in Spanish) before installing.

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
