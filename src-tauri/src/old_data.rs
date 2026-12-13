//! Spyral used to be called "Radio de escritorio" and kept its data in another folder. The first
//! time Spyral opens, it copies that data, so the person keeps their volume, playlists and station.

use std::fs;
use std::io;
use std::path::Path;

/// The folder used before the name changed, next to the new one.
const OLD_FOLDER: &str = "com.radioescritorio.app";
const FILES: [&str; 3] = ["volume.txt", "playlists.json", "station.txt"];

/// Copies the old files into `folder`, only if it has none of them yet. The old folder is left
/// as it was.
pub fn bring(folder: &Path) -> io::Result<()> {
    let Some(old) = folder.parent().map(|parent| parent.join(OLD_FOLDER)) else {
        return Ok(());
    };
    let has_own = FILES.iter().any(|name| folder.join(name).exists());
    if has_own || !old.is_dir() {
        return Ok(());
    }
    fs::create_dir_all(folder)?;
    for name in FILES {
        let from = old.join(name);
        if from.is_file() {
            fs::copy(from, folder.join(name))?;
        }
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::path::PathBuf;

    fn place(test: &str) -> (PathBuf, PathBuf) {
        let root = std::env::temp_dir().join(format!("spyral-old-data-{test}"));
        let _ = fs::remove_dir_all(&root);
        let old = root.join(OLD_FOLDER);
        fs::create_dir_all(&old).unwrap();
        fs::write(old.join("volume.txt"), "87").unwrap();
        fs::write(old.join("station.txt"), "spotify:playlist:a").unwrap();
        (root.join("com.spyral.app"), old)
    }

    #[test]
    fn the_old_files_are_copied_the_first_time() {
        let (new, old) = place("first");
        bring(&new).unwrap();
        assert_eq!(fs::read_to_string(new.join("volume.txt")).unwrap(), "87");
        assert_eq!(
            fs::read_to_string(new.join("station.txt")).unwrap(),
            "spotify:playlist:a"
        );
        assert!(!new.join("playlists.json").exists());
        assert!(old.join("volume.txt").exists());
    }

    #[test]
    fn the_new_files_are_never_replaced() {
        let (new, _) = place("later");
        fs::create_dir_all(&new).unwrap();
        fs::write(new.join("volume.txt"), "20").unwrap();
        bring(&new).unwrap();
        assert_eq!(fs::read_to_string(new.join("volume.txt")).unwrap(), "20");
        assert!(!new.join("station.txt").exists());
    }

    #[test]
    fn nothing_happens_without_an_old_folder() {
        let root = std::env::temp_dir().join("spyral-old-data-none");
        let _ = fs::remove_dir_all(&root);
        let new = root.join("com.spyral.app");
        bring(&new).unwrap();
        assert!(!new.exists());
    }
}
