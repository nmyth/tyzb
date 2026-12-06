fn main() {
    let args: Vec<String> = std::env::args().collect();
    let cmd = args.get(1).map(String::as_str).unwrap_or("gua-home");
    let started = std::time::Instant::now();
    let out = match cmd {
        "gua-raw" => tyzb_core::gua::fetch_raw(
            args.get(2).map(String::as_str).unwrap_or("hot"),
        )
        .map_err(ProbeError),
        "gua-home" => tyzb_core::gua::home(
            args.get(2).map(String::as_str).unwrap_or("hot"),
        )
        .map(|p| serde_json::to_string_pretty(&p).unwrap())
        .map_err(ProbeError),
        "gua-detail" => {
            let mid: i64 = args.get(2).and_then(|s| s.parse().ok()).unwrap_or(0);
            tyzb_core::gua::detail_raw(mid).map_err(ProbeError)
        }
        "gua-try" => {
            let path = args.get(2).map(String::as_str).unwrap_or("");
            let mid: i64 = args.get(3).and_then(|s| s.parse().ok()).unwrap_or(0);
            tyzb_core::gua::try_path(path, &format!("{{\"mid\":{mid}}}")).map_err(ProbeError)
        }
        "gua-payload" => tyzb_core::gua::fetch_payload(
            args.get(2).map(String::as_str).unwrap_or("{}"),
        )
        .map_err(ProbeError),
        other => {
            eprintln!("unknown command {other}; use gua-home|gua-raw");
            std::process::exit(2);
        }
    };
    match out {
        Ok(json) => {
            println!("{json}");
            eprintln!("done in {:?}", started.elapsed());
        }
        Err(e) => {
            eprintln!("error: {e}");
            std::process::exit(1);
        }
    }
}

struct ProbeError(String);

impl std::fmt::Display for ProbeError {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        write!(f, "{}", self.0)
    }
}

impl std::fmt::Debug for ProbeError {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        write!(f, "{}", self.0)
    }
}
