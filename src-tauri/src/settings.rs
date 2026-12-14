//! What the person chose in the settings window, kept in `settings.json` in the data folder.

use std::path::{Path, PathBuf};
use std::sync::Mutex;

use serde::{Deserialize, Serialize};

use crate::config;

/// How many volume points each press moves, to choose from.
pub const VOLUME_STEPS: [u8; 3] = [2, 5, 10];
const DEFAULT_VOLUME_STEP: u8 = 5;
const FILE: &str = "settings.json";

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Settings {
    /// "Tab" or "F1" to "F12".
    pub key: String,
    pub volume_step: u8,
    /// Empty until the person pastes the one of their app in Spotify's dashboard.
    pub client_id: String,
    /// Stations play while the person goes through them, without letting go of the key.
    pub live_tuning: bool,
}

impl Settings {
    /// What is saved; anything missing or wrong takes the value of `stations.json` or the default.
    pub fn load(folder: Option<&Path>, default_key: &str) -> Self {
        let defaults = Self {
            key: default_key.to_owned(),
            volume_step: DEFAULT_VOLUME_STEP,
            client_id: String::new(),
            live_tuning: true,
        };
        let saved = folder
            .and_then(|folder| std::fs::read_to_string(folder.join(FILE)).ok())
            .and_then(|text| serde_json::from_str::<serde_json::Value>(&text).ok());
        let Some(saved) = saved else {
            return defaults;
        };
        let key = saved["key"]
            .as_str()
            .filter(|key| config::key_code(key).is_some())
            .map_or(defaults.key, str::to_owned);
        let volume_step = saved["volumeStep"]
            .as_u64()
            .and_then(|step| u8::try_from(step).ok())
            .filter(|step| VOLUME_STEPS.contains(step))
            .unwrap_or(defaults.volume_step);
        let client_id = saved["clientId"].as_str().unwrap_or_default().to_owned();
        let live_tuning = saved["liveTuning"]
            .as_bool()
            .unwrap_or(defaults.live_tuning);
        Self {
            key,
            volume_step,
            client_id,
            live_tuning,
        }
    }

    pub fn save(&self, folder: Option<&Path>) -> Result<(), String> {
        let folder: PathBuf = folder.ok_or("no data folder")?.to_owned();
        std::fs::create_dir_all(&folder).map_err(|e| e.to_string())?;
        let text = serde_json::to_string_pretty(self).map_err(|e| e.to_string())?;
        std::fs::write(folder.join(FILE), text).map_err(|e| e.to_string())
    }
}

/// The saved settings and where they live.
pub struct Saved {
    pub settings: Mutex<Settings>,
    pub folder: Option<PathBuf>,
}

impl Saved {
    pub fn change(&self, edit: impl FnOnce(&mut Settings)) -> Result<(), String> {
        let mut settings = self
            .settings
            .lock()
            .map_err(|_| "settings unavailable".to_owned())?;
        let mut changed = settings.clone();
        edit(&mut changed);
        changed.save(self.folder.as_deref())?;
        *settings = changed;
        Ok(())
    }

    /// How many points each press of the arrows moves the volume.
    pub fn volume_step(&self) -> u8 {
        self.settings
            .lock()
            .map_or(DEFAULT_VOLUME_STEP, |settings| settings.volume_step)
    }

    pub fn live_tuning(&self) -> bool {
        self.settings
            .lock()
            .map_or(true, |settings| settings.live_tuning)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn folder(test: &str) -> PathBuf {
        let folder = std::env::temp_dir().join(format!("spyral-settings-{test}"));
        let _ = std::fs::remove_dir_all(&folder);
        folder
    }

    #[test]
    fn without_a_file_it_uses_the_defaults() {
        let folder = folder("none");
        let settings = Settings::load(Some(&folder), "Tab");
        assert_eq!(settings.key, "Tab");
        assert_eq!(settings.volume_step, 5);
        assert!(settings.live_tuning);
    }

    #[test]
    fn what_is_saved_comes_back() {
        let folder = folder("saved");
        let chosen = Settings {
            key: "F9".into(),
            volume_step: 10,
            client_id: "0123456789abcdef0123456789abcdef".into(),
            live_tuning: false,
        };
        chosen.save(Some(&folder)).unwrap();
        assert_eq!(Settings::load(Some(&folder), "Tab"), chosen);
    }

    #[test]
    fn wrong_values_are_replaced_one_by_one() {
        let folder = folder("wrong");
        std::fs::create_dir_all(&folder).unwrap();
        std::fs::write(folder.join(FILE), r#"{"key":"Q","volumeStep":5}"#).unwrap();
        let settings = Settings::load(Some(&folder), "Tab");
        assert_eq!((settings.key.as_str(), settings.volume_step), ("Tab", 5));
        std::fs::write(folder.join(FILE), r#"{"key":"F2","volumeStep":7}"#).unwrap();
        let settings = Settings::load(Some(&folder), "Tab");
        assert_eq!((settings.key.as_str(), settings.volume_step), ("F2", 5));
    }
}
