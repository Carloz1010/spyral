//! Keeps a single radio open: a second one would take Soloist away from the first.
use std::fs::File;
use std::io;
use std::net::{Ipv4Addr, TcpListener, TcpStream};
use std::path::Path;

/// Held by the radio that is open. Windows frees it when the program ends, even after a crash.
pub struct Instance {
    lock: File,
    calls: TcpListener,
}

impl Instance {
    /// `None` when another radio is already open; that one is asked to show its window.
    pub fn claim(folder: &Path) -> io::Result<Option<Self>> {
        let port_file = folder.join("spyral.port");
        let lock = File::create(folder.join("spyral.lock"))?;
        if lock.try_lock().is_err() {
            if let Ok(Ok(port)) = std::fs::read_to_string(port_file).map(|text| text.parse()) {
                // The connection itself is the message. If it fails, the window just stays put.
                let _ = TcpStream::connect((Ipv4Addr::LOCALHOST, port));
            }
            return Ok(None);
        }
        let calls = TcpListener::bind((Ipv4Addr::LOCALHOST, 0))?;
        std::fs::write(port_file, calls.local_addr()?.port().to_string())?;
        Ok(Some(Self { lock, calls }))
    }

    /// Runs `show` each time someone opens the radio again.
    pub fn on_reopened(self, show: impl Fn() + Send + 'static) {
        let Self { lock, calls } = self;
        std::thread::spawn(move || {
            while calls.accept().is_ok() {
                show();
            }
            // The thread keeps the lock for as long as the program runs.
            drop(lock);
        });
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::sync::mpsc;
    use std::time::Duration;

    #[test]
    fn the_second_one_calls_the_first() {
        let folder = std::env::temp_dir().join(format!("radio-test-{}", std::process::id()));
        std::fs::create_dir_all(&folder).expect("a folder");
        let first = Instance::claim(&folder).expect("no error").expect("free");
        let (sender, shown) = mpsc::channel();
        first.on_reopened(move || {
            let _ = sender.send(());
        });
        assert!(Instance::claim(&folder).expect("no error").is_none());
        assert!(shown.recv_timeout(Duration::from_secs(2)).is_ok());
    }
}
