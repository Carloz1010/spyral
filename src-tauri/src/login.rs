//! Connects Spyral with the Spotify Web API, which saves songs in Liked Songs (Soloist cannot).
//! Spotify's guide: https://developer.spotify.com/documentation/web-api/tutorials/code-pkce-flow
//!
//! The interface prepares the request and talks to Spotify; this file only does what a web page
//! cannot: receive Spotify's answer on this PC, open the browser and keep the permission safe.

use std::io::{BufRead, BufReader, Write};
use std::net::{Ipv4Addr, TcpListener};
use std::sync::Mutex;
use std::time::{Duration, Instant};

/// Where the permission lives in Windows' Credential Manager.
const CREDENTIAL: &str = "spyral/spotify";
/// The person has this long to accept in the browser.
const LOGIN_TIMEOUT: Duration = Duration::from_secs(5 * 60);
const AUTHORIZE: &str = "https://accounts.spotify.com/authorize?";
const DASHBOARD: &str = "https://developer.spotify.com/dashboard";
/// The user agreement and privacy policy, as published in the repository.
const TERMS_PAGE: &str = "https://github.com/Carloz1010/spyral/blob/main/src-tauri/terms.txt";
const CREATE_NO_WINDOW: u32 = 0x0800_0000;
const ANSWER_PAGE: &str = "<!DOCTYPE html><html lang=\"es\"><meta charset=\"utf-8\"><title>Spyral</title>\
<body style=\"font-family:system-ui;background:#16161a;color:#fff;display:grid;place-items:center;height:90vh\">\
<p>Listo. Ya puedes cerrar esta pestaña y volver a Spyral.</p></body></html>";

/// The door Spotify knocks on once the person accepts. Only one at a time.
#[derive(Default)]
pub struct Login(Mutex<Option<TcpListener>>);

/// Opens the door on 127.0.0.1 and returns its port, which goes in the request to Spotify.
#[tauri::command]
pub fn login_port(login: tauri::State<'_, Login>) -> Result<u16, String> {
    let listener = TcpListener::bind((Ipv4Addr::LOCALHOST, 0)).map_err(|e| e.to_string())?;
    let port = listener.local_addr().map_err(|e| e.to_string())?.port();
    let mut door = login.0.lock().map_err(|_| "login unavailable".to_owned())?;
    *door = Some(listener);
    Ok(port)
}

/// Waits for Spotify's answer and returns what came after "?": the code, or why there is none.
#[tauri::command]
pub async fn login_wait(login: tauri::State<'_, Login>) -> Result<String, String> {
    let listener = login
        .0
        .lock()
        .map_err(|_| "login unavailable".to_owned())?
        .take()
        .ok_or("no login started")?;
    tauri::async_runtime::spawn_blocking(move || wait_answer(&listener))
        .await
        .map_err(|e| e.to_string())?
}

fn wait_answer(listener: &TcpListener) -> Result<String, String> {
    listener.set_nonblocking(true).map_err(|e| e.to_string())?;
    let end = Instant::now() + LOGIN_TIMEOUT;
    while Instant::now() < end {
        let Ok((stream, _)) = listener.accept() else {
            std::thread::sleep(Duration::from_millis(100));
            continue;
        };
        stream.set_nonblocking(false).map_err(|e| e.to_string())?;
        stream
            .set_read_timeout(Some(Duration::from_secs(5)))
            .map_err(|e| e.to_string())?;
        let mut first_line = String::new();
        let mut reader = BufReader::new(&stream);
        if reader.read_line(&mut first_line).is_err() {
            continue;
        }
        // "GET /callback?code=...&state=... HTTP/1.1". Anything else (a browser asking for an
        // icon, for example) is not the answer.
        let Some(query) = first_line
            .strip_prefix("GET /callback?")
            .and_then(|rest| rest.split(' ').next())
        else {
            continue;
        };
        let query = query.to_owned();
        let mut stream = reader.into_inner();
        let reply = format!(
            "HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{ANSWER_PAGE}",
            ANSWER_PAGE.len()
        );
        // The person already accepted: a failed reply only leaves the tab without a message.
        let _ = stream.write_all(reply.as_bytes());
        return Ok(query);
    }
    Err("timeout".into())
}

/// The only pages Spyral opens: Spotify's authorization, the developer dashboard, Soloist's download
/// and key pages, and Spyral's own user agreement.
fn can_open(url: &str) -> bool {
    let known = [
        DASHBOARD,
        TERMS_PAGE,
        crate::soloist::DOWNLOAD_PAGE,
        crate::soloist::KEY_PAGE,
    ];
    url.starts_with(AUTHORIZE) || known.contains(&url)
}

/// Opens one of the pages `can_open` allows in the browser.
#[tauri::command]
pub fn open_spotify_page(url: String) -> Result<(), String> {
    if !can_open(&url) {
        return Err("not a page Spyral opens".into());
    }
    use std::os::windows::process::CommandExt;
    std::process::Command::new("rundll32.exe")
        .args(["url.dll,FileProtocolHandler", &url])
        .creation_flags(CREATE_NO_WINDOW)
        .spawn()
        .map(|_| ())
        .map_err(|e| e.to_string())
}

fn entry() -> Result<keyring::Entry, String> {
    keyring::Entry::new_with_target(CREDENTIAL, "spotify", "spotify").map_err(|e| e.to_string())
}

/// The saved permission (Spotify calls it a refresh token), or nothing if there is none.
#[tauri::command]
pub fn spotify_token() -> Option<String> {
    entry().ok()?.get_password().ok()
}

#[tauri::command]
pub fn save_spotify_token(token: String) -> Result<(), String> {
    entry()?.set_password(&token).map_err(|e| e.to_string())
}

#[tauri::command]
pub fn forget_spotify_token() -> Result<(), String> {
    match entry()?.delete_credential() {
        Ok(()) | Err(keyring::Error::NoEntry) => Ok(()),
        Err(e) => Err(e.to_string()),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn only_known_pages_open() {
        assert!(can_open(DASHBOARD));
        assert!(can_open(TERMS_PAGE));
        assert!(can_open("https://accounts.spotify.com/authorize?client_id=x"));
        assert!(!can_open("https://example.com/"));
        assert!(!can_open("https://github.com/Carloz1010/spyral/blob/main/src-tauri/terms.txt?x"));
    }
}
