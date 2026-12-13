//! Reads `stations.json`.

use std::path::Path;

use serde::Deserialize;
use windows_sys::Win32::UI::Input::KeyboardAndMouse::{VK_F1, VK_TAB};

#[derive(Clone, Debug, Deserialize)]
pub struct StationConfig {
    pub name: String,
    pub uri: String,
}

#[derive(Clone, Debug, Deserialize)]
pub struct Config {
    /// Opens the selector while pressed: "Tab" or "F1" to "F12".
    pub key: String,
    /// Only for the first time: later the radio remembers the one the person chose.
    pub volume: u8,
    pub stations: Vec<StationConfig>,
}

impl Config {
    /// The Windows code of `key`.
    pub fn key_code(&self) -> Option<u16> {
        key_code(&self.key)
    }
}

/// The Windows code of a selector key: "Tab" or "F1" to "F12". The arrows and the letters are
/// left out because they are used while the selector is open.
pub fn key_code(key: &str) -> Option<u16> {
    if key.eq_ignore_ascii_case("tab") {
        return Some(VK_TAB);
    }
    let number: u16 = key.strip_prefix(['F', 'f'])?.parse().ok()?;
    (1..=12).contains(&number).then(|| VK_F1 + number - 1)
}

pub fn load(path: &Path) -> Result<Config, String> {
    let text = std::fs::read_to_string(path).map_err(|e| e.to_string())?;
    parse(&text)
}

fn parse(text: &str) -> Result<Config, String> {
    let config: Config = serde_json::from_str(text).map_err(|e| e.to_string())?;
    if config.stations.is_empty() {
        return Err("there are no stations".into());
    }
    if config.key_code().is_none() {
        return Err(format!("key '{}' is not Tab or F1 to F12", config.key));
    }
    if config.volume > 100 {
        return Err("volume must be between 0 and 100".into());
    }
    if let Some(bad) = config
        .stations
        .iter()
        .find(|s| !s.uri.starts_with("spotify:playlist:"))
    {
        return Err(format!(
            "station '{}' needs a spotify:playlist: uri",
            bad.name
        ));
    }
    Ok(config)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn project_stations_file_is_valid() {
        let config = parse(include_str!("../../stations.json")).expect("valid stations.json");
        assert_eq!(config.stations.len(), 11);
        assert_eq!(config.key_code(), Some(VK_TAB));
    }

    #[test]
    fn bad_files_are_rejected() {
        assert!(parse("{").is_err());
        assert!(parse(r#"{"key":"Tab","volume":50,"stations":[]}"#).is_err());
        let file = |key: &str, volume: u8, uri: &str| {
            parse(&format!(
                r#"{{"key":"{key}","volume":{volume},"stations":[{{"name":"A","uri":"{uri}"}}]}}"#
            ))
        };
        let playlist = "spotify:playlist:x";
        assert!(file("F12", 50, playlist).is_ok());
        assert!(file("F13", 50, playlist).is_err());
        assert!(file("A", 50, playlist).is_err());
        assert!(file("Tab", 101, playlist).is_err());
        assert!(file("Tab", 50, "https://x").is_err());
    }
}
