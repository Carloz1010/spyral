//! Reads `stations.json`, and the person's own list of stations when they changed it.

use std::path::Path;

use serde::{Deserialize, Serialize};
use windows_sys::Win32::UI::Input::KeyboardAndMouse::{VK_F1, VK_TAB};

/// The person's own stations, in the data folder: updates never touch it.
const OWN_FILE: &str = "stations.json";
const MAX_STATIONS: usize = 40;
const MAX_NAME: usize = 200;

#[derive(Clone, Debug, Deserialize, PartialEq, Serialize)]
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
    check_stations(&config.stations)?;
    Ok(config)
}

/// A playlist of Spotify, written as Soloist wants it: `spotify:playlist:` and its 22 letters.
fn is_playlist(uri: &str) -> bool {
    uri.strip_prefix("spotify:playlist:")
        .is_some_and(|id| id.len() == 22 && id.chars().all(|c| c.is_ascii_alphanumeric()))
}

/// At least one station, each a different playlist with a name.
pub fn check_stations(stations: &[StationConfig]) -> Result<(), String> {
    if stations.is_empty() {
        return Err("there are no stations".into());
    }
    if stations.len() > MAX_STATIONS {
        return Err(format!("more than {MAX_STATIONS} stations"));
    }
    for (index, station) in stations.iter().enumerate() {
        if !is_playlist(&station.uri) {
            return Err(format!(
                "station '{}' needs a spotify:playlist: uri",
                station.name
            ));
        }
        let name = station.name.trim();
        if name.is_empty() || name.chars().count() > MAX_NAME {
            return Err(format!("station {} needs a name", index + 1));
        }
        if stations[..index].iter().any(|s| s.uri == station.uri) {
            return Err(format!("station '{}' is repeated", station.name));
        }
    }
    Ok(())
}

/// The person's own list, or `None` to use the one of `stations.json`.
pub fn load_own(folder: Option<&Path>) -> Option<Vec<StationConfig>> {
    let text = std::fs::read_to_string(folder?.join(OWN_FILE)).ok()?;
    let stations: Vec<StationConfig> = serde_json::from_str(&text).ok()?;
    check_stations(&stations).ok()?;
    Some(stations)
}

pub fn save_own(folder: Option<&Path>, stations: &[StationConfig]) -> Result<(), String> {
    check_stations(stations)?;
    let folder = folder.ok_or("no data folder")?;
    std::fs::create_dir_all(folder).map_err(|e| e.to_string())?;
    let text = serde_json::to_string_pretty(stations).map_err(|e| e.to_string())?;
    std::fs::write(folder.join(OWN_FILE), text).map_err(|e| e.to_string())
}

/// Back to the stations of `stations.json`.
pub fn forget_own(folder: Option<&Path>) -> Result<(), String> {
    let folder = folder.ok_or("no data folder")?;
    match std::fs::remove_file(folder.join(OWN_FILE)) {
        Ok(()) => Ok(()),
        Err(e) if e.kind() == std::io::ErrorKind::NotFound => Ok(()),
        Err(e) => Err(e.to_string()),
    }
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
        let playlist = "spotify:playlist:37i9dQZF1DX10zKzsJ2jva";
        assert!(file("F12", 50, playlist).is_ok());
        assert!(file("F13", 50, playlist).is_err());
        assert!(file("A", 50, playlist).is_err());
        assert!(file("Tab", 101, playlist).is_err());
        assert!(file("Tab", 50, "https://x").is_err());
    }

    fn station(name: &str, id: &str) -> StationConfig {
        StationConfig {
            name: name.into(),
            uri: format!("spotify:playlist:{id}"),
        }
    }

    #[test]
    fn own_stations_are_checked() {
        let good = "37i9dQZF1DX10zKzsJ2jva";
        let other = "37i9dQZF1DXcBWIGoYBM5M";
        assert!(check_stations(&[station("A", good), station("B", other)]).is_ok());
        assert!(check_stations(&[]).is_err());
        assert!(check_stations(&[station("A", "short")]).is_err());
        assert!(check_stations(&[station("A", "37i9dQZF1DX10zKzsJ2j?a")]).is_err());
        assert!(check_stations(&[station("  ", good)]).is_err());
        assert!(check_stations(&[station("A", good), station("B", good)]).is_err());
        let many: Vec<_> = (0..41).map(|i| station(&i.to_string(), good)).collect();
        assert!(check_stations(&many).is_err());
    }

    #[test]
    fn own_stations_are_saved_and_forgotten() {
        let folder = std::env::temp_dir().join(format!("spyral-own-{}", std::process::id()));
        let list = vec![station("A", "37i9dQZF1DX10zKzsJ2jva")];
        assert_eq!(load_own(Some(&folder)), None);
        save_own(Some(&folder), &list).expect("saved");
        assert_eq!(load_own(Some(&folder)), Some(list));
        std::fs::write(folder.join(OWN_FILE), "[]").expect("written");
        assert_eq!(load_own(Some(&folder)), None);
        forget_own(Some(&folder)).expect("forgotten");
        forget_own(Some(&folder)).expect("nothing to forget");
        assert_eq!(load_own(Some(&folder)), None);
        let _ = std::fs::remove_dir_all(&folder);
    }
}
