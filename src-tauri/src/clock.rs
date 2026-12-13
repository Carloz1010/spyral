//! The "real radio" clock: every station keeps advancing, whether or not it is being heard.

use std::time::Instant;

use rand::seq::SliceRandom;
use rand::RngExt;
use serde::{Deserialize, Serialize};

#[derive(Clone, Debug, Deserialize, PartialEq, Serialize)]
pub struct Track {
    pub uri: String,
    pub name: String,
    pub artist: String,
    pub cover: Option<String>,
    pub duration_ms: u64,
}

/// A place inside a station: which song, and how far into it.
#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Spot {
    pub index: usize,
    pub position_ms: u64,
}

/// The songs of a station plus one known point in time: "at `anchor`, the station was at `spot`".
/// Everything else is computed from there. `tracks` is never empty and no track has zero duration.
pub struct Timeline {
    tracks: Vec<Track>,
    spot: Spot,
    anchor: Instant,
}

impl Timeline {
    /// Shuffles the songs and starts at a random song and second. Returns `None` without playable songs.
    pub fn start_random(mut tracks: Vec<Track>, now: Instant) -> Option<Self> {
        tracks.retain(|track| track.duration_ms > 0);
        let mut rng = rand::rng();
        tracks.shuffle(&mut rng);
        let first = tracks.first()?;
        let position_ms = rng.random_range(0..first.duration_ms);
        Some(Self {
            tracks,
            spot: Spot {
                index: 0,
                position_ms,
            },
            anchor: now,
        })
    }

    /// The same station after its playlist changed. The song that was playing goes on, even if it
    /// is no longer in the list. Returns `None` without playable songs.
    pub fn with_songs(&self, tracks: Vec<Track>, now: Instant) -> Option<Self> {
        let mut new = Self::start_random(tracks, now)?;
        let spot = self.at(now);
        let song = self.track(spot.index);
        let place = new.tracks.iter().position(|track| track.uri == song.uri);
        let index = place.unwrap_or_else(|| {
            new.tracks.push(song.clone());
            new.tracks.len() - 1
        });
        new.set(Spot { index, ..spot }, now);
        Some(new)
    }

    /// Where the station is at `now`. After the last song it starts over.
    pub fn at(&self, now: Instant) -> Spot {
        let elapsed = now.saturating_duration_since(self.anchor).as_millis();
        let lap: u128 = self.tracks.iter().map(|t| u128::from(t.duration_ms)).sum();
        let mut index = self.spot.index;
        let mut left = (u128::from(self.spot.position_ms) + elapsed) % lap;
        loop {
            let duration = u128::from(self.tracks[index].duration_ms);
            if left < duration {
                return Spot {
                    index,
                    position_ms: u64::try_from(left).unwrap_or(0),
                };
            }
            left -= duration;
            index = self.index_after(index);
        }
    }

    pub fn track(&self, index: usize) -> &Track {
        &self.tracks[index % self.tracks.len()]
    }

    pub fn index_after(&self, index: usize) -> usize {
        (index + 1) % self.tracks.len()
    }

    /// Corrects the clock to what is really sounding.
    pub fn set(&mut self, spot: Spot, now: Instant) {
        self.spot = spot;
        self.anchor = now;
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::time::Duration;

    fn track(name: &str, seconds: u64) -> Track {
        Track {
            uri: format!("spotify:track:{name}"),
            name: name.into(),
            artist: String::new(),
            cover: None,
            duration_ms: seconds * 1000,
        }
    }

    fn station(position_s: u64, now: Instant) -> Timeline {
        Timeline {
            tracks: vec![track("a", 165), track("b", 200), track("c", 100)],
            spot: Spot {
                index: 0,
                position_ms: position_s * 1000,
            },
            anchor: now,
        }
    }

    fn after(timeline: &Timeline, seconds: u64) -> (usize, u64) {
        let spot = timeline.at(timeline.anchor + Duration::from_secs(seconds));
        (spot.index, spot.position_ms / 1000)
    }

    #[test]
    fn the_song_goes_on_when_the_playlist_changes() {
        let now = Instant::now();
        let songs = vec![track("x", 100), track("a", 165), track("y", 100)];
        let changed = station(39, now).with_songs(songs, now).expect("songs");
        let spot = changed.at(now);
        assert_eq!(changed.track(spot.index).name, "a");
        assert_eq!(spot.position_ms, 39_000);

        let others = vec![track("x", 100), track("y", 100)];
        let changed = station(39, now).with_songs(others, now).expect("songs");
        let spot = changed.at(now);
        assert_eq!(changed.track(spot.index).name, "a");
        assert_ne!(changed.track(changed.index_after(spot.index)).name, "b");
    }

    #[test]
    fn same_song_advances_while_away() {
        // Left at 0:39, 15 seconds away.
        assert_eq!(after(&station(39, Instant::now()), 15), (0, 54));
    }

    #[test]
    fn leftover_time_goes_to_the_next_song() {
        // Left at 2:30 of a 2:45 song, 30 seconds away.
        assert_eq!(after(&station(150, Instant::now()), 30), (1, 15));
    }

    #[test]
    fn several_songs_can_pass() {
        assert_eq!(after(&station(150, Instant::now()), 15 + 200 + 7), (2, 7));
    }

    #[test]
    fn song_boundary_belongs_to_the_next_song() {
        assert_eq!(after(&station(150, Instant::now()), 15), (1, 0));
    }

    #[test]
    fn playlist_repeats_for_ever() {
        let timeline = station(0, Instant::now());
        let lap = 165 + 200 + 100;
        assert_eq!(after(&timeline, lap), (0, 0));
        assert_eq!(after(&timeline, lap * 1000 + 170), (1, 5));
    }

    #[test]
    fn lap_is_right_when_starting_in_the_last_song() {
        let now = Instant::now();
        let mut timeline = station(0, now);
        timeline.set(
            Spot {
                index: 2,
                position_ms: 90_000,
            },
            now,
        );
        assert_eq!(after(&timeline, 20), (0, 10));
        assert_eq!(after(&timeline, 465), (2, 90));
    }

    #[test]
    fn random_start_is_always_inside_the_song() {
        for _ in 0..500 {
            let now = Instant::now();
            let timeline = Timeline::start_random(vec![track("a", 3), track("b", 5)], now)
                .expect("there are songs");
            let spot = timeline.at(now);
            assert_eq!(spot.index, 0);
            assert!(spot.position_ms < timeline.track(0).duration_ms);
        }
    }

    #[test]
    fn no_playable_songs_means_no_station() {
        assert!(Timeline::start_random(vec![track("a", 0)], Instant::now()).is_none());
        assert!(Timeline::start_random(Vec::new(), Instant::now()).is_none());
    }
}
