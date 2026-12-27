//! Installs the Soloist ZIP that the person downloads from Spotify's page: finds it in Downloads,
//! checks that Spotify signed it and replaces the program. `tar.exe` and PowerShell come with
//! Windows, so no library is needed.

use std::fs;
use std::io;
use std::os::windows::process::CommandExt;
use std::path::{Path, PathBuf};
use std::process::{Command, Stdio};
use std::time::UNIX_EPOCH;

use serde::Serialize;

/// The name of Spotify's file. Browsers may add " (1)" before ".zip".
const ZIP_START: &str = "soloist_release_windows_x86_64";
const PROGRAM: &str = "soloist.exe";
/// Where the ZIP is opened, inside the Soloist folder. Only Spyral uses it.
const WORK_FOLDER: &str = "spyral-update";
const CREATE_NO_WINDOW: u32 = 0x0800_0000;

#[derive(Clone, Copy, Debug, PartialEq, Serialize)]
#[serde(rename_all = "camelCase")]
pub enum Outcome {
    Installed,
    /// It is the program that was already there: an old ZIP.
    SameVersion,
    NotSpotify,
    /// The ZIP does not open or has no Soloist inside.
    Broken,
    CannotCopy,
}

/// What tells a download from another: its name and size, so it also changes while it grows.
/// Not its date: browsers change it a few seconds later, when they mark where the file came from.
pub fn find(downloads: &Path) -> Option<String> {
    let (path, size, _) = newest(downloads)?;
    let name = path.file_name()?.to_string_lossy().into_owned();
    Some(format!("{name}|{size}"))
}

/// The newest Soloist ZIP. Browsers use another name or an empty file until the download ends.
fn newest(downloads: &Path) -> Option<(PathBuf, u64, u128)> {
    fs::read_dir(downloads)
        .ok()?
        .flatten()
        .filter(|entry| {
            let name = entry.file_name().to_string_lossy().to_lowercase();
            name.starts_with(ZIP_START) && name.ends_with(".zip")
        })
        .filter_map(|entry| {
            let data = entry.metadata().ok()?;
            let modified = data.modified().ok()?.duration_since(UNIX_EPOCH).ok()?;
            (data.is_file() && data.len() > 0)
                .then(|| (entry.path(), data.len(), modified.as_millis()))
        })
        .max_by_key(|(_, _, modified)| *modified)
}

/// Installs the newest ZIP into `home`. `current` is the program in use, if there is one, and
/// `signed` says whether Spotify signed a file. Until everything is checked nothing is replaced:
/// only then `close` closes the program in use. The folders with the person's session (`data`) and
/// songs (`cache`) are never touched.
pub fn install(
    downloads: &Path,
    home: &Path,
    current: Option<&Path>,
    signed: impl Fn(&Path) -> bool,
    close: impl FnOnce(),
) -> Outcome {
    let Some((zip, _, _)) = newest(downloads) else {
        return Outcome::Broken;
    };
    let work = home.join(WORK_FOLDER);
    let outcome = install_from(&zip, &work, home, current, signed, close);
    // Left over only if Windows refuses; the next install starts by deleting it.
    let _ = fs::remove_dir_all(&work);
    outcome
}

fn install_from(
    zip: &Path,
    work: &Path,
    home: &Path,
    current: Option<&Path>,
    signed: impl Fn(&Path) -> bool,
    close: impl FnOnce(),
) -> Outcome {
    let _ = fs::remove_dir_all(work);
    if fs::create_dir_all(work).is_err() {
        return Outcome::CannotCopy;
    }
    if !unzip(zip, work) {
        return Outcome::Broken;
    }
    let Some(files) = program_files(work) else {
        return Outcome::Broken;
    };
    // A foreign library beside the real program would run with it, so every one is checked.
    if !files.iter().filter(|file| is_code(file)).all(|f| signed(f)) {
        return Outcome::NotSpotify;
    }
    let new = files.iter().find(|file| is_program(file));
    if let (Some(new), Some(current)) = (new, current) {
        if same_content(new, current).unwrap_or(false) {
            return Outcome::SameVersion;
        }
    }
    close();
    match replace(&files, home) {
        Ok(()) => Outcome::Installed,
        Err(_) => Outcome::CannotCopy,
    }
}

fn unzip(zip: &Path, folder: &Path) -> bool {
    Command::new(system32().join("tar.exe"))
        .arg("-xf")
        .arg(zip)
        .arg("-C")
        .arg(folder)
        .stdin(Stdio::null())
        .stdout(Stdio::null())
        .stderr(Stdio::null())
        .creation_flags(CREATE_NO_WINDOW)
        .status()
        .is_ok_and(|status| status.success())
}

/// The files beside soloist.exe, at the top of the ZIP or in a folder inside it.
fn program_files(work: &Path) -> Option<Vec<PathBuf>> {
    let inside = fs::read_dir(work).ok()?.flatten().map(|entry| entry.path());
    let folder = std::iter::once(work.to_owned())
        .chain(inside)
        .find(|folder| folder.join(PROGRAM).is_file())?;
    let files = fs::read_dir(folder).ok()?.flatten();
    Some(
        files
            .map(|entry| entry.path())
            .filter(|p| p.is_file())
            .collect(),
    )
}

fn is_program(file: &Path) -> bool {
    file.file_name()
        .is_some_and(|name| name.eq_ignore_ascii_case(PROGRAM))
}

fn is_code(file: &Path) -> bool {
    file.extension()
        .is_some_and(|end| end.eq_ignore_ascii_case("exe") || end.eq_ignore_ascii_case("dll"))
}

fn same_content(one: &Path, other: &Path) -> io::Result<bool> {
    Ok(
        fs::metadata(one)?.len() == fs::metadata(other)?.len()
            && fs::read(one)? == fs::read(other)?,
    )
}

/// The program goes last: if something fails before, the old one still works.
fn replace(files: &[PathBuf], home: &Path) -> io::Result<()> {
    let (program, others): (Vec<_>, Vec<_>) = files.iter().partition(|file| is_program(file));
    for file in others.into_iter().chain(program) {
        if let Some(name) = file.file_name() {
            fs::rename(file, home.join(name))?;
        }
    }
    Ok(())
}

/// Whether Windows says the file has a valid signature of Spotify AB.
pub fn signed_by_spotify(file: &Path) -> bool {
    let script = "$s = Get-AuthenticodeSignature -LiteralPath $env:SPYRAL_FILE; \
                  \"$($s.Status)|$($s.SignerCertificate.Subject)\"";
    powershell(script)
        .env("SPYRAL_FILE", file)
        .output()
        .is_ok_and(|output| is_spotify(&String::from_utf8_lossy(&output.stdout)))
}

fn is_spotify(answer: &str) -> bool {
    answer
        .trim()
        .strip_prefix("Valid|")
        .is_some_and(|subject| subject.starts_with("CN=Spotify AB, O=Spotify AB,"))
}

/// Windows PowerShell with a script of Spyral, without a window.
pub fn powershell(script: &str) -> Command {
    let mut command = Command::new(system32().join(r"WindowsPowerShell\v1.0\powershell.exe"));
    command
        .args(["-NoProfile", "-NonInteractive", "-Command", script])
        // Opened from another PowerShell it would look for its modules in the wrong place.
        .env_remove("PSModulePath")
        .stdin(Stdio::null())
        .creation_flags(CREATE_NO_WINDOW);
    command
}

/// The full path, so a program with the same name in another folder is never used.
fn system32() -> PathBuf {
    std::env::var_os("SystemRoot")
        .map_or_else(|| PathBuf::from(r"C:\Windows"), PathBuf::from)
        .join("System32")
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::time::{Duration, SystemTime};

    struct Place {
        root: PathBuf,
        downloads: PathBuf,
        home: PathBuf,
    }

    /// A Soloist folder already in use, with a session, and an empty Downloads folder.
    fn place(test: &str) -> Place {
        let root = std::env::temp_dir().join(format!("spyral-installer-{test}"));
        let _ = fs::remove_dir_all(&root);
        let (downloads, home) = (root.join("Downloads"), root.join("Soloist"));
        fs::create_dir_all(&downloads).unwrap();
        fs::create_dir_all(home.join("data")).unwrap();
        fs::create_dir_all(home.join("cache")).unwrap();
        fs::write(home.join("data").join("session"), "mine").unwrap();
        fs::write(home.join("cache").join("song"), "song").unwrap();
        fs::write(home.join(PROGRAM), "old").unwrap();
        Place {
            root,
            downloads,
            home,
        }
    }

    impl Place {
        /// Makes a ZIP in Downloads with these files.
        fn zip(&self, name: &str, files: &[(&str, &str)]) -> PathBuf {
            let folder = self.root.join(format!("content of {name}"));
            for (file, text) in files {
                let file = folder.join(file);
                fs::create_dir_all(file.parent().unwrap()).unwrap();
                fs::write(file, text).unwrap();
            }
            let zip = self.downloads.join(name);
            let made = Command::new(system32().join("tar.exe"))
                .args(["-a", "-cf"])
                .arg(&zip)
                .arg("-C")
                .arg(&folder)
                .arg(".")
                .status()
                .unwrap();
            assert!(made.success());
            zip
        }

        fn install(&self, signed: impl Fn(&Path) -> bool) -> Outcome {
            let current = self.home.join(PROGRAM);
            install(&self.downloads, &self.home, Some(&current), signed, || {})
        }

        fn program(&self) -> String {
            fs::read_to_string(self.home.join(PROGRAM)).unwrap()
        }
    }

    const ZIP: &str = "soloist_release_windows_x86_64.zip";

    #[test]
    fn replaces_the_program_and_keeps_the_session() {
        let place = place("replace");
        let zip = place.zip(ZIP, &[(PROGRAM, "new"), ("CHANGELOG.md", "notes")]);
        assert_eq!(place.install(|_| true), Outcome::Installed);
        assert_eq!(place.program(), "new");
        assert!(place.home.join("CHANGELOG.md").is_file());
        assert_eq!(
            fs::read_to_string(place.home.join("data").join("session")).unwrap(),
            "mine"
        );
        assert!(place.home.join("cache").join("song").is_file());
        assert!(!place.home.join(WORK_FOLDER).exists());
        assert!(zip.is_file());
    }

    #[test]
    fn a_zip_cannot_bring_its_own_session() {
        let place = place("session");
        place.zip(ZIP, &[(PROGRAM, "new"), ("data/session", "other")]);
        assert_eq!(place.install(|_| true), Outcome::Installed);
        assert_eq!(
            fs::read_to_string(place.home.join("data").join("session")).unwrap(),
            "mine"
        );
    }

    #[test]
    fn works_the_first_time_and_with_a_folder_inside_the_zip() {
        let place = place("first");
        let home = place.root.join("New").join("Soloist");
        place.zip(ZIP, &[("soloist/soloist.exe", "new")]);
        let outcome = install(&place.downloads, &home, None, |_| true, || {});
        assert_eq!(outcome, Outcome::Installed);
        assert_eq!(fs::read_to_string(home.join(PROGRAM)).unwrap(), "new");
    }

    #[test]
    fn refuses_what_spotify_did_not_sign() {
        let place = place("unsigned");
        place.zip(ZIP, &[(PROGRAM, "bad")]);
        assert_eq!(place.install(|_| false), Outcome::NotSpotify);
        assert_eq!(place.program(), "old");
        assert!(!place.home.join(WORK_FOLDER).exists());
    }

    #[test]
    fn refuses_a_foreign_library_beside_the_real_program() {
        let place = place("library");
        place.zip(ZIP, &[(PROGRAM, "new"), ("version.DLL", "bad")]);
        assert_eq!(place.install(is_program), Outcome::NotSpotify);
        assert_eq!(place.program(), "old");
        assert!(!place.home.join("version.DLL").exists());
    }

    #[test]
    fn notices_the_same_version() {
        let place = place("same");
        place.zip(ZIP, &[(PROGRAM, "old")]);
        assert_eq!(place.install(|_| true), Outcome::SameVersion);
    }

    /// Browsers mark a finished download as coming from the internet, which changes its date.
    #[test]
    fn a_new_date_is_not_a_new_download() {
        let place = place("date");
        let zip = place.zip(ZIP, &[(PROGRAM, "new")]);
        let before = find(&place.downloads);
        let file = fs::File::options().write(true).open(zip).unwrap();
        file.set_modified(SystemTime::now() + Duration::from_secs(7))
            .unwrap();
        assert_eq!(find(&place.downloads), before);
    }

    #[test]
    fn soloist_is_only_closed_to_be_replaced() {
        let place = place("closing");
        let current = place.home.join(PROGRAM);
        let closed = std::cell::Cell::new(0);
        let install_now = |signed: bool| {
            let close = || closed.set(closed.get() + 1);
            install(
                &place.downloads,
                &place.home,
                Some(&current),
                |_| signed,
                close,
            )
        };
        place.zip(ZIP, &[(PROGRAM, "old")]);
        assert_eq!(install_now(true), Outcome::SameVersion);
        place.zip(ZIP, &[(PROGRAM, "new")]);
        assert_eq!(install_now(false), Outcome::NotSpotify);
        assert_eq!(closed.get(), 0);
        assert_eq!(install_now(true), Outcome::Installed);
        assert_eq!(closed.get(), 1);
    }

    #[test]
    fn a_damaged_zip_changes_nothing() {
        let place = place("damaged");
        fs::write(place.downloads.join(ZIP), "half a download").unwrap();
        assert_eq!(place.install(|_| true), Outcome::Broken);
        assert_eq!(place.program(), "old");
        place.zip(ZIP, &[("readme.txt", "no program here")]);
        assert_eq!(place.install(|_| true), Outcome::Broken);
    }

    #[test]
    fn takes_the_newest_soloist_zip_and_nothing_else() {
        let place = place("newest");
        assert_eq!(find(&place.downloads), None);
        fs::write(place.downloads.join("photos.zip"), "x").unwrap();
        fs::write(
            place
                .downloads
                .join("soloist_release_windows_x86_64.zip.crdownload"),
            "x",
        )
        .unwrap();
        fs::write(place.downloads.join(ZIP), "").unwrap();
        assert_eq!(find(&place.downloads), None);

        let old = place.zip(ZIP, &[(PROGRAM, "older")]);
        place.zip(
            "soloist_release_windows_x86_64 (1).zip",
            &[(PROGRAM, "newer")],
        );
        let before = SystemTime::now() - Duration::from_secs(3600);
        let file = fs::File::options().write(true).open(old).unwrap();
        file.set_modified(before).unwrap();
        let found = find(&place.downloads).unwrap();
        assert!(found.starts_with("soloist_release_windows_x86_64 (1)"));
        assert_eq!(place.install(|_| true), Outcome::Installed);
        assert_eq!(place.program(), "newer");
    }

    #[test]
    fn only_a_valid_spotify_signature_counts() {
        let subject = "CN=Spotify AB, O=Spotify AB, L=Stockholm, C=SE";
        assert!(is_spotify(&format!("Valid|{subject}\r\n")));
        assert!(!is_spotify(&format!("HashMismatch|{subject}")));
        assert!(!is_spotify("NotSigned|"));
        assert!(!is_spotify("Valid|CN=Spotify AB Fans, O=Someone, C=SE"));
        assert!(!is_spotify("Valid|CN=Someone, O=Spotify AB, C=SE"));
        assert!(!is_spotify(""));
    }

    /// Asks Windows for real: its own programs are signed, but not by Spotify.
    #[test]
    fn windows_programs_are_not_from_spotify() {
        assert!(!signed_by_spotify(&system32().join("tar.exe")));
    }
}
