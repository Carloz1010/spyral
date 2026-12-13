//! Opening Spyral when Windows starts, through the "Run" list of the current user, which is what
//! Windows' own "Startup apps" settings show. `reg.exe` comes with Windows, so no library is needed.

use std::io;
use std::os::windows::process::CommandExt;
use std::path::Path;
use std::process::{Command, Output};

const RUN_KEY: &str = r"HKCU\Software\Microsoft\Windows\CurrentVersion\Run";
const NAME: &str = "Spyral";
/// Added when Windows opens Spyral, so it opens quietly.
pub const FLAG: &str = "--autostart";
/// Keeps a console window from flashing.
const CREATE_NO_WINDOW: u32 = 0x0800_0000;
/// Written once, so that starting with Windows is only turned on by itself the first time.
const DECIDED: &str = "autostart.txt";

fn reg(args: &[&str]) -> io::Result<Output> {
    Command::new("reg.exe")
        .args(args)
        .creation_flags(CREATE_NO_WINDOW)
        .output()
}

pub fn is_on() -> bool {
    reg(&["query", RUN_KEY, "/v", NAME]).is_ok_and(|output| output.status.success())
}

pub fn set(on: bool) -> io::Result<()> {
    let output = if on {
        let exe = std::env::current_exe()?;
        let command = format!("\"{}\" {FLAG}", exe.display());
        reg(&[
            "add", RUN_KEY, "/v", NAME, "/t", "REG_SZ", "/d", &command, "/f",
        ])?
    } else if is_on() {
        reg(&["delete", RUN_KEY, "/v", NAME, "/f"])?
    } else {
        return Ok(());
    };
    if output.status.success() {
        Ok(())
    } else {
        Err(io::Error::other(
            String::from_utf8_lossy(&output.stderr).trim().to_owned(),
        ))
    }
}

/// The first time it turns starting with Windows on. Later it keeps the person's choice, only
/// pointing it at this copy of Spyral in case the program was moved.
pub fn prepare(folder: &Path) -> io::Result<()> {
    let decided = folder.join(DECIDED);
    if !decided.exists() {
        set(true)?;
        std::fs::create_dir_all(folder)?;
        std::fs::write(decided, "on")?;
    } else if is_on() {
        set(true)?;
    }
    Ok(())
}

pub fn opened_by_windows() -> bool {
    std::env::args().any(|arg| arg == FLAG)
}
