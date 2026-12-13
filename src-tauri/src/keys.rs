//! Decides what each key press means. It knows nothing about Windows, so it can be tested alone.
//! Only the selector key, the four arrows, A, R and Q ever reach it, and nothing is stored or logged.

use std::time::{Duration, Instant};

const HOLD_TO_OPEN: Duration = Duration::from_secs(1);

#[derive(Clone, Copy, Debug, PartialEq)]
pub enum Key {
    Selector,
    /// Only does something while the selector is open; otherwise it reaches the active app.
    Control(Control),
}

#[derive(Clone, Copy, Debug, PartialEq)]
pub enum Control {
    Left,
    Right,
    Down,
    Up,
    /// The A key.
    TurnOff,
    /// The R key.
    Refresh,
    /// The Q key.
    Like,
}

/// What the person asked for.
#[derive(Clone, Copy, Debug, PartialEq)]
pub enum Signal {
    Open,
    Left,
    Right,
    VolumeUp,
    VolumeDown,
    /// Save the song being heard in the person's Liked Songs.
    Like,
    TurnOff,
    /// Read the playlists from Spotify again.
    Refresh,
    /// The selector key was released: tune what is selected.
    Accept,
    /// Windows hid the release from us (for example, the PC was locked): change nothing.
    Cancel,
}

#[derive(Debug, Default, PartialEq)]
pub struct Reaction {
    /// Whether the active app must not receive this key press.
    pub swallow: bool,
    pub signal: Option<Signal>,
}

#[derive(Clone, Copy, PartialEq)]
enum Hold {
    Up,
    Waiting(Instant),
    Open,
    /// Still pressed after turning the radio off.
    Done,
    /// Pressed together with Alt, Ctrl, Shift or Win: not ours.
    Ignored,
}

/// Who got the press of a control key. Its release has to go to the same place.
#[derive(Clone, Copy, PartialEq)]
enum Owner {
    Nobody,
    ActiveApp,
    Radio,
}

pub struct Keys {
    hold: Hold,
    controls: [Owner; 7],
}

impl Keys {
    pub const fn new() -> Self {
        Self {
            hold: Hold::Up,
            controls: [Owner::Nobody; 7],
        }
    }

    pub fn is_idle(&self) -> bool {
        self.hold == Hold::Up
    }

    pub fn on_key(&mut self, key: Key, down: bool, modifiers: bool, now: Instant) -> Reaction {
        match key {
            Key::Selector => self.on_selector_key(down, modifiers, now),
            Key::Control(control) => self.on_control(control, down),
        }
    }

    /// The first press always reaches the active app, so a short tap works as usual.
    /// Only the automatic repeats of a long press are swallowed.
    fn on_selector_key(&mut self, down: bool, modifiers: bool, now: Instant) -> Reaction {
        if !down {
            let was_open = self.hold == Hold::Open;
            self.hold = Hold::Up;
            return Reaction {
                swallow: false,
                signal: was_open.then_some(Signal::Accept),
            };
        }
        if self.hold == Hold::Up {
            self.hold = if modifiers {
                Hold::Ignored
            } else {
                Hold::Waiting(now)
            };
            return Reaction::default();
        }
        Reaction {
            swallow: self.hold != Hold::Ignored,
            signal: None,
        }
    }

    fn on_control(&mut self, control: Control, down: bool) -> Reaction {
        let open = self.hold == Hold::Open;
        let owner = &mut self.controls[control as usize];
        if !down {
            let swallow = *owner == Owner::Radio;
            *owner = Owner::Nobody;
            return Reaction {
                swallow,
                signal: None,
            };
        }
        if *owner != Owner::Nobody {
            // An automatic repeat: one press moves one station or one volume step.
            return Reaction {
                swallow: *owner == Owner::Radio,
                signal: None,
            };
        }
        if !open {
            *owner = Owner::ActiveApp;
            return Reaction::default();
        }
        *owner = Owner::Radio;
        let signal = match control {
            Control::Left => Signal::Left,
            Control::Right => Signal::Right,
            Control::Up => Signal::VolumeUp,
            Control::Down => Signal::VolumeDown,
            Control::Refresh => Signal::Refresh,
            Control::Like => Signal::Like,
            Control::TurnOff => {
                self.hold = Hold::Done;
                Signal::TurnOff
            }
        };
        Reaction {
            swallow: true,
            signal: Some(signal),
        }
    }

    /// Called often while the selector key is pressed. `held` is what Windows says about it.
    pub fn on_tick(&mut self, held: bool, modifiers: bool, now: Instant) -> Option<Signal> {
        if !held {
            let was_open = self.hold == Hold::Open;
            self.hold = Hold::Up;
            return was_open.then_some(Signal::Cancel);
        }
        let Hold::Waiting(since) = self.hold else {
            return None;
        };
        if modifiers {
            self.hold = Hold::Ignored;
            return None;
        }
        if now.saturating_duration_since(since) < HOLD_TO_OPEN {
            return None;
        }
        self.hold = Hold::Open;
        Some(Signal::Open)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const LEFT: Key = Key::Control(Control::Left);
    const RIGHT: Key = Key::Control(Control::Right);
    const DOWN: Key = Key::Control(Control::Down);
    const UP: Key = Key::Control(Control::Up);
    const A: Key = Key::Control(Control::TurnOff);
    const R: Key = Key::Control(Control::Refresh);
    const Q: Key = Key::Control(Control::Like);

    struct Hand {
        keys: Keys,
        now: Instant,
    }

    impl Hand {
        fn new() -> Self {
            Self {
                keys: Keys::new(),
                now: Instant::now(),
            }
        }

        fn open() -> Self {
            let mut hand = Self::new();
            assert_eq!(hand.press(Key::Selector), (false, None));
            assert_eq!(hand.hold(1_000), Some(Signal::Open));
            hand
        }

        fn press(&mut self, key: Key) -> (bool, Option<Signal>) {
            let reaction = self.keys.on_key(key, true, false, self.now);
            (reaction.swallow, reaction.signal)
        }

        fn release(&mut self, key: Key) -> (bool, Option<Signal>) {
            let reaction = self.keys.on_key(key, false, false, self.now);
            (reaction.swallow, reaction.signal)
        }

        fn hold(&mut self, ms: u64) -> Option<Signal> {
            self.now += Duration::from_millis(ms);
            self.keys.on_tick(true, false, self.now)
        }
    }

    #[test]
    fn short_tap_reaches_the_app_and_opens_nothing() {
        let mut hand = Hand::new();
        assert_eq!(hand.press(Key::Selector), (false, None));
        assert_eq!(hand.hold(900), None);
        assert_eq!(hand.release(Key::Selector), (false, None));
        assert!(hand.keys.is_idle());
    }

    #[test]
    fn long_press_opens_and_release_accepts() {
        let mut hand = Hand::open();
        assert_eq!(hand.hold(500), None);
        assert_eq!(hand.release(Key::Selector), (false, Some(Signal::Accept)));
    }

    #[test]
    fn repeats_of_a_long_press_are_swallowed() {
        let mut hand = Hand::new();
        hand.press(Key::Selector);
        assert_eq!(hand.press(Key::Selector), (true, None));
    }

    #[test]
    fn combinations_are_left_alone() {
        let mut keys = Keys::new();
        let now = Instant::now();
        let later = now + Duration::from_secs(5);
        let nothing = Reaction::default();
        assert_eq!(keys.on_key(Key::Selector, true, true, now), nothing);
        assert_eq!(keys.on_key(Key::Selector, true, true, later), nothing);
        assert_eq!(keys.on_tick(true, false, later), None);
        assert_eq!(keys.on_key(Key::Selector, false, true, later), nothing);
    }

    #[test]
    fn modifier_added_while_waiting_stops_it_from_opening() {
        let mut keys = Keys::new();
        let now = Instant::now();
        keys.on_key(Key::Selector, true, false, now);
        let later = now + Duration::from_secs(2);
        assert_eq!(keys.on_tick(true, true, later), None);
        assert_eq!(keys.on_tick(true, false, later), None);
    }

    #[test]
    fn r_updates_and_leaves_the_selector_open() {
        let mut keys = Keys::new();
        let start = Instant::now();
        assert!(!keys.on_key(R, true, false, start).swallow);
        keys.on_key(R, false, false, start);
        keys.on_key(Key::Selector, true, false, start);
        keys.on_tick(true, false, start + HOLD_TO_OPEN);
        let r = keys.on_key(R, true, false, start);
        assert!(r.swallow && r.signal == Some(Signal::Refresh));
        // Keeping it pressed does not ask again.
        assert_eq!(keys.on_key(R, true, false, start).signal, None);
        let release = keys.on_key(Key::Selector, false, false, start);
        assert_eq!(release.signal, Some(Signal::Accept));
    }

    #[test]
    fn q_likes_once_per_press_only_while_open() {
        let mut hand = Hand::new();
        assert_eq!(hand.press(Q), (false, None));
        assert_eq!(hand.release(Q), (false, None));
        let mut hand = Hand::open();
        assert_eq!(hand.press(Q), (true, Some(Signal::Like)));
        assert_eq!(hand.press(Q), (true, None));
        assert_eq!(hand.release(Q), (true, None));
    }

    #[test]
    fn up_and_down_move_the_volume_one_step_per_press() {
        let mut hand = Hand::open();
        assert_eq!(hand.press(UP), (true, Some(Signal::VolumeUp)));
        assert_eq!(hand.press(UP), (true, None));
        assert_eq!(hand.release(UP), (true, None));
        assert_eq!(hand.press(DOWN), (true, Some(Signal::VolumeDown)));
        assert_eq!(hand.release(DOWN), (true, None));
        assert_eq!(hand.release(Key::Selector), (false, Some(Signal::Accept)));
        assert_eq!(hand.press(UP), (false, None));
    }

    #[test]
    fn arrows_are_only_taken_while_open() {
        let mut hand = Hand::new();
        assert_eq!(hand.press(RIGHT), (false, None));
        assert_eq!(hand.release(RIGHT), (false, None));
        let mut hand = Hand::open();
        assert_eq!(hand.press(RIGHT), (true, Some(Signal::Right)));
        assert_eq!(hand.press(RIGHT), (true, None));
        assert_eq!(hand.release(RIGHT), (true, None));
        assert_eq!(hand.press(LEFT), (true, Some(Signal::Left)));
    }

    #[test]
    fn arrow_pressed_before_opening_is_still_released_in_the_app() {
        let mut hand = Hand::new();
        hand.press(LEFT);
        hand.press(Key::Selector);
        hand.hold(1_000);
        assert_eq!(hand.press(LEFT), (false, None));
        assert_eq!(hand.release(LEFT), (false, None));
    }

    #[test]
    fn arrow_taken_stays_taken_after_closing() {
        let mut hand = Hand::open();
        hand.press(RIGHT);
        hand.release(Key::Selector);
        assert_eq!(hand.press(RIGHT), (true, None));
        assert_eq!(hand.release(RIGHT), (true, None));
        assert_eq!(hand.press(RIGHT), (false, None));
    }

    #[test]
    fn a_turns_off_and_the_release_tunes_nothing() {
        let mut hand = Hand::open();
        assert_eq!(hand.press(A), (true, Some(Signal::TurnOff)));
        assert_eq!(hand.hold(3_000), None);
        assert_eq!(hand.press(Key::Selector), (true, None));
        assert_eq!(hand.release(Key::Selector), (false, None));
    }

    #[test]
    fn missed_release_cancels() {
        let mut hand = Hand::open();
        let signal = hand.keys.on_tick(false, false, hand.now);
        assert_eq!(signal, Some(Signal::Cancel));
        assert!(hand.keys.is_idle());
    }
}
