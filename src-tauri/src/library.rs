//! Remembers the name and songs of every playlist, so the radio does not have to read them all
//! from Spotify before it can be used.

use std::path::PathBuf;
use std::time::{Duration, SystemTime, UNIX_EPOCH};

use serde::{Deserialize, Serialize};

use crate::clock::Track;

/// Playlists are read again once a day. A little less, so that someone who opens the radio at
/// the same time every day does not skip one.
const A_DAY: Duration = Duration::from_secs(20 * 60 * 60);

#[derive(Clone, Debug, Deserialize, PartialEq, Serialize)]
pub struct Playlist {
    pub uri: String,
    /// Empty when Spotify did not say it.
    pub name: String,
    pub tracks: Vec<Track>,
    /// When it was read from Spotify, in seconds since 1970.
    #[serde(default)]
    pub read_at: u64,
}

impl Playlist {
    /// One just read from Spotify.
    pub fn new(uri: String, name: String, tracks: Vec<Track>) -> Self {
        Self {
            uri,
            name,
            tracks,
            read_at: now(),
        }
    }

    pub fn is_old(&self) -> bool {
        now().saturating_sub(self.read_at) > A_DAY.as_secs()
    }

    /// Whether both have the same songs, in any order: Soloist gives them shuffled.
    pub fn has_same_songs(&self, tracks: &[Track]) -> bool {
        self.tracks.len() == tracks.len()
            && self
                .tracks
                .iter()
                .all(|track| tracks.iter().any(|t| t.uri == track.uri))
    }
}

/// Zero if the clock of the PC is wrong: then the playlists are simply read again.
fn now() -> u64 {
    let since = SystemTime::now().duration_since(UNIX_EPOCH);
    since.map_or(0, |since| since.as_secs())
}

pub struct Library {
    playlists: Vec<Playlist>,
    file: Option<PathBuf>,
}

impl Library {
    /// A missing or damaged file only means reading the playlists again.
    pub fn load(file: Option<PathBuf>) -> Self {
        let playlists = file
            .as_ref()
            .and_then(|file| std::fs::read_to_string(file).ok())
            .and_then(|text| serde_json::from_str(&text).ok())
            .unwrap_or_default();
        Self { playlists, file }
    }

    pub fn find(&self, uri: &str) -> Option<&Playlist> {
        self.playlists.iter().find(|p| p.uri == uri)
    }

    /// Saves what was just read from Spotify.
    pub fn put(&mut self, playlist: Playlist) {
        self.playlists.retain(|p| p.uri != playlist.uri);
        self.playlists.push(playlist);
        self.save();
    }

    /// Leaves a playlist that did not answer for another day.
    pub fn postpone(&mut self, uri: &str) {
        if let Some(playlist) = self.playlists.iter_mut().find(|p| p.uri == uri) {
            playlist.read_at = now();
            self.save();
        }
    }

    /// Forgets the playlists that are no longer a station.
    pub fn keep_only(&mut self, uris: &[&str]) {
        self.playlists.retain(|p| uris.contains(&p.uri.as_str()));
    }

    fn save(&self) {
        let Some(file) = &self.file else {
            return;
        };
        // If it cannot be saved, the next time the radio only takes longer to open.
        if let Some(folder) = file.parent() {
            let _ = std::fs::create_dir_all(folder);
        }
        if let Ok(text) = serde_json::to_string(&self.playlists) {
            let _ = std::fs::write(file, text);
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn playlist(uri: &str, songs: &[&str]) -> Playlist {
        let track = |name: &&str| Track {
            uri: format!("spotify:track:{name}"),
            name: (*name).into(),
            artist: String::new(),
            cover: None,
            duration_ms: 1000,
        };
        Playlist {
            uri: uri.into(),
            name: format!("List {uri}"),
            tracks: songs.iter().map(track).collect(),
            read_at: 0,
        }
    }

    #[test]
    fn it_remembers_after_closing() {
        let file = std::env::temp_dir().join(format!("library-{}.json", std::process::id()));
        let mut library = Library::load(Some(file.clone()));
        library.put(playlist("a", &["1", "2"]));
        library.put(playlist("b", &["3"]));
        library.put(playlist("a", &["1", "4"]));
        library.put(playlist("old", &["5"]));
        library.keep_only(&["a", "b"]);
        library.put(playlist("b", &["3"]));

        library.postpone("b");

        let again = Library::load(Some(file.clone()));
        assert_eq!(again.find("a"), Some(&playlist("a", &["1", "4"])));
        assert!(again.find("a").is_some_and(Playlist::is_old));
        assert!(!again.find("b").is_some_and(Playlist::is_old));
        assert_eq!(again.find("old"), None);

        std::fs::write(&file, "{ damaged").expect("a file");
        assert_eq!(Library::load(Some(file.clone())).find("a"), None);
        let _ = std::fs::remove_file(file);
    }

    #[test]
    fn a_playlist_gets_old_after_a_day() {
        let mut list = Playlist::new("a".into(), String::new(), Vec::new());
        assert!(!list.is_old());
        list.read_at -= A_DAY.as_secs() + 60;
        assert!(list.is_old());
    }

    #[test]
    fn the_order_of_the_songs_does_not_matter() {
        let list = playlist("a", &["1", "2"]);
        assert!(list.has_same_songs(&playlist("a", &["2", "1"]).tracks));
        assert!(!list.has_same_songs(&playlist("a", &["2", "3"]).tracks));
        assert!(!list.has_same_songs(&playlist("a", &["1"]).tracks));
    }
}
