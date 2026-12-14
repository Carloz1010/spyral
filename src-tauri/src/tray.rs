//! The icon next to the clock and its menu: Spyral lives there instead of in an open window.

use crate::autostart;
use crate::radio::{Order, Radio, Snapshot, Status};
use std::sync::Mutex;
use tauri::menu::{CheckMenuItem, Menu, MenuEvent, MenuItem, PredefinedMenuItem};
use tauri::tray::{MouseButton, MouseButtonState, TrayIcon, TrayIconBuilder, TrayIconEvent};
use tauri::{AppHandle, Emitter, Manager, Wry};

const OPEN: &str = "open";
const SETTINGS: &str = "settings";
const POWER: &str = "power";
const REFRESH: &str = "refresh";
const AUTOSTART: &str = "autostart";
const QUIT: &str = "quit";

pub struct Tray {
    icon: TrayIcon<Wry>,
    power: MenuItem<Wry>,
    refresh: MenuItem<Wry>,
    autostart: CheckMenuItem<Wry>,
    /// What is shown now, so the menu is only touched when something changes.
    shown: Mutex<Option<Shown>>,
}

#[derive(PartialEq)]
struct Shown {
    tooltip: String,
    is_on: bool,
    can_power: bool,
    can_refresh: bool,
}

pub fn create(app: &AppHandle) -> tauri::Result<Tray> {
    // Shown, not clickable: which version this is.
    let version = app.package_info().version.to_string();
    let about = MenuItem::new(app, format!("Spyral Beta · {version}"), false, None::<&str>)?;
    let open = MenuItem::with_id(app, OPEN, "Abrir Spyral", true, None::<&str>)?;
    let settings = MenuItem::with_id(app, SETTINGS, "Configuración…", true, None::<&str>)?;
    let power = MenuItem::with_id(app, POWER, "Encender radio", false, None::<&str>)?;
    let refresh = MenuItem::with_id(app, REFRESH, "Actualizar playlists", false, None::<&str>)?;
    let autostart = CheckMenuItem::with_id(
        app,
        AUTOSTART,
        "Abrir al iniciar Windows",
        true,
        autostart::is_on(),
        None::<&str>,
    )?;
    let quit = MenuItem::with_id(app, QUIT, "Salir", true, None::<&str>)?;
    let line = || PredefinedMenuItem::separator(app);
    let menu = Menu::with_items(
        app,
        &[
            &about,
            &line()?,
            &open,
            &line()?,
            &power,
            &refresh,
            &line()?,
            &settings,
            &autostart,
            &line()?,
            &quit,
        ],
    )?;
    let mut builder = TrayIconBuilder::with_id("spyral")
        .tooltip("Spyral Beta")
        .menu(&menu)
        .show_menu_on_left_click(false)
        .on_menu_event({
            let autostart = autostart.clone();
            move |app, event| on_menu(app, &event, &autostart)
        })
        .on_tray_icon_event(|icon, event| {
            if let TrayIconEvent::Click {
                button: MouseButton::Left,
                button_state: MouseButtonState::Up,
                ..
            } = event
            {
                show_window(icon.app_handle());
            }
        });
    if let Some(picture) = app.default_window_icon() {
        builder = builder.icon(picture.clone());
    }
    Ok(Tray {
        icon: builder.build(app)?,
        power,
        refresh,
        autostart,
        shown: Mutex::new(None),
    })
}

fn on_menu(app: &AppHandle, event: &MenuEvent, autostart: &CheckMenuItem<Wry>) {
    let radio = app.state::<Radio>();
    match event.id().as_ref() {
        OPEN => show_window(app),
        SETTINGS => show_settings(app),
        POWER => {
            let snapshot = radio.snapshot();
            if matches!(snapshot.status, Status::On | Status::Tuning) {
                radio.order(Order::TurnOff);
            } else {
                let first = snapshot.stations.iter().position(|s| s.available);
                if let Some(station) = snapshot.last.or(first) {
                    radio.order(Order::Tune(station));
                }
            }
        }
        REFRESH => radio.order(Order::Refresh),
        AUTOSTART => {
            // The check mark already changed with the click; it is put back if Windows refuses.
            let wanted = autostart.is_checked().unwrap_or(false);
            if let Err(reason) = autostart::set(wanted) {
                eprintln!("autostart: {reason}");
                let _ = autostart.set_checked(autostart::is_on());
            }
            // The settings view shows the same choice.
            let _ = app.emit("settings-changed", ());
        }
        QUIT => {
            radio.close();
            app.cleanup_before_exit();
            std::process::exit(0);
        }
        _ => {}
    }
}

/// Opens the main window in front, as the person asked for it, showing the radio.
pub fn show_window(app: &AppHandle) {
    show_main(app, "radio");
}

/// Opens the main window in front, showing the settings.
pub fn show_settings(app: &AppHandle) {
    show_main(app, "settings");
}

/// The view changes before the window appears, so it never flashes the other one.
fn show_main(app: &AppHandle, view: &str) {
    if let Some(window) = app.get_webview_window("main") {
        // These only fail while the app is closing.
        let _ = window.emit_to("main", "main-view", view);
        let _ = window.show();
        let _ = window.unminimize();
        let _ = window.set_focus();
    }
}

impl Tray {
    /// Shows a choice made in the settings view.
    pub fn set_autostart(&self, on: bool) {
        let _ = self.autostart.set_checked(on);
    }

    /// Keeps the menu and the tooltip in step with the radio.
    pub fn update(&self, snapshot: &Snapshot) {
        let station = snapshot
            .current
            .and_then(|index| snapshot.stations.get(index))
            .map(|station| station.name.as_str());
        let is_on = matches!(snapshot.status, Status::On | Status::Tuning);
        let is_ready = matches!(snapshot.status, Status::Off | Status::Tuning | Status::On);
        let shown = Shown {
            tooltip: match (is_on, station) {
                (true, Some(name)) => format!("Spyral: {name}"),
                _ if is_ready => "Spyral: radio apagada".to_owned(),
                _ => "Spyral Beta".to_owned(),
            },
            is_on,
            can_power: is_ready,
            can_refresh: is_ready && snapshot.refresh != crate::radio::Refresh::Running,
        };
        let Ok(mut last) = self.shown.lock() else {
            return;
        };
        if last.as_ref() == Some(&shown) {
            return;
        }
        // These only fail while the app is closing.
        let _ = self.icon.set_tooltip(Some(&shown.tooltip));
        let _ = self.power.set_text(if is_on {
            "Apagar radio"
        } else {
            "Encender radio"
        });
        let _ = self.power.set_enabled(shown.can_power);
        let _ = self.refresh.set_enabled(shown.can_refresh);
        *last = Some(shown);
    }
}
