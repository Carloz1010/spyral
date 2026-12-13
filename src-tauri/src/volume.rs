//! Remembers the volume the person chose, also between one day and the next.
//!
//! When changing station the radio lowers and raises the volume little by little, and Soloist
//! reports those steps the same way as the changes made by the person. This file tells them apart.

use std::collections::VecDeque;
use std::path::PathBuf;
use std::time::{Duration, Instant};

use serde_json::{json, Value};

/// Spotify stores the volume in its own scale, so 37 can come back as 36.
const ROUNDING: u8 = 1;
const RISE: Duration = Duration::from_millis(800);
/// Time between two steps of a fade. More steps would not sound smoother.
pub const STEP: Duration = Duration::from_millis(25);

pub struct Volume {
    chosen: u8,
    /// The last volume known: ordered by the radio or by the person.
    level: u8,
    /// Volumes ordered by the radio that Soloist has not reported yet.
    ordered: VecDeque<u8>,
    rise: Option<Rise>,
    file: Option<PathBuf>,
}

struct Rise {
    start: Instant,
    last_step: Instant,
}

impl Volume {
    /// `default` is only used until the person moves the volume for the first time.
    pub fn load(default: u8, file: Option<PathBuf>) -> Self {
        let saved = file
            .as_ref()
            .and_then(|file| std::fs::read_to_string(file).ok())
            .and_then(|text| text.trim().parse().ok())
            .filter(|volume| (1..=100).contains(volume));
        Self {
            chosen: saved.unwrap_or(default),
            level: 0,
            ordered: VecDeque::new(),
            rise: None,
            file,
        }
    }

    /// A new Soloist always starts in silence.
    pub fn on_new_soloist(&mut self) {
        self.level = 0;
        self.ordered.clear();
        self.rise = None;
    }

    pub fn level(&self) -> u8 {
        self.level
    }

    /// The volume the person wants to hear.
    pub fn chosen(&self) -> u8 {
        self.chosen
    }

    pub fn is_rising(&self) -> bool {
        self.rise.is_some()
    }

    /// The person chose a volume in Spyral. It is remembered; the radio decides when to send it.
    pub fn pick(&mut self, volume: u8) {
        self.choose(volume.min(100));
    }

    /// Returns the command that changes the volume without touching what the person chose.
    pub fn set(&mut self, volume: u8) -> Value {
        if volume != self.level {
            self.level = volume;
            self.ordered.push_back(volume);
        }
        json!({"type": "command", "command": "set_volume", "volume": volume})
    }

    pub fn mute(&mut self) -> Value {
        self.rise = None;
        self.set(0)
    }

    /// Goes back to the chosen volume at once.
    pub fn restore(&mut self) -> Value {
        self.rise = None;
        self.set(self.chosen)
    }

    /// Goes back to the chosen volume little by little, with `next_rise`.
    pub fn start_rise(&mut self, now: Instant) {
        self.rise = Some(Rise {
            start: now,
            last_step: now,
        });
    }

    /// Returns a command when it is time for the next step.
    pub fn next_rise(&mut self, now: Instant) -> Option<Value> {
        let rise = self.rise.as_mut()?;
        let done = now.saturating_duration_since(rise.start).as_secs_f32() / RISE.as_secs_f32();
        if done >= 1.0 {
            return Some(self.restore());
        }
        if now.saturating_duration_since(rise.last_step) < STEP {
            return None;
        }
        rise.last_step = now;
        let next = (f32::from(self.chosen) * done).round() as u8;
        (next != self.level).then(|| self.set(next))
    }

    /// Soloist reported a new volume: ours, or the person's.
    pub fn on_changed(&mut self, volume: u8) {
        let is_near = |other: u8| other.abs_diff(volume) <= ROUNDING;
        // Reports come in order, though some may be missing.
        if let Some(index) = self.ordered.iter().position(|other| is_near(*other)) {
            self.ordered.drain(..=index);
            if is_near(self.level) && self.ordered.iter().all(|other| is_near(*other)) {
                self.ordered.clear();
            }
            return;
        }
        // A silence reported while rising is the one before the rise, never a choice: taking it
        // for one would leave the radio without sound.
        if is_near(self.level) || (volume == 0 && self.rise.is_some()) {
            return;
        }
        self.level = volume;
        self.choose(volume);
    }

    fn choose(&mut self, volume: u8) {
        if volume == self.chosen {
            return;
        }
        self.chosen = volume;
        // A mute lasts until the app closes: opening it without sound would look like a failure.
        if let Some(file) = self.file.as_ref().filter(|_| volume > 0) {
            if let Some(folder) = file.parent() {
                let _ = std::fs::create_dir_all(folder);
            }
            // Without the file the radio works the same, it only forgets the volume on closing.
            let _ = std::fs::write(file, volume.to_string());
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// Lowers and raises the volume like a station change. `report` is what Soloist says about
    /// each step. Returns every volume ordered.
    fn change_station(volume: &mut Volume, report: impl Fn(u8) -> u8) -> Vec<u8> {
        let mut steps = Vec::new();
        let from = volume.level();
        for next in (0..4).rev().map(|part| from / 4 * part) {
            // Soloist only reports real changes.
            if next != volume.level() {
                volume.set(next);
                steps.push(next);
            }
        }
        let mut now = Instant::now();
        volume.start_rise(now);
        while volume.rise.is_some() {
            now += Duration::from_millis(20);
            if volume.next_rise(now).is_some() {
                steps.push(volume.level());
            }
        }
        // All the reports arrive late, when the change is over.
        for step in &steps {
            volume.on_changed(report(*step));
        }
        steps
    }

    fn playing_at(default: u8) -> Volume {
        let mut volume = Volume::load(default, None);
        change_station(&mut volume, |v| v);
        assert_eq!((volume.chosen, volume.level), (default, default));
        volume
    }

    #[test]
    fn the_chosen_volume_survives_station_changes() {
        let mut volume = playing_at(50);
        for chosen in [80, 15, 100, 3, 1, 50] {
            volume.on_changed(chosen);
            for _ in 0..3 {
                change_station(&mut volume, |v| v);
                assert_eq!((volume.chosen, volume.level), (chosen, chosen));
            }
        }
    }

    #[test]
    fn it_rises_little_by_little() {
        let mut volume = playing_at(60);
        let steps = change_station(&mut volume, |v| v);
        let silence = steps.iter().position(|step| *step == 0).expect("a silence");
        let rise = &steps[silence + 1..];
        assert!(rise.len() > 15);
        assert!(rise.windows(2).all(|pair| pair[0] < pair[1]));
        assert!(rise[0] < 5);
        assert_eq!(rise.last(), Some(&60));
    }

    #[test]
    fn rounding_does_not_move_the_volume() {
        let mut volume = playing_at(37);
        for _ in 0..20 {
            change_station(&mut volume, |v| v.saturating_sub(1));
        }
        assert_eq!((volume.chosen, volume.level), (37, 37));
    }

    #[test]
    fn missing_reports_do_not_hide_a_later_choice() {
        let mut volume = playing_at(50);
        volume.set(20);
        volume.mute();
        volume.set(49);
        volume.restore();
        volume.on_changed(50);
        for chosen in [80, 50, 20, 0, 50] {
            volume.on_changed(chosen);
            assert_eq!(volume.chosen, chosen);
        }
    }

    #[test]
    fn muting_by_hand_is_respected() {
        let mut volume = playing_at(50);
        volume.on_changed(0);
        change_station(&mut volume, |v| v);
        assert_eq!((volume.chosen, volume.level), (0, 0));
        volume.on_changed(30);
        change_station(&mut volume, |v| v);
        assert_eq!((volume.chosen, volume.level), (30, 30));
    }

    #[test]
    fn changes_made_in_silence_or_while_rising_also_count() {
        let mut volume = playing_at(50);
        volume.mute();
        volume.on_changed(0);
        volume.on_changed(70);
        assert_eq!(volume.restore()["volume"], 70);

        let start = Instant::now();
        volume.mute();
        volume.on_changed(0);
        volume.start_rise(start);
        volume.next_rise(start + RISE / 2);
        volume.on_changed(35);
        assert_eq!(volume.chosen, 70, "35 is our own step");
        volume.on_changed(20);
        volume.next_rise(start + RISE);
        assert_eq!((volume.chosen, volume.level), (20, 20));
    }

    #[test]
    fn it_is_remembered_after_closing_but_silence_is_not() {
        let file = std::env::temp_dir().join(format!("radio-volume-{}", std::process::id()));
        let mut volume = Volume::load(50, Some(file.clone()));
        volume.restore();
        volume.on_changed(50);
        volume.on_changed(65);
        volume.on_changed(0);
        assert_eq!(Volume::load(50, Some(file.clone())).chosen, 65);
        std::fs::write(&file, "999").expect("temporary file");
        assert_eq!(Volume::load(50, Some(file.clone())).chosen, 50);
        let _ = std::fs::remove_file(file);
    }
}
