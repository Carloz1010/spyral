//! Starts Spotify Soloist and talks to it through its local WebSocket.
//! Protocol: https://developer.spotify.com/documentation/soloist/reference/websocket-api

use std::io::{BufRead, BufReader, ErrorKind, Read};
use std::net::{Ipv4Addr, TcpStream, ToSocketAddrs};
use std::os::windows::process::CommandExt;
use std::path::{Path, PathBuf};
use std::process::{Child, Command, Stdio};
use std::sync::mpsc::{self, Receiver, Sender};
use std::time::{Duration, Instant};

use serde::{Deserialize, Serialize};
use serde_json::Value;
use tungstenite::{Message, WebSocket};

use crate::clock::Track;
use crate::installer::{self, Outcome};

const CREDENTIAL: &str = "radio-escritorio/soloist";
/// Spotify's own pages: where Soloist is downloaded and where its key is generated.
pub const DOWNLOAD_PAGE: &str =
    "https://developer.spotify.com/documentation/soloist/reference/downloads-and-updates";
pub const KEY_PAGE: &str = "https://developer.spotify.com/dashboard/soloist";
/// How Spyral appears in the list of devices of the Spotify app.
pub const DEVICE_NAME: &str = "Spyral";
const EXPIRED_EXIT_CODE: i32 = 10;
const CREATE_NO_WINDOW: u32 = 0x0800_0000;
/// How long a read waits before giving control back to the radio.
const READ_TIMEOUT: Duration = Duration::from_millis(20);

/// Everything that can leave the radio without music. The interface turns these into Spanish messages.
#[derive(Clone, Copy, Debug, PartialEq, Serialize)]
#[serde(rename_all = "camelCase")]
pub enum Failure {
    BadStations,
    NotInstalled,
    NoKey,
    KeyRejected,
    Expired,
    Closed,
    NotResponding,
    NoInternet,
    NoSession,
}

impl Failure {
    /// The problems the setup assistant solves with the person. Mirrors src/setupFlow.ts.
    pub fn needs_setup(self) -> bool {
        matches!(
            self,
            Self::NotInstalled | Self::NoKey | Self::KeyRejected | Self::Expired | Self::NoSession
        )
    }
}

pub enum LogNote {
    DaysLeft(u32),
    LoginFailed,
}

#[derive(Debug, Deserialize)]
#[serde(tag = "type", rename_all = "snake_case")]
pub enum Event {
    AuthState {
        logged_in: bool,
        is_active: bool,
    },
    DeviceChanged {
        is_active: bool,
    },
    PlaybackState {
        #[serde(default)]
        item: Entity,
        #[serde(default)]
        context: Context,
        options: Options,
    },
    PlaybackChanged {
        status: String,
    },
    PositionSync {
        position: Position,
    },
    VolumeChanged {
        volume: f64,
    },
    QueueChanged {
        #[serde(default)]
        upcoming: Vec<QueueEntry>,
    },
    #[serde(other)]
    Other,
}

/// What the song was started from: a playlist, or the song itself.
#[derive(Debug, Default, Deserialize)]
#[serde(default)]
pub struct Context {
    pub uri: String,
    decorations: NameOnly,
}

impl Context {
    /// Empty when Soloist does not know it.
    pub fn name(&self) -> &str {
        &self.decorations.identity.name
    }
}

#[derive(Debug, Deserialize)]
pub struct Options {
    pub repeat: String,
}

#[derive(Clone, Copy, Debug, Deserialize)]
pub struct Position {
    pub position_ms: f64,
    pub speed: f64,
}

#[derive(Debug, Deserialize)]
pub struct QueueEntry {
    pub source: String,
    pub item: Entity,
}

#[derive(Debug, Default, Deserialize)]
#[serde(default)]
pub struct Entity {
    pub uri: String,
    decorations: Decorations,
}

#[derive(Debug, Default, Deserialize)]
#[serde(default)]
struct Decorations {
    identity: Identity,
    visual_identity: VisualIdentity,
    creators: Vec<Creator>,
    playback: Playback,
}

#[derive(Debug, Default, Deserialize)]
#[serde(default)]
struct Identity {
    name: String,
}

#[derive(Debug, Default, Deserialize)]
#[serde(default)]
struct VisualIdentity {
    cover: Vec<Cover>,
}

#[derive(Debug, Deserialize)]
struct Cover {
    url: String,
    #[serde(default)]
    size: String,
}

#[derive(Debug, Default, Deserialize)]
#[serde(default)]
struct Creator {
    entity: CreatorEntity,
}

#[derive(Debug, Default, Deserialize)]
#[serde(default)]
struct CreatorEntity {
    decorations: NameOnly,
}

#[derive(Debug, Default, Deserialize)]
#[serde(default)]
struct NameOnly {
    identity: Identity,
}

#[derive(Debug, Default, Deserialize)]
#[serde(default)]
struct Playback {
    duration_ms: f64,
}

impl Entity {
    pub fn to_track(&self) -> Track {
        let covers = &self.decorations.visual_identity.cover;
        let cover = covers
            .iter()
            .find(|c| c.size == "large")
            .or_else(|| covers.first())
            .map(|c| c.url.clone());
        let artists: Vec<&str> = self
            .decorations
            .creators
            .iter()
            .map(|c| c.entity.decorations.identity.name.as_str())
            .filter(|name| !name.is_empty())
            .collect();
        Track {
            uri: self.uri.clone(),
            name: self.decorations.identity.name.clone(),
            artist: artists.join(", "),
            cover,
            duration_ms: self.decorations.playback.duration_ms.max(0.0) as u64,
        }
    }
}

/// The Soloist program. Dropping it closes the program.
struct Process(Child);

impl Drop for Process {
    fn drop(&mut self) {
        // Failing here only means it was already closed.
        let _ = self.0.kill();
        let _ = self.0.wait();
        // Nothing is left over, so the next start does not have to look for it.
        if let Some(file) = pid_file() {
            let _ = std::fs::remove_file(file);
        }
    }
}

impl Process {
    /// `Err` explains why Soloist is no longer running.
    fn check(&mut self) -> Result<(), Failure> {
        match self.0.try_wait() {
            Ok(None) => Ok(()),
            Ok(Some(status)) if status.code() == Some(EXPIRED_EXIT_CODE) => Err(Failure::Expired),
            _ => Err(Failure::Closed),
        }
    }
}

pub struct Soloist {
    process: Process,
    socket: WebSocket<TcpStream>,
    notes: Receiver<LogNote>,
}

/// Soloist with everything it always needs. Port 0: Windows picks a free port and Soloist
/// writes it to ws.port; it only listens on 127.0.0.1.
fn command() -> Result<(Command, PathBuf), Failure> {
    let home = home().ok_or(Failure::NotInstalled)?;
    let exe = exe().ok_or(Failure::NotInstalled)?;
    let key = read_key()?;
    let data = home.join("data");
    let mut command = Command::new(exe);
    command
        .args(["--device-name", DEVICE_NAME, "--ws", "127.0.0.1:0"])
        .args(["--initial-volume", "0", "--api-key", &key])
        .arg("--data-dir")
        .arg(&data)
        .arg("--cache-dir")
        .arg(home.join("cache"))
        .stdin(Stdio::null())
        .creation_flags(CREATE_NO_WINDOW);
    Ok((command, data))
}

/// Soloist waiting to be picked in the Spotify app of the account to use from now on. Spotify's
/// documentation: it replaces the saved session and closes by itself. Dropping it cancels.
pub struct Pairing(Process);

impl Pairing {
    pub fn start() -> Result<Self, Failure> {
        let (mut command, _) = command()?;
        close_leftover();
        let child = command
            .arg("--pair")
            .stdout(Stdio::null())
            .stderr(Stdio::null())
            .spawn()
            .map_err(|_| Failure::Closed)?;
        Ok(Self(Process(child)))
    }

    /// Whether Soloist already closed: the account was picked, or it failed.
    pub fn is_done(&mut self) -> bool {
        self.0.check().is_err()
    }
}

impl Soloist {
    pub fn start() -> Result<Self, Failure> {
        let (mut command, data) = command()?;
        close_leftover();
        let port_file = data.join("ws.port");
        let _ = std::fs::remove_file(&port_file);

        let mut child = command
            .stdout(Stdio::piped())
            .stderr(Stdio::piped())
            .spawn()
            .map_err(|_| Failure::Closed)?;

        let (sender, notes) = mpsc::channel();
        if let Some(out) = child.stdout.take() {
            watch_log(out, sender.clone());
        }
        if let Some(err) = child.stderr.take() {
            watch_log(err, sender);
        }

        let mut process = Process(child);
        let deadline = Instant::now() + Duration::from_secs(15);
        let port = loop {
            process.check()?;
            if let Some(port) = read_number(&port_file) {
                break port;
            }
            if Instant::now() > deadline {
                return Err(Failure::NotResponding);
            }
            std::thread::sleep(Duration::from_millis(50));
        };
        let socket = connect(port).ok_or(Failure::NotResponding)?;
        Ok(Self {
            process,
            socket,
            notes,
        })
    }

    pub fn send(&mut self, command: Value) -> Result<(), Failure> {
        let sent = self.socket.send(Message::text(command.to_string()));
        sent.map_err(|_| self.why_lost())
    }

    /// Waits at most `READ_TIMEOUT` for the next event.
    pub fn next_event(&mut self) -> Result<Option<Event>, Failure> {
        match self.socket.read() {
            Ok(Message::Text(text)) => Ok(Some(
                serde_json::from_str(text.as_str()).unwrap_or(Event::Other),
            )),
            Ok(_) => Ok(None),
            Err(tungstenite::Error::Io(e))
                if matches!(e.kind(), ErrorKind::WouldBlock | ErrorKind::TimedOut) =>
            {
                self.process.check().map(|()| None)
            }
            Err(_) => Err(self.why_lost()),
        }
    }

    pub fn next_note(&self) -> Option<LogNote> {
        self.notes.try_recv().ok()
    }

    /// The connection broke: gives the process a moment to finish so its exit code can be read.
    fn why_lost(&mut self) -> Failure {
        for _ in 0..20 {
            if let Err(failure) = self.process.check() {
                return failure;
            }
            std::thread::sleep(Duration::from_millis(50));
        }
        Failure::NotResponding
    }
}

pub fn is_online() -> bool {
    let Ok(addresses) = ("api.spotify.com", 443).to_socket_addrs() else {
        return false;
    };
    addresses
        .take(2)
        .any(|address| TcpStream::connect_timeout(&address, Duration::from_secs(2)).is_ok())
}

/// Where Soloist writes the number of its process.
fn pid_file() -> Option<PathBuf> {
    home().map(|home| home.join("data").join("soloist.pid"))
}

fn home() -> Option<PathBuf> {
    // Test builds (never the installed app) can use another folder, like the credential below.
    #[cfg(debug_assertions)]
    if let Some(folder) = std::env::var_os("SPYRAL_TEST_SOLOIST_HOME") {
        return Some(PathBuf::from(folder));
    }
    std::env::var_os("USERPROFILE").map(|profile| Path::new(&profile).join("Soloist"))
}

/// soloist.exe in the Soloist folder, or in a folder inside it: unzipping with Windows
/// usually adds one with the name of the ZIP.
fn exe() -> Option<PathBuf> {
    let home = home()?;
    let direct = home.join("soloist.exe");
    if direct.is_file() {
        return Some(direct);
    }
    std::fs::read_dir(&home)
        .ok()?
        .flatten()
        .map(|entry| entry.path().join("soloist.exe"))
        .find(|exe| exe.is_file())
}

fn key_entry() -> Option<keyring::Entry> {
    keyring::Entry::new_with_target(&credential(), "soloist", "soloist").ok()
}

/// Test builds (never the installed app) can use another credential, so trying the setup
/// assistant never touches the real key.
fn credential() -> String {
    #[cfg(debug_assertions)]
    if let Ok(target) = std::env::var("SPYRAL_TEST_CREDENTIAL") {
        if target.starts_with("spyral-test/") {
            return target;
        }
    }
    CREDENTIAL.to_owned()
}

fn read_key() -> Result<String, Failure> {
    let entry = key_entry().ok_or(Failure::NoKey)?;
    let key = entry.get_password().map_err(|_| Failure::NoKey)?;
    let key = key.trim();
    if key.is_empty() {
        return Err(Failure::NoKey);
    }
    Ok(key.to_owned())
}

/// A pasted key, without the spaces around it. Spaces or line breaks inside mean something
/// else was copied with it.
fn clean_key(key: &str) -> Option<&str> {
    let key = key.trim();
    let fits = !key.is_empty() && key.len() <= 1024;
    (fits && !key.chars().any(|c| c.is_whitespace() || c.is_control())).then_some(key)
}

/// Saves the key in Windows Credential Manager. The errors never contain the key.
pub fn save_key(key: &str) -> Result<(), String> {
    let key = clean_key(key).ok_or("invalid")?;
    let entry = key_entry().ok_or("unavailable")?;
    entry
        .set_password(key)
        .map_err(|_| "unavailable".to_owned())
}

/// Saves the key the person just copied. It goes from the clipboard to Windows without passing
/// through the page, and nothing else that was copied is kept.
pub fn paste_key() -> Result<(), String> {
    let output = installer::powershell("Get-Clipboard -Raw")
        .stderr(Stdio::null())
        .output()
        .map_err(|_| "unavailable")?;
    save_key(&String::from_utf8_lossy(&output.stdout))
}

/// The Soloist ZIP in Downloads, once the person downloaded it.
pub fn download(downloads: &Path) -> Option<String> {
    installer::find(&downloads_folder(downloads))
}

/// Installs that ZIP. Soloist is closed just before being replaced: Windows does not replace a
/// program in use, and nothing else is a reason to stop the music.
pub fn install(downloads: &Path) -> Outcome {
    let Some(home) = home() else {
        return Outcome::CannotCopy;
    };
    installer::install(
        &downloads_folder(downloads),
        &home,
        exe().as_deref(),
        installer::signed_by_spotify,
        close_leftover,
    )
}

/// Test builds (never the installed app) can look in another folder.
fn downloads_folder(downloads: &Path) -> PathBuf {
    #[cfg(debug_assertions)]
    if let Some(folder) = std::env::var_os("SPYRAL_TEST_DOWNLOADS") {
        return PathBuf::from(folder);
    }
    downloads.to_owned()
}

/// Creates the Soloist folder if it is missing and shows it in File Explorer.
pub fn open_folder() -> Result<(), String> {
    let home = home().ok_or("no profile")?;
    std::fs::create_dir_all(&home).map_err(|e| e.to_string())?;
    Command::new("explorer.exe")
        .arg(&home)
        .spawn()
        .map(|_| ())
        .map_err(|e| e.to_string())
}

/// Only one Soloist can use the data folder. If the app was closed abruptly, the old one is still open.
pub fn close_leftover() {
    let Some(pid) = pid_file().and_then(|file| read_number::<u32>(&file)) else {
        return;
    };
    let _ = Command::new("taskkill")
        .args(["/F", "/FI", &format!("PID eq {pid}")])
        .args(["/FI", "IMAGENAME eq soloist.exe"])
        .stdin(Stdio::null())
        .stdout(Stdio::null())
        .stderr(Stdio::null())
        .creation_flags(CREATE_NO_WINDOW)
        .status();
    std::thread::sleep(Duration::from_millis(300));
}

fn read_number<T: std::str::FromStr>(file: &Path) -> Option<T> {
    std::fs::read_to_string(file).ok()?.trim().parse().ok()
}

fn connect(port: u16) -> Option<WebSocket<TcpStream>> {
    let stream = TcpStream::connect((Ipv4Addr::LOCALHOST, port)).ok()?;
    stream.set_nodelay(true).ok()?;
    stream.set_read_timeout(Some(Duration::from_secs(5))).ok()?;
    let (socket, _) = tungstenite::client(format!("ws://127.0.0.1:{port}"), stream).ok()?;
    socket.get_ref().set_read_timeout(Some(READ_TIMEOUT)).ok()?;
    Some(socket)
}

/// Keeps reading what Soloist prints, so it never blocks, and picks only the two lines that matter.
fn watch_log(output: impl Read + Send + 'static, sender: Sender<LogNote>) {
    std::thread::spawn(move || {
        for line in BufReader::new(output).split(b'\n').map_while(Result::ok) {
            if let Some(note) = parse_log(&String::from_utf8_lossy(&line)) {
                let _ = sender.send(note);
            }
        }
    });
}

fn parse_log(line: &str) -> Option<LogNote> {
    if line.contains("login failed") {
        return Some(LogNote::LoginFailed);
    }
    let (_, rest) = line.split_once("client expires in ")?;
    let days = rest.split_whitespace().next()?.parse().ok()?;
    Some(LogNote::DaysLeft(days))
}

#[cfg(test)]
mod tests {
    #[test]
    fn cleans_a_pasted_key() {
        assert_eq!(clean_key("  abc123\r\n"), Some("abc123"));
        assert_eq!(clean_key(""), None);
        assert_eq!(clean_key("   "), None);
        assert_eq!(clean_key("abc 123"), None);
        assert_eq!(clean_key("abc\n123"), None);
        assert_eq!(clean_key(&"a".repeat(2000)), None);
    }

    use super::*;

    #[test]
    fn reads_days_left_from_the_log() {
        let note = parse_log("2026-12-11 23:12:26.793: client expires in 89 days\r");
        assert!(matches!(note, Some(LogNote::DaysLeft(89))));
        assert!(parse_log("2026-12-11 23:12:26.997: running").is_none());
    }

    #[test]
    fn reads_track_details() {
        let json = r#"{"type":"playback_state","status":"playing",
            "item":{"uri":"spotify:track:1","entity_type":"track","decorations":{
                "identity":{"name":"Song"},
                "visual_identity":{"cover":[{"url":"s","size":"small"},{"url":"l","size":"large"}]},
                "creators":[{"entity":{"decorations":{"identity":{"name":"A"}}}},
                            {"entity":{"decorations":{"identity":{"name":"B"}}}}],
                "playback":{"duration_ms":210000,"content_ratings":[]}}},
            "context":{"uri":"spotify:playlist:1","decorations":{"identity":{"name":"List"}}},
            "options":{"shuffle":false,"repeat":"off","playback_speed":1.0,"modes":{}}}"#;
        let Ok(Event::PlaybackState {
            item,
            context,
            options,
        }) = serde_json::from_str(json)
        else {
            panic!("it should be a playback_state");
        };
        let track = item.to_track();
        assert_eq!(context.uri, "spotify:playlist:1");
        assert_eq!(context.name(), "List");
        assert_eq!(options.repeat, "off");
        assert_eq!(track.name, "Song");
        assert_eq!(track.artist, "A, B");
        assert_eq!(track.cover.as_deref(), Some("l"));
        assert_eq!(track.duration_ms, 210_000);
    }

    #[test]
    fn unknown_events_are_ignored() {
        let event: Event =
            serde_json::from_str(r#"{"type":"something_new","x":1}"#).expect("valid event");
        assert!(matches!(event, Event::Other));
    }
}
