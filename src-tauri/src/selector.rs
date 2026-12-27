//! The strip at the top of the screen: which station is selected and when it is shown.

use std::sync::mpsc::{self, Receiver, RecvTimeoutError, Sender};
use std::time::{Duration, Instant};

use serde::Serialize;
use tauri::{
    AppHandle, Emitter, Manager, PhysicalPosition, PhysicalSize, WebviewUrl, WebviewWindow,
    WebviewWindowBuilder,
};

use crate::clock::Track;
use crate::keys::Signal;
use crate::radio::{Order, Radio, Refresh, Snapshot, StationView, Status};
use crate::settings::Saved;
use crate::soloist::Failure;

const WINDOW: &str = "selector";
const HEIGHT: f64 = 364.0;
/// A song can end while the strip is open.
const REFRESH: Duration = Duration::from_millis(250);
/// With live tuning, how long the strip has to rest on a station before it plays. Going quickly
/// through several stations does not load each one.
const DWELL: Duration = Duration::from_millis(400);
/// How long the "Spyral is ready" notice stays at the top, fading in and out included.
const NOTICE_TIME: Duration = Duration::from_millis(3300);
/// The first reading of the playlists can take a while; after this the notice is dropped.
const NOTICE_WAIT: Duration = Duration::from_secs(180);

/// The short notice shown once at the top when the app starts, so the person knows it works.
#[derive(Clone, Copy)]
enum Notice {
    Waiting(Instant),
    Showing(Instant),
    Done,
}

/// What the notice says: ready to use, or a problem to look at in the main window.
#[derive(Clone, Serialize)]
struct NoticeView {
    ready: bool,
    failure: Option<Failure>,
    /// The key that opens the strip, like "Tab".
    key: String,
}

/// Everything the strip needs to draw itself.
#[derive(Clone, Serialize)]
struct View<'a> {
    status: Status,
    failure: Option<Failure>,
    stations: &'a [StationView],
    center: usize,
    selected: bool,
    /// The station being heard (or tuned), to say whether the one in the center already plays.
    current: Option<usize>,
    /// Stations play while going through them; otherwise when the key is let go.
    live: bool,
    refresh: Refresh,
    volume: u8,
    /// What the station in the center is playing right now.
    track: Option<Track>,
}

/// Prepares the hidden strip. It cannot take the focus and lets clicks through.
pub fn create_window(app: &AppHandle) -> tauri::Result<()> {
    let window = WebviewWindowBuilder::new(app, WINDOW, WebviewUrl::default())
        .title("Selector de estaciones")
        .visible(false)
        .focusable(false)
        .focused(false)
        .always_on_top(true)
        .skip_taskbar(true)
        .decorations(false)
        .shadow(false)
        .resizable(false)
        .transparent(true)
        .build()?;
    window.set_ignore_cursor_events(true)
}

/// Returns where to send what the keyboard says.
pub fn start(app: AppHandle) -> Sender<Signal> {
    let (sender, inbox) = mpsc::channel();
    std::thread::spawn(move || run(&app, &inbox));
    sender
}

fn run(app: &AppHandle, inbox: &Receiver<Signal>) {
    let radio = app.state::<Radio>();
    let mut choice = Choice::default();
    let mut open = false;
    let mut notice = Notice::Waiting(Instant::now());
    // With live tuning: when the station in the center will start playing.
    let mut dwell: Option<Instant> = None;
    loop {
        let busy = open || !matches!(notice, Notice::Done);
        let wait = dwell.map(|until| until.saturating_duration_since(Instant::now()));
        let Ok(signal) = next_signal(inbox, busy, wait) else {
            return;
        };
        let snapshot = radio.snapshot();
        // Any key means the person is already using the strip: the notice gives way.
        if signal.is_some() {
            notice = Notice::Done;
        }
        let live = app.state::<Saved>().live_tuning();
        match signal {
            Some(Signal::Open) => {
                dwell = None;
                choice.open(&snapshot);
            }
            Some(signal @ (Signal::Left | Signal::Right)) => {
                let before = (choice.center, choice.moved);
                choice.step(&snapshot, signal == Signal::Right);
                if live && (choice.center, choice.moved) != before {
                    // The music goes quiet at the first arrow and waits for the person to stop.
                    if !choice.hushed && snapshot.status == Status::On {
                        radio.order(Order::Hush);
                        choice.hushed = true;
                    }
                    dwell = Some(Instant::now() + DWELL);
                }
            }
            Some(Signal::Accept) if live => {
                dwell = None;
                // What is in the center stays; if it was still waiting, it plays now.
                if choice.moved {
                    radio.order(Order::Tune(choice.center));
                }
            }
            Some(Signal::Accept) => {
                if let Some(station) = choice.accepted(&snapshot) {
                    radio.order(Order::Tune(station));
                }
            }
            Some(Signal::Cancel) => {
                dwell = None;
                // The music that went quiet comes back.
                if let (true, Some(current)) = (choice.hushed, snapshot.current) {
                    radio.order(Order::Tune(current));
                }
            }
            Some(signal @ (Signal::VolumeUp | Signal::VolumeDown)) if is_ready(&snapshot) => {
                let step = app.state::<Saved>().volume_step();
                let up = signal == Signal::VolumeUp;
                let volume = choice.change_volume(&snapshot, step, up);
                radio.order(Order::SetVolume(volume));
            }
            Some(Signal::Like) => like(app, &snapshot),
            Some(Signal::TurnOff) if is_ready(&snapshot) => {
                dwell = None;
                radio.order(Order::TurnOff);
            }
            Some(Signal::Refresh) if is_ready(&snapshot) => radio.order(Order::Refresh),
            Some(Signal::TurnOff | Signal::Refresh | Signal::VolumeUp | Signal::VolumeDown)
            | None => {}
        }
        if dwell.is_some_and(|until| Instant::now() >= until) {
            dwell = None;
            if open {
                radio.order(Order::Tune(choice.center));
            }
        }
        let was_open = open;
        // Only a key opens or closes the strip; a tick of the clock leaves it as it was.
        if let Some(key) = signal {
            open = !matches!(key, Signal::Accept | Signal::TurnOff | Signal::Cancel);
        }
        let Some(window) = app.get_webview_window(WINDOW) else {
            return;
        };
        // These only fail while the app is closing.
        if open {
            let view = choice.view(&radio, &snapshot, live);
            let _ = window.emit_to(WINDOW, "selector", view);
            if !was_open {
                let _ = show(&window);
            }
        } else {
            notice = show_notice(app, &window, &snapshot, notice);
            if !matches!(notice, Notice::Showing(_)) {
                let _ = window.hide();
            }
        }
    }
}

/// Shows the notice once the radio is ready (or has a problem) and hides it after a moment.
/// It is sent again on every tick, in case the strip's page was still loading the first time.
fn show_notice(
    app: &AppHandle,
    window: &WebviewWindow,
    snapshot: &Snapshot,
    notice: Notice,
) -> Notice {
    let since = match notice {
        Notice::Done => return Notice::Done,
        Notice::Waiting(since) => {
            let settled = is_ready(snapshot) || snapshot.failure.is_some();
            if !settled {
                let late = since.elapsed() > NOTICE_WAIT;
                return if late { Notice::Done } else { notice };
            }
            // The main window opens by itself when something is missing, and says it better.
            let main_is_open = app
                .get_webview_window("main")
                .is_some_and(|main| main.is_visible().unwrap_or(false));
            if main_is_open && !is_ready(snapshot) {
                return Notice::Done;
            }
            // This only fails while the app is closing.
            let _ = show(window);
            Instant::now()
        }
        Notice::Showing(since) if since.elapsed() > NOTICE_TIME => return Notice::Done,
        Notice::Showing(since) => since,
    };
    let key = app
        .state::<Saved>()
        .settings
        .lock()
        .map(|settings| settings.key.clone())
        .unwrap_or_default();
    let view = NoticeView {
        ready: is_ready(snapshot),
        failure: snapshot.failure.filter(|_| !is_ready(snapshot)),
        key,
    };
    let _ = window.emit_to(WINDOW, "notice", view);
    Notice::Showing(since)
}

/// While the strip is open, `None` means it is time to refresh it (or that the wait for a
/// station to play is over). An error means the app closed.
fn next_signal(
    inbox: &Receiver<Signal>,
    open: bool,
    dwell: Option<Duration>,
) -> Result<Option<Signal>, RecvTimeoutError> {
    if !open {
        return Ok(Some(inbox.recv()?));
    }
    let timeout = dwell.map_or(REFRESH, |dwell| dwell.min(REFRESH));
    match inbox.recv_timeout(timeout) {
        Ok(signal) => Ok(Some(signal)),
        Err(RecvTimeoutError::Timeout) => Ok(None),
        Err(closed) => Err(closed),
    }
}

/// Covers the top of the main screen, whose size may have changed since the last time.
fn show(window: &WebviewWindow) -> tauri::Result<()> {
    if let Some(monitor) = window.primary_monitor()? {
        let height = (HEIGHT * monitor.scale_factor()).round() as u32;
        window.set_position(PhysicalPosition::new(
            monitor.position().x,
            monitor.position().y,
        ))?;
        window.set_size(PhysicalSize::new(monitor.size().width, height))?;
    }
    window.show()
}

/// What the strip says about a press of Q. The main window, which talks to Spotify, sends the rest.
#[derive(Clone, Serialize)]
struct LikeStatus {
    status: &'static str,
}

/// Asks the main window to save the song being heard. Its answer reaches the strip as
/// "like-status".
fn like(app: &AppHandle, snapshot: &Snapshot) {
    let heard = snapshot
        .track
        .as_ref()
        .filter(|_| snapshot.status == Status::On);
    // These only fail while the app is closing.
    match heard {
        Some(track) => {
            let _ = app.emit_to("main", "like-request", track);
        }
        None => {
            let _ = app.emit_to(WINDOW, "like-status", LikeStatus { status: "noSong" });
        }
    }
}

fn is_ready(snapshot: &Snapshot) -> bool {
    matches!(snapshot.status, Status::Off | Status::Tuning | Status::On)
}

/// The station in the center of the strip.
#[derive(Default)]
struct Choice {
    center: usize,
    /// Without using the arrows, releasing the key changes nothing. This way a long press
    /// meant for another app (a game's scoreboard, for example) never turns the radio on.
    moved: bool,
    /// The last volume asked for while the strip is open.
    volume: Option<u8>,
    /// With live tuning, the music was silenced while going through the stations.
    hushed: bool,
}

impl Choice {
    /// With the radio off it opens on the last station.
    fn open(&mut self, snapshot: &Snapshot) {
        self.moved = false;
        self.volume = None;
        self.hushed = false;
        if let Some(current) = snapshot.current {
            self.center = current;
        }
        // The stations may have been changed since the strip was last open.
        if self.center >= snapshot.stations.len() {
            self.center = snapshot.last.unwrap_or(0);
        }
    }

    fn step(&mut self, snapshot: &Snapshot, forward: bool) {
        let count = snapshot.stations.len();
        if !is_ready(snapshot) || count == 0 {
            return;
        }
        if self.center >= count {
            self.center = 0;
        }
        let is_available = |index: usize| snapshot.stations[index].available;
        // With the radio off, the first arrow picks the station that is already in the center.
        if !self.moved && snapshot.current.is_none() && is_available(self.center) {
            self.moved = true;
            return;
        }
        let mut next = self.center;
        for _ in 0..count {
            next = (next + if forward { 1 } else { count - 1 }) % count;
            if is_available(next) {
                self.center = next;
                self.moved = true;
                return;
            }
        }
    }

    /// The new volume, counted from the last one asked for: the radio may not have applied it yet.
    fn change_volume(&mut self, snapshot: &Snapshot, step: u8, up: bool) -> u8 {
        let from = self.volume.unwrap_or(snapshot.volume);
        let to = if up {
            from.saturating_add(step).min(100)
        } else {
            from.saturating_sub(step)
        };
        self.volume = Some(to);
        to
    }

    fn accepted(&self, snapshot: &Snapshot) -> Option<usize> {
        let changed = self.moved && snapshot.current != Some(self.center);
        (changed && is_ready(snapshot)).then_some(self.center)
    }

    fn view<'a>(&self, radio: &Radio, snapshot: &'a Snapshot, live: bool) -> View<'a> {
        let is_current = snapshot.current == Some(self.center);
        let selected = self.moved || is_current;
        let heard = snapshot.track.clone().filter(|_| is_current);
        View {
            status: snapshot.status,
            failure: snapshot.failure,
            stations: &snapshot.stations,
            center: self.center,
            selected,
            current: snapshot.current,
            live,
            refresh: snapshot.refresh,
            volume: self.volume.unwrap_or(snapshot.volume),
            track: heard
                .or_else(|| radio.on_air(self.center))
                .filter(|_| selected),
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn snapshot(current: Option<usize>, available: [bool; 4]) -> Snapshot {
        let view = |available| StationView {
            name: String::new(),
            uri: String::new(),
            available,
        };
        Snapshot {
            status: if current.is_some() {
                Status::On
            } else {
                Status::Off
            },
            failure: None,
            stations: available.into_iter().map(view).collect(),
            current,
            volume: 50,
            last: current,
            track: None,
            refresh: Refresh::Idle,
            days_left: None,
        }
    }

    fn opened(snapshot: &Snapshot) -> Choice {
        let mut choice = Choice::default();
        choice.open(snapshot);
        choice
    }

    #[test]
    fn opens_on_the_station_being_heard_and_goes_around() {
        let radio = snapshot(Some(3), [true; 4]);
        let mut choice = opened(&radio);
        assert_eq!(choice.accepted(&radio), None);
        choice.step(&radio, true);
        assert_eq!(choice.accepted(&radio), Some(0));
        choice.step(&radio, false);
        assert_eq!(choice.accepted(&radio), None);
        choice.step(&radio, false);
        assert_eq!(choice.accepted(&radio), Some(2));
    }

    #[test]
    fn with_the_radio_off_only_the_arrows_turn_it_on() {
        let radio = snapshot(None, [true; 4]);
        let mut choice = Choice {
            center: 2,
            moved: true,
            volume: None,
            hushed: true,
        };
        choice.open(&radio);
        assert!(!choice.hushed);
        assert_eq!(choice.accepted(&radio), None);
        choice.step(&radio, true);
        assert_eq!(choice.accepted(&radio), Some(2));
        choice.step(&radio, true);
        assert_eq!(choice.accepted(&radio), Some(3));
    }

    #[test]
    fn unavailable_stations_are_skipped() {
        let radio = snapshot(Some(0), [true, false, false, true]);
        let mut choice = opened(&radio);
        choice.step(&radio, true);
        assert_eq!(choice.accepted(&radio), Some(3));
        let off = snapshot(None, [false, true, false, false]);
        let mut choice = opened(&off);
        choice.step(&off, true);
        assert_eq!(choice.accepted(&off), Some(1));
    }

    #[test]
    fn the_volume_moves_by_steps_and_stays_between_0_and_100() {
        let mut radio = snapshot(Some(0), [true; 4]);
        radio.volume = 93;
        let mut choice = opened(&radio);
        assert_eq!(choice.change_volume(&radio, 5, true), 98);
        // The radio has not applied it yet: the next step counts from 98.
        assert_eq!(choice.change_volume(&radio, 5, true), 100);
        assert_eq!(choice.change_volume(&radio, 10, false), 90);
        radio.volume = 3;
        let mut choice = opened(&radio);
        assert_eq!(choice.change_volume(&radio, 5, false), 0);
    }

    #[test]
    fn nothing_can_be_chosen_during_a_failure() {
        let mut radio = snapshot(Some(0), [true; 4]);
        radio.status = Status::Failed;
        let mut choice = opened(&radio);
        choice.step(&radio, true);
        assert_eq!(choice.accepted(&radio), None);
    }
}
