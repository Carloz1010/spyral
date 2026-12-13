//! Connects the keyboard of Windows with `keys.rs`. It needs `unsafe` code because Windows
//! offers its keyboard functions without Rust's safety guarantees.

use std::cell::RefCell;
use std::ptr::{null, null_mut};
use std::sync::atomic::{AtomicU16, Ordering};
use std::sync::mpsc::Sender;
use std::time::Instant;

use windows_sys::Win32::Foundation::{LPARAM, LRESULT, WPARAM};
use windows_sys::Win32::System::LibraryLoader::GetModuleHandleW;
use windows_sys::Win32::UI::Input::KeyboardAndMouse::{
    GetAsyncKeyState, VK_CONTROL, VK_DOWN, VK_LEFT, VK_LWIN, VK_MENU, VK_RIGHT, VK_RWIN, VK_SHIFT,
    VK_UP,
};
use windows_sys::Win32::UI::WindowsAndMessaging::{
    CallNextHookEx, GetMessageW, KillTimer, SetTimer, SetWindowsHookExW, HC_ACTION,
    KBDLLHOOKSTRUCT, LLKHF_UP, MSG, WH_KEYBOARD_LL, WM_TIMER,
};

use crate::keys::{Control, Key, Keys, Signal};

const TICK_MS: u32 = 50;
/// Windows codes of the letters, which are their capital letters.
const VK_A: u16 = b'A' as u16;
const VK_R: u16 = b'R' as u16;
const VK_Q: u16 = b'Q' as u16;

/// The Windows code of the key that opens the selector. It can change while the app runs.
static SELECTOR_KEY: AtomicU16 = AtomicU16::new(0);

struct Hook {
    keys: Keys,
    /// The timer only exists while the selector key is pressed.
    timer: Option<usize>,
    signals: Sender<Signal>,
}

thread_local! {
    static HOOK: RefCell<Option<Hook>> = const { RefCell::new(None) };
}

/// Listens to the keyboard until the app closes. `selector_key` is a Windows key code.
pub fn start(selector_key: u16, signals: Sender<Signal>) {
    set_key(selector_key);
    std::thread::spawn(move || {
        HOOK.set(Some(Hook {
            keys: Keys::new(),
            timer: None,
            signals,
        }));
        listen();
    });
}

/// From now on only this key opens the selector; the old one goes back to being a normal key.
pub fn set_key(selector_key: u16) {
    SELECTOR_KEY.store(selector_key, Ordering::Relaxed);
}

fn selector_key() -> u16 {
    SELECTOR_KEY.load(Ordering::Relaxed)
}

fn listen() {
    // SAFETY: plain Windows calls with valid arguments. The hook lives as long as this thread,
    // which is the one that has to read the messages.
    unsafe {
        let module = GetModuleHandleW(null());
        if SetWindowsHookExW(WH_KEYBOARD_LL, Some(on_keyboard), module, 0).is_null() {
            eprintln!("Windows did not allow listening to the selector key");
            return;
        }
        let mut message = MSG::default();
        while GetMessageW(&mut message, null_mut(), 0, 0) > 0 {
            if message.message == WM_TIMER {
                with_hook(Hook::on_timer);
            }
        }
    }
}

/// Windows calls this for every key. Anything that is not ours goes straight through.
unsafe extern "system" fn on_keyboard(code: i32, wparam: WPARAM, lparam: LPARAM) -> LRESULT {
    if code == HC_ACTION as i32 {
        // SAFETY: for this kind of hook, Windows guarantees that lparam points to this structure.
        let event = unsafe { &*(lparam as *const KBDLLHOOKSTRUCT) };
        let down = event.flags & LLKHF_UP == 0;
        let swallow = with_hook(|hook| hook.on_key(event.vkCode, down)).unwrap_or(false);
        if swallow {
            return 1;
        }
    }
    // SAFETY: passes on exactly what Windows gave us.
    unsafe { CallNextHookEx(null_mut(), code, wparam, lparam) }
}

fn with_hook<T>(action: impl FnOnce(&mut Hook) -> T) -> Option<T> {
    HOOK.with(|hook| hook.try_borrow_mut().ok()?.as_mut().map(action))
}

impl Hook {
    /// Returns whether the active app must not receive the key.
    fn on_key(&mut self, code: u32, down: bool) -> bool {
        let Some(key) = self.recognize(code) else {
            return false;
        };
        let reaction = self.keys.on_key(key, down, modifiers(), Instant::now());
        self.send(reaction.signal);
        self.update_timer();
        reaction.swallow
    }

    fn on_timer(&mut self) {
        let held = is_down(selector_key());
        let signal = self.keys.on_tick(held, modifiers(), Instant::now());
        self.send(signal);
        self.update_timer();
    }

    fn recognize(&self, code: u32) -> Option<Key> {
        match u16::try_from(code).ok()? {
            code if code == selector_key() => Some(Key::Selector),
            VK_LEFT => Some(Key::Control(Control::Left)),
            VK_RIGHT => Some(Key::Control(Control::Right)),
            VK_DOWN => Some(Key::Control(Control::Down)),
            VK_UP => Some(Key::Control(Control::Up)),
            VK_A => Some(Key::Control(Control::TurnOff)),
            VK_R => Some(Key::Control(Control::Refresh)),
            VK_Q => Some(Key::Control(Control::Like)),
            _ => None,
        }
    }

    fn send(&self, signal: Option<Signal>) {
        if let Some(signal) = signal {
            // Only fails while the app is closing.
            let _ = self.signals.send(signal);
        }
    }

    fn update_timer(&mut self) {
        match (self.timer, self.keys.is_idle()) {
            (None, false) => {
                // SAFETY: a timer of this thread, without window or callback.
                let id = unsafe { SetTimer(null_mut(), 0, TICK_MS, None) };
                self.timer = (id != 0).then_some(id);
            }
            (Some(id), true) => {
                // SAFETY: `id` came from SetTimer in this same thread.
                unsafe { KillTimer(null_mut(), id) };
                self.timer = None;
            }
            _ => {}
        }
    }
}

fn is_down(code: u16) -> bool {
    // SAFETY: takes any key code and has no side effects that matter here.
    unsafe { GetAsyncKeyState(i32::from(code)) < 0 }
}

fn modifiers() -> bool {
    [VK_MENU, VK_CONTROL, VK_SHIFT, VK_LWIN, VK_RWIN]
        .into_iter()
        .any(is_down)
}
