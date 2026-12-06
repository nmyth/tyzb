use std::path::{Path, PathBuf};
use std::sync::Mutex;

static CACHE_DIR: Mutex<Option<PathBuf>> = Mutex::new(None);

pub fn set_dir(dir: &str) {
    if let Ok(mut slot) = CACHE_DIR.lock() {
        *slot = if dir.is_empty() {
            None
        } else {
            Some(PathBuf::from(dir))
        };
    }
}

fn home_path(key: &str) -> Option<PathBuf> {
    let safe: String = key
        .chars()
        .filter(|c| c.is_ascii_alphanumeric())
        .collect();
    let safe = if safe.is_empty() { "all".to_string() } else { safe };
    CACHE_DIR
        .lock()
        .ok()
        .and_then(|guard| guard.as_ref().map(|d| d.join(format!("home_{safe}.json"))))
}

pub fn save_home(key: &str, json: &str) {
    if let Some(path) = home_path(key) {
        if let Some(parent) = path.parent() {
            let _ = std::fs::create_dir_all(parent);
        }
        let tmp = path.with_extension("json.tmp");
        if std::fs::write(&tmp, json.as_bytes()).is_ok() {
            let _ = std::fs::rename(&tmp, &path);
        }
    }
}

pub fn load_home(key: &str) -> Option<String> {
    let path = home_path(key)?;
    read_to_string(&path)
}

/// Cached snapshot plus its age in seconds, used to decide between an instant
/// cache render and a network refresh.
pub fn load_home_age(key: &str) -> Option<(String, u64)> {
    let path = home_path(key)?;
    let body = read_to_string(&path)?;
    let age = std::fs::metadata(&path)
        .ok()
        .and_then(|m| m.modified().ok())
        .and_then(|t| std::time::SystemTime::now().duration_since(t).ok())
        .map(|d| d.as_secs())
        .unwrap_or(u64::MAX);
    Some((body, age))
}

fn read_to_string(path: &Path) -> Option<String> {
    std::fs::read_to_string(path).ok().filter(|s| !s.is_empty())
}
