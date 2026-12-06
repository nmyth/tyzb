pub mod cache;
pub mod filter;
pub mod gua;
pub mod model;

pub use model::*;

pub fn now_secs() -> i64 {
    std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map(|d| d.as_secs() as i64)
        .unwrap_or(0)
}

pub fn envelope_ok<T: serde::Serialize>(value: &T) -> String {
    match serde_json::to_string(value) {
        Ok(json) => format!("{{\"ok\":true,\"data\":{json}}}"),
        Err(e) => format!("{{\"ok\":false,\"error\":\"{}\"}}", escape(&e.to_string())),
    }
}

pub fn envelope_err(message: &str) -> String {
    format!("{{\"ok\":false,\"error\":\"{}\"}}", escape(message))
}

fn escape(input: &str) -> String {
    input
        .replace('\\', "\\\\")
        .replace('"', "\\\"")
        .replace('\n', " ")
        .replace('\r', " ")
}
