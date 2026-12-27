//! The radio itself: one thread that owns Soloist, the station clocks and what is being heard.

use std::convert::Infallible;
use std::path::PathBuf;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::mpsc::{self, Receiver, RecvTimeoutError, Sender};
use std::sync::{Arc, Mutex, MutexGuard, PoisonError};
use std::thread::JoinHandle;
use std::time::{Duration, Instant};

use serde::Serialize;
use serde_json::json;

use crate::clock::{Spot, Timeline, Track};
use crate::config::{Config, StationConfig};
use crate::library::{Library, Playlist};
use crate::soloist::{
    close_leftover, is_online, Event, Failure, LogNote, Pairing, Position, Soloist,
};
use crate::volume::{Volume, STEP};

/// Lets Windows play out what was already buffered from before the seek.
const SEEK_MARGIN: Duration = Duration::from_millis(50);
/// Typical time between ordering a seek and hearing it. Added to the target so the clock matches.
const SEEK_LEAD_MS: u64 = 150;
/// How long the station being left takes to go silent.
const FADE_OUT: Duration = Duration::from_millis(400);
/// With less than this left, tuning goes straight to the next song.
const TOO_CLOSE_TO_END_MS: u64 = 2_000;
const ANSWER_TIMEOUT: Duration = Duration::from_secs(8);
const SEEK_TIMEOUT: Duration = Duration::from_millis(1_500);
const PAUSE_TIMEOUT: Duration = Duration::from_secs(1);
const LOGIN_TIMEOUT: Duration = Duration::from_secs(10);
const STALL_TIMEOUT: Duration = Duration::from_secs(10);
const OFFLINE_RETRY: Duration = Duration::from_secs(5);
const CLOSE_TIMEOUT: Duration = Duration::from_secs(3);
const MAX_TRIES: u32 = 3;
/// Soloist shows at most this many songs of a playlist after the first one.
const QUEUE_LIMIT: usize = 80;
/// Longest wait for one answer about the queue.
const QUEUE_ANSWER: Duration = Duration::from_millis(250);
/// Between one question about the queue and the next.
const QUEUE_PAUSE: Duration = Duration::from_millis(30);
/// A queue that has not grown for this long will not grow any more.
const QUEUE_STEADY: Duration = Duration::from_secs(1);
/// Shorter than `ANSWER_TIMEOUT` because the person may be waiting for the next song.
const CHECK_TIMEOUT: Duration = Duration::from_secs(3);
/// How long the result of a manual update is shown.
const SHOW_RESULT: Duration = Duration::from_secs(6);
/// After this long without anyone picking Spyral in the Spotify app, it goes back to the old account.
const PAIRING_TIMEOUT: Duration = Duration::from_secs(5 * 60);
/// After finding out that there is no internet.
const NEXT_CHECK: Duration = Duration::from_secs(60 * 60);
const LOGIN_RETRY_WAIT: Duration = Duration::from_secs(2);

pub enum Order {
    /// Also brings the music back after `Hush` when it is the station already playing.
    Tune(usize),
    /// The person is going through the stations: the music fades out and keeps playing in
    /// silence until a station is chosen.
    Hush,
    TurnOff,
    /// The volume the person chose with the selector, from 0 to 100.
    SetVolume(u8),
    /// Read all the playlists from Spotify now.
    Refresh,
    Retry,
}

#[derive(Clone, Copy, Debug, PartialEq, Serialize)]
#[serde(rename_all = "camelCase")]
pub enum Status {
    Preparing,
    Off,
    Tuning,
    On,
    Failed,
    /// Waiting for the person to pick Spyral in the Spotify app of another account.
    Pairing,
}

#[derive(Clone, Serialize)]
pub struct StationView {
    /// The one in `stations.json` until Spotify says the name of the playlist.
    pub name: String,
    pub uri: String,
    pub available: bool,
}

/// The update of the playlists asked for by the person.
#[derive(Clone, Copy, Debug, PartialEq, Serialize)]
#[serde(rename_all = "camelCase")]
pub enum Refresh {
    Idle,
    Running,
    Done,
    Failed,
}

/// Everything the interface needs to draw itself.
#[derive(Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct Snapshot {
    pub status: Status,
    pub failure: Option<Failure>,
    pub stations: Vec<StationView>,
    pub current: Option<usize>,
    /// The volume the person chose.
    pub volume: u8,
    /// The last station heard, even with the radio off.
    pub last: Option<usize>,
    pub track: Option<Track>,
    pub refresh: Refresh,
    pub days_left: Option<u32>,
}

/// One clock per station, `None` when its playlist could not be read.
type Timelines = Vec<Option<Timeline>>;

/// Told about every change of the snapshot.
type Notify = Arc<dyn Fn(&Snapshot) + Send + Sync>;

/// Handle used by the interface. Orders go to the radio thread; the snapshot comes back.
pub struct Radio {
    orders: Mutex<Sender<Order>>,
    snapshot: Arc<Mutex<Snapshot>>,
    timelines: Arc<Mutex<Timelines>>,
    /// Ends the current radio thread; each thread gets its own.
    quit: Mutex<Arc<AtomicBool>>,
    /// The person asked to use another Spotify account; false again to cancel.
    pairing: Arc<AtomicBool>,
    thread: Mutex<Option<JoinHandle<()>>>,
    folder: Option<PathBuf>,
    notify: Notify,
    /// What the radio runs with, so it can start again with other stations.
    config: Mutex<Option<Config>>,
}

impl Radio {
    /// Without a valid `config` the radio only reports that `stations.json` is wrong.
    /// `folder` is where the volume, the last station and the playlists are remembered.
    /// With `play_last`, it opens playing the last station heard; otherwise it opens off.
    pub fn start(
        config: Option<Config>,
        folder: Option<PathBuf>,
        play_last: bool,
        notify: impl Fn(&Snapshot) + Send + Sync + 'static,
    ) -> Self {
        let radio = Self {
            orders: Mutex::new(mpsc::channel().0),
            snapshot: Arc::new(Mutex::new(empty_snapshot())),
            timelines: Arc::new(Mutex::new(Vec::new())),
            quit: Mutex::new(Arc::new(AtomicBool::new(false))),
            pairing: Arc::new(AtomicBool::new(false)),
            thread: Mutex::new(None),
            folder,
            notify: Arc::new(notify),
            config: Mutex::new(None),
        };
        radio.launch(config, play_last);
        radio
    }

    /// Starts the radio thread, as when the app opens.
    fn launch(&self, config: Option<Config>, play_last: bool) {
        let file = |name: &str| self.folder.as_ref().map(|folder| folder.join(name));
        let library = Library::load(file("playlists.json"));
        let station_file = file("station.txt");
        let volume = Volume::load(config.as_ref().map_or(0, |c| c.volume), file("volume.txt"));
        let last_heard = station_file
            .as_ref()
            .and_then(|file| std::fs::read_to_string(file).ok());
        let stations = config.iter().flat_map(|c| &c.stations);
        // The radio opens playing it.
        let last_station = stations
            .clone()
            .position(|station| last_heard.as_ref() == Some(&station.uri));
        *lock(&self.snapshot) = Snapshot {
            stations: stations
                .map(|s| StationView {
                    name: match library.find(&s.uri) {
                        Some(saved) if !saved.name.is_empty() => saved.name.clone(),
                        _ => s.name.clone(),
                    },
                    uri: s.uri.clone(),
                    available: library.find(&s.uri).is_some(),
                })
                .collect(),
            current: last_station.filter(|_| play_last),
            volume: volume.chosen(),
            last: last_station,
            ..empty_snapshot()
        };
        lock(&self.timelines).clear();
        self.pairing.store(false, Ordering::Relaxed);
        let (orders, inbox) = mpsc::channel();
        let quit = Arc::new(AtomicBool::new(false));
        let notify = Arc::clone(&self.notify);
        let mut engine = Engine {
            snapshot: Arc::clone(&self.snapshot),
            notify: Box::new(move |snapshot| notify(snapshot)),
            inbox,
            quit: Arc::clone(&quit),
            pairing: Arc::clone(&self.pairing),
            leaving_to_pair: false,
            resume_after_pairing: None,
            timelines: Arc::clone(&self.timelines),
            volume,
            library,
            station_file,
            last_heard,
            next_check: Instant::now(),
            checking: false,
            lost_device: false,
            pending: None,
            result_until: None,
            playing: None,
            hushed: false,
        };
        *lock(&self.config) = config.clone();
        let thread = std::thread::spawn(move || match config {
            Some(config) => engine.run(&config),
            None => engine.fail(Failure::BadStations),
        });
        *lock(&self.orders) = orders;
        *lock(&self.quit) = quit;
        *lock(&self.thread) = Some(thread);
    }

    /// Starts again with other stations, like opening the app: if music was playing, the last
    /// station plays again (when it is still in the list). The music fades out first.
    pub fn restart(&self, stations: Vec<StationConfig>) {
        let was_on = matches!(self.snapshot().status, Status::On | Status::Tuning);
        if was_on {
            self.order(Order::TurnOff);
            std::thread::sleep(FADE_OUT + Duration::from_millis(300));
        }
        let config = lock(&self.config)
            .clone()
            .map(|config| Config { stations, ..config });
        self.close();
        self.launch(config, was_on);
    }

    pub fn order(&self, order: Order) {
        // The thread only ends when the app closes, so a failed send can be ignored.
        let _ = lock(&self.orders).send(order);
    }

    /// Starts or cancels the change of Spotify account.
    pub fn pair(&self, start: bool) {
        self.pairing.store(start, Ordering::Relaxed);
    }

    pub fn snapshot(&self) -> Snapshot {
        lock(&self.snapshot).clone()
    }

    /// What a station is playing right now, even if nobody is listening to it.
    pub fn on_air(&self, station: usize) -> Option<Track> {
        let timelines = lock(&self.timelines);
        let timeline = timelines.get(station)?.as_ref()?;
        Some(timeline.track(timeline.at(Instant::now()).index).clone())
    }

    /// How far a station is into the song it plays now, in milliseconds.
    pub fn position(&self, station: usize) -> Option<u64> {
        let timelines = lock(&self.timelines);
        let timeline = timelines.get(station)?.as_ref()?;
        Some(timeline.at(Instant::now()).position_ms)
    }

    /// Stops the thread, which closes Soloist. The wait has a limit because the thread may be
    /// stuck telling a closing window about a change.
    pub fn close(&self) {
        lock(&self.quit).store(true, Ordering::Relaxed);
        let Some(thread) = lock(&self.thread).take() else {
            return;
        };
        let deadline = Instant::now() + CLOSE_TIMEOUT;
        while !thread.is_finished() && Instant::now() < deadline {
            std::thread::sleep(Duration::from_millis(10));
        }
        if !thread.is_finished() {
            close_leftover();
        }
    }
}

fn empty_snapshot() -> Snapshot {
    Snapshot {
        status: Status::Preparing,
        failure: None,
        stations: Vec::new(),
        current: None,
        volume: 0,
        last: None,
        track: None,
        refresh: Refresh::Idle,
        days_left: None,
    }
}

fn lock<T>(mutex: &Mutex<T>) -> MutexGuard<'_, T> {
    mutex.lock().unwrap_or_else(PoisonError::into_inner)
}

/// Why the radio stopped doing what it was doing.
enum Stop {
    Quit,
    Failed(Failure),
    /// Soloist has to close so another account can be picked.
    Pair,
}

impl From<Failure> for Stop {
    fn from(failure: Failure) -> Self {
        Self::Failed(failure)
    }
}

/// Soloist sometimes fails to log in with a valid key, and the next attempt works. The person
/// only hears about the key after several failures in a row.
#[derive(Default)]
struct LoginRetries {
    used: u32,
}

impl LoginRetries {
    const MAX: u32 = 2;
    /// A radio that worked for longer than this had a valid key, so the count starts again.
    const WORKED: Duration = Duration::from_secs(60);

    /// Whether to try again without saying anything. `session` is how long the last one lasted.
    fn allow(&mut self, session: Duration) -> bool {
        if session > Self::WORKED {
            self.used = 0;
        }
        self.used += 1;
        self.used <= Self::MAX
    }
}

/// The song being heard and the last position reported by Soloist.
struct Playing {
    station: usize,
    index: usize,
    duration_ms: u64,
    position: Position,
    since: Instant,
}

impl Playing {
    fn estimated_ms(&self, now: Instant) -> f64 {
        let elapsed = now.saturating_duration_since(self.since).as_secs_f64() * 1000.0;
        self.position.position_ms + elapsed * self.position.speed
    }

    /// Each song is played alone and on repeat, so its end shows up as a jump back to the start.
    fn has_ended(&self, new: Position, now: Instant) -> bool {
        new.position_ms < 2_000.0 && self.estimated_ms(now) > self.duration_ms as f64 - 5_000.0
    }

    fn is_stalled(&self, now: Instant) -> bool {
        now.saturating_duration_since(self.since) > STALL_TIMEOUT
            && (self.position.speed <= 0.0
                || self.estimated_ms(now) > self.duration_ms as f64 + 3_000.0)
    }
}

struct Engine {
    snapshot: Arc<Mutex<Snapshot>>,
    notify: Box<dyn Fn(&Snapshot) + Send>,
    inbox: Receiver<Order>,
    quit: Arc<AtomicBool>,
    /// They survive a Soloist restart, so the stations keep advancing during a failure.
    /// Shared with the selector, so never keep the lock while waiting for Soloist.
    timelines: Arc<Mutex<Timelines>>,
    volume: Volume,
    library: Library,
    station_file: Option<PathBuf>,
    /// The playlist of the last station that sounded.
    last_heard: Option<String>,
    /// No automatic check before this moment.
    next_check: Instant,
    /// While the saved playlists are compared with Spotify, muted.
    checking: bool,
    /// Spotify was moved to another device while checking.
    lost_device: bool,
    /// What the person asked for while checking.
    pending: Option<Order>,
    pairing: Arc<AtomicBool>,
    /// While the music fades out before changing account.
    leaving_to_pair: bool,
    /// The station that was playing when the account change began.
    resume_after_pairing: Option<usize>,
    /// When to stop showing the result of a manual update.
    result_until: Option<Instant>,
    playing: Option<Playing>,
    /// Silenced by `Hush`: nothing raises the volume until a station is tuned.
    hushed: bool,
}

impl Engine {
    fn run(&mut self, config: &Config) {
        // The last station when opening; later, the one to go back to after a failure.
        let mut resume = lock(&self.snapshot).current;
        let mut logins = LoginRetries::default();
        loop {
            let start = Instant::now();
            let Err(stop) = self.session(config, resume);
            resume = lock(&self.snapshot).current;
            self.playing = None;
            let waited = match stop {
                Stop::Quit => return,
                Stop::Pair => Err(Stop::Pair),
                Stop::Failed(Failure::KeyRejected) if logins.allow(start.elapsed()) => {
                    self.show_preparing();
                    self.rest(LOGIN_RETRY_WAIT)
                }
                Stop::Failed(failure) => {
                    self.fail(failure);
                    self.wait_to_retry(failure)
                }
            };
            match waited {
                Ok(()) => {}
                Err(Stop::Pair) => {
                    resume = self.resume_after_pairing.take().or(resume);
                    if self.pair_account().is_err() {
                        return;
                    }
                }
                Err(_) => return,
            }
        }
    }

    /// Soloist in pair mode until the person picks Spyral in the Spotify app, cancels, or the
    /// time runs out. Then the radio starts again, with the new account if one was picked.
    fn pair_account(&mut self) -> Result<(), Stop> {
        self.leaving_to_pair = false;
        self.update(|s| {
            s.status = Status::Pairing;
            s.failure = None;
            s.track = None;
        });
        // If Soloist cannot start, the normal start explains why.
        if let Ok(mut pairing) = Pairing::start() {
            let end = Instant::now() + PAIRING_TIMEOUT;
            while self.pairing.load(Ordering::Relaxed) && !pairing.is_done() && Instant::now() < end
            {
                if self.quit.load(Ordering::Relaxed) {
                    return Err(Stop::Quit);
                }
                std::thread::sleep(Duration::from_millis(100));
            }
        }
        self.pairing.store(false, Ordering::Relaxed);
        // Orders given while pairing are old news.
        while self.inbox.try_recv().is_ok() {}
        Ok(())
    }

    /// Runs Soloist until something stops it.
    fn session(&mut self, config: &Config, resume: Option<usize>) -> Result<Infallible, Stop> {
        self.show_preparing();
        let mut soloist = Soloist::start()?;
        self.volume.on_new_soloist();
        self.hushed = false;
        soloist.send(self.volume.mute())?;
        self.wait_login(&mut soloist)?;
        if lock(&self.timelines).is_empty() {
            self.load_stations(&mut soloist, config)?;
        }
        match resume.filter(|station| self.is_available(*station)) {
            Some(station) => self.tune(&mut soloist, station)?,
            None => {
                self.show_off();
                self.check_old(&mut soloist)?;
            }
        }
        loop {
            if self.pairing.load(Ordering::Relaxed) {
                // The music fades out as usual before Soloist closes.
                self.resume_after_pairing = lock(&self.snapshot).current;
                self.leaving_to_pair = true;
                if let Err(Stop::Quit) = self.turn_off(&mut soloist) {
                    return Err(Stop::Quit);
                }
                return Err(Stop::Pair);
            }
            // If several orders are waiting, only the last one matters; volume changes all count.
            let pending = self.pending.take();
            let mut last = None;
            let waiting: Vec<Order> = self.inbox.try_iter().collect();
            for order in waiting {
                match order {
                    Order::SetVolume(volume) => self.set_volume(&mut soloist, volume)?,
                    other => last = Some(other),
                }
            }
            if let Some(order) = last.or(pending) {
                match order {
                    Order::Tune(station) => self.tune(&mut soloist, station)?,
                    Order::Hush => self.hush(&mut soloist)?,
                    Order::TurnOff => self.turn_off(&mut soloist)?,
                    Order::Refresh => self.refresh_all(&mut soloist)?,
                    Order::SetVolume(_) | Order::Retry => {}
                }
            }
            if let Some(event) = self.next(&mut soloist)? {
                self.handle(&mut soloist, event)?;
            }
            if let Some(step) = self.volume.next_rise(Instant::now()) {
                soloist.send(step)?;
            }
            self.check_stall(&mut soloist)?;
            if self
                .result_until
                .is_some_and(|until| Instant::now() > until)
            {
                self.result_until = None;
                self.update(|s| s.refresh = Refresh::Idle);
            }
        }
    }

    fn next(&mut self, soloist: &mut Soloist) -> Result<Option<Event>, Stop> {
        if self.quit.load(Ordering::Relaxed) {
            return Err(Stop::Quit);
        }
        if self.pairing.load(Ordering::Relaxed) && !self.leaving_to_pair {
            return Err(Stop::Pair);
        }
        while let Some(note) = soloist.next_note() {
            match note {
                LogNote::DaysLeft(days) => self.update(|s| s.days_left = Some(days)),
                LogNote::LoginFailed if !is_online() => return Err(Failure::NoInternet.into()),
                LogNote::LoginFailed => return Err(Failure::KeyRejected.into()),
            }
        }
        let event = soloist.next_event()?;
        if let Some(Event::VolumeChanged { volume }) = event {
            self.volume
                .on_changed(volume.clamp(0.0, 100.0).round() as u8);
            self.show_volume();
        }
        if matches!(event, Some(Event::DeviceChanged { is_active: false })) {
            self.lost_device = true;
        }
        Ok(event)
    }

    /// Reads events until `wanted` returns something. `None` means the time ran out.
    fn wait<T>(
        &mut self,
        soloist: &mut Soloist,
        timeout: Duration,
        mut wanted: impl FnMut(Event) -> Option<T>,
    ) -> Result<Option<T>, Stop> {
        let deadline = Instant::now() + timeout;
        while Instant::now() < deadline {
            if let Some(found) = self.next(soloist)?.and_then(&mut wanted) {
                return Ok(Some(found));
            }
            if self.checking {
                if self.must_stop_checking() {
                    break;
                }
                // The person moved the volume: it was remembered, but this is not for listening.
                if self.volume.level() > 0 {
                    soloist.send(self.volume.mute())?;
                }
            }
        }
        Ok(None)
    }

    fn wait_login(&mut self, soloist: &mut Soloist) -> Result<(), Stop> {
        loop {
            let logged = self.wait(soloist, LOGIN_TIMEOUT, |event| {
                matches!(
                    event,
                    Event::AuthState {
                        logged_in: true,
                        ..
                    }
                )
                .then_some(())
            })?;
            if logged.is_some() {
                self.show_preparing();
                return Ok(());
            }
            if !is_online() {
                return Err(Failure::NoInternet.into());
            }
            // Soloist stays open: the person has to pick it in the Spotify app.
            self.fail(Failure::NoSession);
        }
    }

    /// Starts all the clocks at the same time with the saved songs. Only what was never saved is
    /// read from Spotify, muted.
    fn load_stations(&mut self, soloist: &mut Soloist, config: &Config) -> Result<(), Stop> {
        let uris: Vec<&str> = config.stations.iter().map(|s| s.uri.as_str()).collect();
        self.library.keep_only(&uris);
        let missing: Vec<usize> = (0..uris.len())
            .filter(|index| self.library.find(uris[*index]).is_none())
            .collect();
        let was_used = !missing.is_empty();
        with_second_try(missing, |index| {
            if let Some(playlist) = self.read_playlist(soloist, uris[index])? {
                self.keep(index, playlist);
                return Ok(true);
            }
            if !is_online() {
                return Err(Failure::NoInternet.into());
            }
            Ok(false)
        })?;
        if was_used {
            self.pause(soloist)?;
        }

        let now = Instant::now();
        let timelines: Vec<_> = uris
            .iter()
            .map(|uri| {
                let tracks = self.library.find(uri)?.tracks.clone();
                Timeline::start_random(tracks, now)
            })
            .collect();
        if timelines.iter().all(Option::is_none) {
            return Err(no_answer());
        }
        self.update(|s| {
            for (view, timeline) in s.stations.iter_mut().zip(&timelines) {
                view.available = timeline.is_some();
            }
        });
        *lock(&self.timelines) = timelines;
        Ok(())
    }

    /// The stations not compared with Spotify for a day, oldest first.
    fn old_stations(&self) -> Vec<usize> {
        if Instant::now() < self.next_check {
            return Vec::new();
        }
        let mut old: Vec<_> = lock(&self.snapshot)
            .stations
            .iter()
            .enumerate()
            .filter_map(|(index, station)| Some((index, self.library.find(&station.uri)?)))
            .filter(|(_, playlist)| playlist.is_old())
            .map(|(index, playlist)| (playlist.read_at, index))
            .collect();
        old.sort_unstable();
        old.into_iter().map(|(_, index)| index).collect()
    }

    /// With the music already paused, checks what is old and leaves the chosen volume.
    fn check_old(&mut self, soloist: &mut Soloist) -> Result<(), Stop> {
        let old = self.old_stations();
        self.check(soloist, &old)?;
        Ok(())
    }

    /// Looks for changes in the playlists. Soloist has to play them to read them, so it must only
    /// run when there is no song to cut. It stops if the person asks for something else.
    /// Ends paused and with the chosen volume. Returns whether all of them could be read.
    fn check(&mut self, soloist: &mut Soloist, stations: &[usize]) -> Result<bool, Stop> {
        let mut all_read = true;
        if !stations.is_empty() {
            soloist.send(self.volume.mute())?;
            self.lost_device = false;
            self.checking = true;
            let checked = self.compare(soloist, stations);
            self.checking = false;
            all_read = checked?;
            if matches!(self.pending, Some(Order::Tune(_))) {
                // Tuning takes over from here, still muted.
                return Ok(all_read);
            }
            // On another device the music is not ours to pause.
            if !self.lost_device {
                self.pause(soloist)?;
            }
        }
        if !self.hushed {
            soloist.send(self.volume.restore())?;
        }
        Ok(all_read)
    }

    fn compare(&mut self, soloist: &mut Soloist, stations: &[usize]) -> Result<bool, Stop> {
        let mut all_read = true;
        for station in stations {
            let uri = lock(&self.snapshot).stations[*station].uri.clone();
            let playlist = self.read_playlist(soloist, &uri)?;
            if self.must_stop_checking() {
                return Ok(false);
            }
            let Some(playlist) = playlist else {
                // The saved songs are still good.
                all_read = false;
                if !is_online() {
                    self.next_check = Instant::now() + NEXT_CHECK;
                    break;
                }
                // Perhaps it was deleted: the others must not wait for it.
                self.library.postpone(&uri);
                continue;
            };
            self.renew(*station, playlist);
        }
        Ok(all_read)
    }

    /// Whether the person asked for something, or is listening to Spotify on another device.
    fn must_stop_checking(&mut self) -> bool {
        let (is_off, is_refreshing) = {
            let snapshot = lock(&self.snapshot);
            (
                snapshot.status == Status::Off,
                snapshot.refresh == Refresh::Running,
            )
        };
        while let Ok(order) = self.inbox.try_recv() {
            let matters = match order {
                Order::Tune(station) => self.is_available(station),
                // It does not interrupt: the playlists are read in silence anyway.
                Order::SetVolume(volume) => {
                    self.volume.pick(volume);
                    self.show_volume();
                    false
                }
                // The check is already silent; it only has to stay that way afterwards.
                Order::Hush => {
                    self.hushed = true;
                    false
                }
                Order::TurnOff => !is_off,
                Order::Refresh => !is_refreshing,
                Order::Retry => false,
            };
            if matters {
                self.pending = Some(order);
            }
        }
        self.lost_device || self.pending.is_some()
    }

    /// The person wants to see the changes now, so this one does cut the music for a moment.
    fn refresh_all(&mut self, soloist: &mut Soloist) -> Result<(), Stop> {
        self.playing = None;
        let listening = lock(&self.snapshot).current;
        self.update(|s| {
            s.refresh = Refresh::Running;
            if listening.is_some() {
                s.status = Status::Tuning;
                s.track = None;
            }
        });
        let checked = self.read_all(soloist, listening.is_some());
        let was_stopped = self.lost_device || self.pending.is_some();
        self.result_until = Some(Instant::now() + SHOW_RESULT);
        self.update(|s| {
            s.refresh = match checked {
                Ok(true) => Refresh::Done,
                Ok(false) if !was_stopped => Refresh::Failed,
                _ => Refresh::Idle,
            }
        });
        checked?;
        match listening {
            Some(_) if self.lost_device => self.show_off(),
            Some(station) if self.pending.is_none() => self.tune(soloist, station)?,
            _ => {}
        }
        Ok(())
    }

    fn read_all(&mut self, soloist: &mut Soloist, is_sounding: bool) -> Result<bool, Stop> {
        if is_sounding {
            self.fade_out(soloist)?;
        }
        let all: Vec<usize> = (0..lock(&self.snapshot).stations.len()).collect();
        self.check(soloist, &all)
    }

    /// Puts the changes of a playlist in its station.
    fn renew(&mut self, station: usize, playlist: Playlist) {
        let saved = self.library.find(&playlist.uri);
        if !saved.is_some_and(|saved| saved.has_same_songs(&playlist.tracks)) {
            let (tracks, now) = (playlist.tracks.clone(), Instant::now());
            let mut timelines = lock(&self.timelines);
            let timeline = match &timelines[station] {
                Some(old) => old.with_songs(tracks, now),
                None => Timeline::start_random(tracks, now),
            };
            if timeline.is_some() {
                timelines[station] = timeline;
                drop(timelines);
                self.update(|s| s.stations[station].available = true);
            }
        }
        self.keep(station, playlist);
    }

    /// Saves a playlist and shows its name.
    fn keep(&mut self, station: usize, playlist: Playlist) {
        let name = playlist.name.clone();
        self.library.put(playlist);
        let (shown, available) = {
            let view = &lock(&self.snapshot).stations[station];
            (view.name.clone(), view.available)
        };
        let has_new_name = !name.is_empty() && name != shown;
        if has_new_name || !available {
            self.update(|s| {
                let view = &mut s.stations[station];
                view.available = true;
                if has_new_name {
                    view.name = name;
                }
            });
        }
    }

    /// Soloist only shows the songs of a playlist through its play queue. `None` means there was
    /// no answer, or that the person chose a station before the end.
    fn read_playlist(
        &mut self,
        soloist: &mut Soloist,
        uri: &str,
    ) -> Result<Option<Playlist>, Stop> {
        soloist.send(json!({"type": "command", "command": "play", "uri": uri}))?;
        let timeout = if self.checking {
            CHECK_TIMEOUT
        } else {
            ANSWER_TIMEOUT
        };
        let first = self.wait(soloist, timeout, |event| match event {
            Event::PlaybackState { item, context, .. }
                if context.uri == uri && !item.uri.is_empty() =>
            {
                Some((context.name().to_owned(), item.to_track()))
            }
            _ => None,
        })?;
        let Some((name, first)) = first else {
            return Ok(None);
        };
        // The queue fills up shortly after play. It is complete when it reaches the limit: a short
        // playlist gets there by repeating itself. If it never does, ask until it stops growing.
        let mut tracks = vec![first];
        let mut last_growth = Instant::now();
        loop {
            soloist.send(json!({"type": "command", "command": "get_queue", "limit": 0}))?;
            let before = tracks.len();
            let received = self.wait(soloist, QUEUE_ANSWER, |event| {
                let Event::QueueChanged { upcoming } = event else {
                    return None;
                };
                let mut received = 0;
                for entry in upcoming.iter().filter(|e| e.source == "context") {
                    received += 1;
                    if !tracks.iter().any(|t| t.uri == entry.item.uri) {
                        tracks.push(entry.item.to_track());
                    }
                }
                Some(received)
            })?;
            if self.checking && self.must_stop_checking() {
                return Ok(None);
            }
            if tracks.len() > QUEUE_LIMIT {
                // The playlist is longer. Spotify remembers this for the next reading, which will
                // bring other songs instead of always the first ones.
                soloist
                    .send(json!({"type": "command", "command": "set_shuffle", "enabled": true}))?;
            }
            if received.is_some_and(|received| received >= QUEUE_LIMIT) {
                break;
            }
            if tracks.len() > before {
                last_growth = Instant::now();
            } else if last_growth.elapsed() > QUEUE_STEADY {
                break;
            }
            let _: Option<()> = self.wait(soloist, QUEUE_PAUSE, |_| None)?;
        }
        Ok(Some(Playlist::new(uri.to_owned(), name, tracks)))
    }

    /// Volume down -> play -> wait for the song -> seek -> volume up, little by little.
    fn tune(&mut self, soloist: &mut Soloist, station: usize) -> Result<(), Stop> {
        let same = self.playing.as_ref().is_some_and(|p| p.station == station);
        let was_hushed = std::mem::take(&mut self.hushed);
        if same && was_hushed {
            // Back to the station that was playing in silence: only the volume comes back.
            self.volume.start_rise(Instant::now());
            return Ok(());
        }
        if same || !self.is_available(station) {
            return Ok(());
        }
        self.playing = None;
        let was_silent = lock(&self.snapshot).status == Status::Off;
        self.update(|s| {
            s.status = Status::Tuning;
            s.current = Some(station);
            s.track = None;
        });
        if was_silent {
            soloist.send(self.volume.mute())?;
        } else {
            self.fade_out(soloist)?;
        }

        for _ in 0..MAX_TRIES {
            let Some((spot, track)) = self.now_on(station) else {
                return Ok(());
            };
            if !self.play(soloist, &track.uri)? {
                // Without internet, trying other songs would only be more silence.
                if !is_online() {
                    return Err(Failure::NoInternet.into());
                }
                self.skip_song(station, spot);
                continue;
            }
            // Loading took a moment, so ask the clock again.
            let Some((fresh, _)) = self.now_on(station) else {
                return Ok(());
            };
            if fresh.index != spot.index {
                continue;
            }
            let target = fresh.position_ms + SEEK_LEAD_MS;
            let Some(position) = self.seek(soloist, target)? else {
                self.skip_song(station, spot);
                continue;
            };
            let since = Instant::now();
            std::thread::sleep(SEEK_MARGIN);
            self.volume.start_rise(Instant::now());
            self.show_playing(
                Playing {
                    station,
                    index: spot.index,
                    duration_ms: track.duration_ms,
                    position,
                    since,
                },
                track,
            );
            return Ok(());
        }
        Err(no_answer())
    }

    fn is_available(&self, station: usize) -> bool {
        matches!(lock(&self.timelines).get(station), Some(Some(_)))
    }

    /// Lowers the music little by little. It is never mixed with the next song: that one is
    /// only ordered afterwards.
    fn fade_out(&mut self, soloist: &mut Soloist) -> Result<(), Stop> {
        let from = f32::from(self.volume.level());
        let start = Instant::now();
        loop {
            let done = start.elapsed().as_secs_f32() / FADE_OUT.as_secs_f32();
            if done >= 1.0 || self.volume.level() == 0 {
                soloist.send(self.volume.mute())?;
                return Ok(());
            }
            let next = (from * (1.0 - done)).round() as u8;
            if next != self.volume.level() {
                soloist.send(self.volume.set(next))?;
            }
            let _: Option<()> = self.wait(soloist, STEP, |_| None)?;
        }
    }

    /// The song ended while being heard: the next one starts from the beginning. This gap is the
    /// moment to check one playlist without cutting any song.
    fn play_next(&mut self, soloist: &mut Soloist, ended: &Playing) -> Result<(), Stop> {
        let station = ended.station;
        if let Some(Some(timeline)) = lock(&self.timelines).get_mut(station) {
            let next = Spot {
                index: timeline.index_after(ended.index),
                position_ms: 0,
            };
            timeline.set(next, Instant::now());
        }
        if let Some(oldest) = self.old_stations().first() {
            self.check(soloist, &[*oldest])?;
            if self.lost_device {
                self.show_off();
                return Ok(());
            }
            if self.pending.is_some() {
                return Ok(());
            }
        }
        let next = match lock(&self.timelines).get(station) {
            Some(Some(timeline)) => {
                let index = timeline.at(Instant::now()).index;
                Some((index, timeline.track(index).clone()))
            }
            _ => None,
        };
        let Some((index, track)) = next else {
            return Ok(());
        };
        let loaded = self.play(soloist, &track.uri)?;
        let now = Instant::now();
        if let Some(Some(timeline)) = lock(&self.timelines).get_mut(station) {
            let start = Spot {
                index,
                position_ms: 0,
            };
            timeline.set(start, now);
        }
        if !loaded {
            return self.tune(soloist, station);
        }
        self.show_playing(
            Playing {
                station,
                index,
                duration_ms: track.duration_ms,
                position: Position {
                    position_ms: 0.0,
                    speed: 0.0,
                },
                since: now,
            },
            track,
        );
        Ok(())
    }

    /// Orders a song and waits until Soloist has it. `false` means it never arrived.
    fn play(&mut self, soloist: &mut Soloist, uri: &str) -> Result<bool, Stop> {
        soloist.send(json!({"type": "command", "command": "play", "uri": uri}))?;
        // playback_state comes right after track_changed, and also when the song was already loaded.
        let repeat = self.wait(soloist, ANSWER_TIMEOUT, |event| match event {
            Event::PlaybackState { item, options, .. } if item.uri == uri => Some(options.repeat),
            _ => None,
        })?;
        let Some(repeat) = repeat else {
            return Ok(false);
        };
        // Repeating keeps Spotify from adding songs of its own when this one ends.
        if repeat != "context" {
            soloist.send(
                json!({"type": "command", "command": "set_repeat_track", "enabled": false}),
            )?;
            soloist.send(
                json!({"type": "command", "command": "set_repeat_context", "enabled": true}),
            )?;
        }
        Ok(true)
    }

    fn seek(&mut self, soloist: &mut Soloist, target: u64) -> Result<Option<Position>, Stop> {
        for _ in 0..MAX_TRIES {
            soloist.send(json!({"type": "command", "command": "seek", "position_ms": target}))?;
            let reached = self.wait(soloist, SEEK_TIMEOUT, |event| match event {
                Event::PositionSync { position }
                    if position.speed > 0.0 && position.position_ms >= target as f64 =>
                {
                    Some(position)
                }
                _ => None,
            })?;
            if reached.is_some() {
                return Ok(reached);
            }
        }
        Ok(None)
    }

    /// Fades the music out without stopping it, while the person goes through the stations.
    fn hush(&mut self, soloist: &mut Soloist) -> Result<(), Stop> {
        if self.playing.is_none() || self.hushed {
            return Ok(());
        }
        self.hushed = true;
        self.fade_out(soloist)
    }

    fn turn_off(&mut self, soloist: &mut Soloist) -> Result<(), Stop> {
        self.hushed = false;
        let was_playing = self.playing.is_some();
        self.show_off();
        if was_playing {
            self.fade_out(soloist)?;
            self.pause(soloist)?;
            // Already in silence, so Spotify ends up showing the chosen volume and not 0.
            self.check_old(soloist)?;
        }
        Ok(())
    }

    /// Waits until the music has really stopped.
    fn pause(&mut self, soloist: &mut Soloist) -> Result<(), Stop> {
        soloist.send(json!({"type": "command", "command": "pause"}))?;
        self.wait(soloist, PAUSE_TIMEOUT, |event| {
            matches!(event, Event::PlaybackChanged { status } if status == "paused").then_some(())
        })?;
        Ok(())
    }

    /// Reacts to what Soloist reports while nothing is being tuned.
    fn handle(&mut self, soloist: &mut Soloist, event: Event) -> Result<(), Stop> {
        if let Event::AuthState {
            logged_in: false, ..
        } = event
        {
            return Err(Failure::NoSession.into());
        }
        let Some(playing) = &mut self.playing else {
            return Ok(());
        };
        let now = Instant::now();
        match event {
            Event::PositionSync { position } if playing.has_ended(position, now) => {
                if let Some(ended) = self.playing.take() {
                    self.play_next(soloist, &ended)?;
                }
            }
            Event::PositionSync { position } => {
                playing.position = position;
                playing.since = now;
            }
            // Spotify was moved to another device, or paused from another app.
            Event::DeviceChanged { is_active: false }
            | Event::AuthState {
                is_active: false, ..
            } => self.show_off(),
            Event::PlaybackChanged { status } if status == "paused" => self.show_off(),
            // Another app changed the song: go back to what the station is playing.
            Event::PlaybackState { item, .. } => {
                let (station, index) = (playing.station, playing.index);
                let expected = match lock(&self.timelines).get(station) {
                    Some(Some(timeline)) => timeline.track(index).uri == item.uri,
                    _ => true,
                };
                if !expected {
                    self.playing = None;
                    self.tune(soloist, station)?;
                }
            }
            _ => {}
        }
        Ok(())
    }

    fn check_stall(&mut self, soloist: &mut Soloist) -> Result<(), Stop> {
        let Some(playing) = &self.playing else {
            return Ok(());
        };
        if !playing.is_stalled(Instant::now()) {
            return Ok(());
        }
        if !is_online() {
            return Err(Failure::NoInternet.into());
        }
        let station = playing.station;
        self.playing = None;
        self.tune(soloist, station)
    }

    /// What the station is playing now. Moves to the next song when this one is about to end.
    fn now_on(&self, station: usize) -> Option<(Spot, Track)> {
        let mut timelines = lock(&self.timelines);
        let timeline = timelines.get_mut(station)?.as_mut()?;
        let now = Instant::now();
        let mut spot = timeline.at(now);
        if timeline.track(spot.index).duration_ms - spot.position_ms < TOO_CLOSE_TO_END_MS {
            spot = Spot {
                index: timeline.index_after(spot.index),
                position_ms: 0,
            };
            timeline.set(spot, now);
        }
        Some((spot, timeline.track(spot.index).clone()))
    }

    /// Some songs cannot be played (region, removed). The station moves on to the next one.
    fn skip_song(&self, station: usize, spot: Spot) {
        if let Some(Some(timeline)) = lock(&self.timelines).get_mut(station) {
            let next = Spot {
                index: timeline.index_after(spot.index),
                position_ms: 0,
            };
            timeline.set(next, Instant::now());
        }
    }

    /// Waits without Soloist, but still ready to close the app.
    fn rest(&self, time: Duration) -> Result<(), Stop> {
        let end = Instant::now() + time;
        while Instant::now() < end {
            if self.quit.load(Ordering::Relaxed) {
                return Err(Stop::Quit);
            }
            if self.pairing.load(Ordering::Relaxed) {
                return Err(Stop::Pair);
            }
            std::thread::sleep(Duration::from_millis(50));
        }
        Ok(())
    }

    /// Without internet it retries alone; a lost session starts over; the rest waits for the person.
    fn wait_to_retry(&mut self, failure: Failure) -> Result<(), Stop> {
        if failure == Failure::NoSession {
            return Ok(());
        }
        let mut next_check = Instant::now() + OFFLINE_RETRY;
        loop {
            if self.quit.load(Ordering::Relaxed) {
                return Err(Stop::Quit);
            }
            if self.pairing.load(Ordering::Relaxed) {
                return Err(Stop::Pair);
            }
            match self.inbox.recv_timeout(Duration::from_millis(100)) {
                Ok(Order::Retry) => return Ok(()),
                Ok(_) | Err(RecvTimeoutError::Timeout) => {}
                Err(RecvTimeoutError::Disconnected) => return Err(Stop::Quit),
            }
            if failure == Failure::NoInternet && Instant::now() > next_check {
                if is_online() {
                    return Ok(());
                }
                next_check = Instant::now() + OFFLINE_RETRY;
            }
        }
    }

    /// While a station plays, the new volume is heard at once. Otherwise it waits for the next
    /// station, and a rise in progress already goes towards it.
    fn set_volume(&mut self, soloist: &mut Soloist, volume: u8) -> Result<(), Stop> {
        self.volume.pick(volume);
        self.show_volume();
        if self.playing.is_some() && !self.volume.is_rising() && !self.hushed {
            soloist.send(self.volume.restore())?;
        }
        Ok(())
    }

    fn show_volume(&self) {
        let chosen = self.volume.chosen();
        if lock(&self.snapshot).volume != chosen {
            self.update(|s| s.volume = chosen);
        }
    }

    fn show_preparing(&self) {
        self.update(|s| {
            s.status = Status::Preparing;
            s.failure = None;
            s.track = None;
        });
    }

    fn show_playing(&mut self, playing: Playing, track: Track) {
        let station = playing.station;
        self.playing = Some(playing);
        self.remember(station);
        self.update(|s| {
            s.status = Status::On;
            s.current = Some(station);
            s.track = Some(track);
        });
    }

    /// Saves the station for the next time the app opens.
    fn remember(&mut self, station: usize) {
        let uri = lock(&self.snapshot).stations[station].uri.clone();
        if self.last_heard.as_ref() == Some(&uri) {
            return;
        }
        if let Some(file) = &self.station_file {
            if let Some(folder) = file.parent() {
                let _ = std::fs::create_dir_all(folder);
            }
            // Without the file the radio only opens turned off.
            let _ = std::fs::write(file, &uri);
        }
        self.last_heard = Some(uri);
        self.update(|s| s.last = Some(station));
    }

    fn show_off(&mut self) {
        self.playing = None;
        self.update(|s| {
            s.status = Status::Off;
            s.current = None;
            s.track = None;
        });
    }

    fn fail(&self, failure: Failure) {
        self.update(|s| {
            s.status = Status::Failed;
            s.failure = Some(failure);
            s.track = None;
        });
    }

    fn update(&self, change: impl FnOnce(&mut Snapshot)) {
        let snapshot = {
            let mut snapshot = lock(&self.snapshot);
            change(&mut snapshot);
            snapshot.clone()
        };
        (self.notify)(&snapshot);
    }
}

/// Calls `read` for each one, and once more at the end for those that gave no answer (`false`).
/// Right after connecting an account, Soloist may need longer than usual for the first one.
fn with_second_try(
    items: Vec<usize>,
    mut read: impl FnMut(usize) -> Result<bool, Stop>,
) -> Result<(), Stop> {
    let mut unanswered = Vec::new();
    for item in items {
        if !read(item)? {
            unanswered.push(item);
        }
    }
    for item in unanswered {
        read(item)?;
    }
    Ok(())
}

fn no_answer() -> Stop {
    Stop::Failed(if is_online() {
        Failure::NotResponding
    } else {
        Failure::NoInternet
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    /// Right after connecting an account, Soloist may take too long with the first playlist.
    #[test]
    fn a_playlist_without_answer_gets_one_more_try() {
        let mut asked = Vec::new();
        let result = with_second_try(vec![0, 1, 2], |station| {
            asked.push(station);
            // 0 answers the second time; 2 never does.
            Ok(station == 1 || (station == 0 && asked.len() > 3))
        });
        assert!(result.is_ok());
        assert_eq!(asked, [0, 1, 2, 0, 2]);
    }

    fn playing(position_ms: f64, speed: f64, since: Instant) -> Playing {
        Playing {
            station: 0,
            index: 0,
            duration_ms: 200_000,
            position: Position { position_ms, speed },
            since,
        }
    }

    fn at(position_ms: f64) -> Position {
        Position {
            position_ms,
            speed: 0.0,
        }
    }

    #[test]
    fn jump_to_start_near_the_end_is_the_end_of_the_song() {
        let start = Instant::now();
        let song = playing(190_000.0, 1.0, start);
        assert!(song.has_ended(at(0.0), start + Duration::from_secs(10)));
        assert!(!song.has_ended(at(199_000.0), start + Duration::from_secs(9)));
    }

    #[test]
    fn the_key_is_only_blamed_after_three_failures_in_a_row() {
        let quick = Duration::from_secs(3);
        let mut logins = LoginRetries::default();
        assert!(logins.allow(quick) && logins.allow(quick));
        assert!(!logins.allow(quick));
        assert!(!logins.allow(quick));
        assert!(logins.allow(Duration::from_secs(600)));
    }

    #[test]
    fn going_back_in_the_middle_is_not_the_end() {
        let start = Instant::now();
        assert!(!playing(60_000.0, 1.0, start).has_ended(at(0.0), start + Duration::from_secs(1)));
    }

    #[test]
    fn stalls_are_noticed_but_normal_playback_is_not() {
        let start = Instant::now();
        let later = start + Duration::from_secs(60);
        assert!(!playing(10_000.0, 1.0, start).is_stalled(later));
        assert!(playing(10_000.0, 0.0, start).is_stalled(later));
        assert!(!playing(10_000.0, 0.0, start).is_stalled(start + Duration::from_secs(3)));
        assert!(playing(190_000.0, 1.0, start).is_stalled(later));
    }
}
