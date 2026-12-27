#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]

mod autostart;
mod clock;
mod config;
mod hook;
mod installer;
mod keys;
mod library;
mod login;
mod old_data;
mod radio;
mod selector;
mod settings;
mod single;
mod soloist;
mod tray;
mod volume;

use radio::{Order, Radio, Snapshot, Status};
use soloist::Failure;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex};

use serde::Serialize;
use settings::{Saved, Settings};
use tauri::path::BaseDirectory;
use tauri::{Emitter, Manager, RunEvent, State, WindowEvent};

#[tauri::command]
fn radio_state(radio: State<'_, Radio>) -> Snapshot {
    radio.snapshot()
}

#[tauri::command]
fn tune(station: usize, radio: State<'_, Radio>) {
    radio.order(Order::Tune(station));
}

/// The volume chosen in the main window, from 0 to 100.
#[tauri::command]
fn set_volume(volume: u8, radio: State<'_, Radio>) {
    radio.order(Order::SetVolume(volume.min(100)));
}

/// What a station is playing right now, to show it without tuning it.
#[tauri::command]
fn on_air(station: usize, radio: State<'_, Radio>) -> Option<clock::Track> {
    radio.on_air(station)
}

/// How far a station is into its song, for the progress bar.
#[tauri::command]
fn position(station: usize, radio: State<'_, Radio>) -> Option<u64> {
    radio.position(station)
}

#[tauri::command]
fn turn_off(radio: State<'_, Radio>) {
    radio.order(Order::TurnOff);
}

#[tauri::command]
fn refresh(radio: State<'_, Radio>) {
    radio.order(Order::Refresh);
}

#[tauri::command]
fn retry(radio: State<'_, Radio>) {
    radio.order(Order::Retry);
}

/// The Soloist ZIP the person downloaded, for the setup assistant. It only looks for that name,
/// and never while the window is closed: the page itself does not know that it is hidden.
#[tauri::command(async)]
fn soloist_download(window: tauri::WebviewWindow) -> Option<String> {
    if !window.is_visible().unwrap_or(false) {
        return None;
    }
    soloist::download(&window.path().download_dir().ok()?)
}

#[tauri::command(async)]
fn install_soloist(app: tauri::AppHandle) -> installer::Outcome {
    app.path()
        .download_dir()
        .map_or(installer::Outcome::Broken, |downloads| {
            soloist::install(&downloads)
        })
}

/// The key goes straight to Windows Credential Manager. It is never written anywhere else.
#[tauri::command]
fn save_soloist_key(key: String) -> Result<(), String> {
    soloist::save_key(&key)
}

/// Saves the key from the clipboard, so it never reaches the page.
#[tauri::command(async)]
fn paste_soloist_key() -> Result<(), String> {
    soloist::paste_key()
}

/// Opens the Spotify app, where the person picks Spyral as the device.
#[tauri::command]
fn open_spotify() -> Result<(), String> {
    // If Spotify is not installed, Windows itself tells the person.
    std::process::Command::new("explorer.exe")
        .arg("spotify:")
        .spawn()
        .map(|_| ())
        .map_err(|e| e.to_string())
}

#[tauri::command]
fn open_soloist_folder() -> Result<(), String> {
    soloist::open_folder()
}

/// Spotify's design rules ask for a link to the song in the Spotify app.
#[tauri::command]
fn open_in_spotify(radio: State<'_, Radio>) {
    let Some(track) = radio.snapshot().track else {
        return;
    };
    if track.uri.starts_with("spotify:") {
        // If Spotify is not installed, Windows itself tells the person.
        let _ = std::process::Command::new("explorer.exe")
            .arg(track.uri)
            .spawn();
    }
}

/// Everything the settings view shows.
#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct SettingsView {
    key: String,
    volume_step: u8,
    volume_steps: [u8; 3],
    autostart: bool,
    device_name: &'static str,
    /// The app the person created in Spotify's dashboard, for Liked Songs.
    client_id: String,
    live_tuning: bool,
    version: String,
}

#[tauri::command]
fn get_settings(app: tauri::AppHandle, saved: State<'_, Saved>) -> Result<SettingsView, String> {
    let settings = saved
        .settings
        .lock()
        .map_err(|_| "settings unavailable".to_owned())?;
    Ok(SettingsView {
        key: settings.key.clone(),
        volume_step: settings.volume_step,
        volume_steps: settings::VOLUME_STEPS,
        autostart: autostart::is_on(),
        device_name: soloist::DEVICE_NAME,
        client_id: settings.client_id.clone(),
        live_tuning: settings.live_tuning,
        version: app.package_info().version.to_string(),
    })
}

/// Only "Tab" and "F1" to "F12" are accepted. It works at once, without restarting.
#[tauri::command]
fn set_selector_key(key: String, saved: State<'_, Saved>) -> Result<(), String> {
    let code = config::key_code(&key).ok_or("not a selector key")?;
    saved.change(|settings| settings.key = key)?;
    hook::set_key(code);
    Ok(())
}

/// Spotify's client IDs are 32 letters and numbers. Changing it forgets the old permission.
#[tauri::command]
fn set_client_id(client_id: String, saved: State<'_, Saved>) -> Result<(), String> {
    let client_id = client_id.trim().to_owned();
    if !client_id.is_empty()
        && (client_id.len() != 32 || !client_id.chars().all(|c| c.is_ascii_alphanumeric()))
    {
        return Err("not a client id".into());
    }
    saved.change(|settings| settings.client_id = client_id)?;
    login::forget_spotify_token()
}

#[tauri::command]
fn set_live_tuning(on: bool, saved: State<'_, Saved>) -> Result<(), String> {
    saved.change(|settings| settings.live_tuning = on)
}

#[tauri::command]
fn set_volume_step(step: u8, saved: State<'_, Saved>) -> Result<(), String> {
    if !settings::VOLUME_STEPS.contains(&step) {
        return Err("not a volume step".into());
    }
    saved.change(|settings| settings.volume_step = step)
}

#[tauri::command]
fn set_autostart(on: bool, tray: State<'_, Arc<tray::Tray>>) -> Result<(), String> {
    let result = autostart::set(on).map_err(|reason| reason.to_string());
    tray.set_autostart(autostart::is_on());
    result
}

/// The stations of `stations.json`, to go back to them.
struct OriginalStations(Vec<config::StationConfig>);

/// Whether the person changed the stations.
#[tauri::command]
fn stations_are_own(saved: State<'_, Saved>) -> bool {
    config::load_own(saved.folder.as_deref()).is_some()
}

/// Saves the person's stations and starts the radio again with them. Async, so the window
/// does not freeze while the radio closes Soloist.
#[tauri::command]
async fn save_stations(
    stations: Vec<config::StationConfig>,
    saved: State<'_, Saved>,
    radio: State<'_, Radio>,
) -> Result<(), String> {
    config::save_own(saved.folder.as_deref(), &stations)?;
    radio.restart(stations);
    Ok(())
}

#[tauri::command]
async fn reset_stations(
    saved: State<'_, Saved>,
    radio: State<'_, Radio>,
    original: State<'_, OriginalStations>,
) -> Result<(), String> {
    config::forget_own(saved.folder.as_deref())?;
    radio.restart(original.0.clone());
    Ok(())
}

/// Starts (or cancels) using another Spotify account.
#[tauri::command]
fn pair_account(start: bool, radio: State<'_, Radio>) {
    radio.pair(start);
}

fn main() -> Result<(), tauri::Error> {
    let Some(instance) = single::Instance::claim(&std::env::temp_dir())? else {
        return Ok(());
    };
    let app = tauri::Builder::default()
        .setup(|app| {
            // Opening Spyral again shows the window of the one already running.
            let handle = app.handle().clone();
            instance.on_reopened(move || tray::show_window(&handle));
            let path = app
                .path()
                .resolve("stations.json", BaseDirectory::Resource)?;
            let mut config = config::load(&path)
                .map_err(|reason| eprintln!("stations.json: {reason}"))
                .ok();
            let handle = app.handle().clone();
            let folder = app.path().app_config_dir().ok();
            let original = config.as_ref().map(|c| c.stations.clone());
            app.manage(OriginalStations(original.unwrap_or_default()));
            // The person's own stations, if they changed them.
            if let (Some(config), Some(own)) = (&mut config, config::load_own(folder.as_deref())) {
                config.stations = own;
            }
            let settings = Settings::load(
                folder.as_deref(),
                config.as_ref().map_or("Tab", |c| c.key.as_str()),
            );
            // Without a valid stations.json there is no radio to open.
            let key = config
                .as_ref()
                .and_then(|_| config::key_code(&settings.key));
            if let Some(folder) = &folder {
                if let Err(reason) = old_data::bring(folder) {
                    eprintln!("old data: {reason}");
                }
                if let Err(reason) = autostart::prepare(folder) {
                    eprintln!("autostart: {reason}");
                }
            }
            app.manage(login::Login::default());
            app.manage(Saved {
                settings: Mutex::new(settings),
                folder: folder.clone(),
            });
            let tray = Arc::new(tray::create(app.handle())?);
            app.manage(Arc::clone(&tray));
            // When Windows opens it, the music waits until the person turns the radio on.
            let play_last = !autostart::opened_by_windows();
            // Someone new would not find the icon by themselves: if the person opened Spyral and
            // something is missing, the assistant shows up. Only once, until the radio settles.
            let settling = AtomicBool::new(play_last);
            app.manage(Radio::start(config, folder, play_last, move |snapshot| {
                let is_settled = snapshot.failure.is_some() || snapshot.status != Status::Preparing;
                if is_settled
                    && settling.swap(false, Ordering::Relaxed)
                    && snapshot.failure.is_some_and(Failure::needs_setup)
                {
                    tray::show_window(&handle);
                }
                // Only fails while the window is closing.
                let _ = handle.emit("radio-state", snapshot);
                tray.update(snapshot);
            }));
            selector::create_window(app.handle())?;
            if let Some(key) = key {
                hook::start(key, selector::start(app.handle().clone()));
            }
            Ok(())
        })
        .invoke_handler(tauri::generate_handler![
            radio_state,
            tune,
            set_volume,
            on_air,
            position,
            turn_off,
            refresh,
            retry,
            open_in_spotify,
            get_settings,
            set_selector_key,
            set_volume_step,
            set_live_tuning,
            set_autostart,
            pair_account,
            set_client_id,
            soloist_download,
            install_soloist,
            save_soloist_key,
            paste_soloist_key,
            open_spotify,
            open_soloist_folder,
            stations_are_own,
            save_stations,
            reset_stations,
            login::login_port,
            login::login_wait,
            login::open_spotify_page,
            login::spotify_token,
            login::save_spotify_token,
            login::forget_spotify_token
        ])
        .build(tauri::generate_context!())?;
    app.run(|app, event| match event {
        // Closing the window only hides it: Spyral goes on next to the clock until "Salir".
        RunEvent::WindowEvent {
            label,
            event: WindowEvent::CloseRequested { api, .. },
            ..
        } => {
            api.prevent_close();
            if let Some(window) = app.get_webview_window(&label) {
                let _ = window.hide();
            }
        }
        RunEvent::Exit => app.state::<Radio>().close(),
        _ => {}
    });
    Ok(())
}
