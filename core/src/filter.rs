const BLUE_MARKERS: [&str; 10] = [
    "蓝光",
    "藍光",
    "蓝光线路",
    "超清蓝光",
    "蓝光高清",
    "bluray",
    "blu-ray",
    "blu ray",
    "1080p蓝光",
    "4k蓝光",
];

/// True when the label advertises a "blue ray" line that the user asked to hide.
pub fn is_blue_ray(text: &str) -> bool {
    let lowered = text.to_lowercase();
    BLUE_MARKERS.iter().any(|m| lowered.contains(m))
}

pub fn clean_label(text: &str) -> String {
    let mut out = text.trim().to_string();
    for marker in ["蓝光线路", "蓝光高清", "超清蓝光", "蓝光", "藍光"] {
        out = out.replace(marker, "");
    }
    let mut normalized = String::with_capacity(out.len());
    let mut last_space = false;
    for ch in out.chars() {
        if ch.is_whitespace() {
            if !last_space {
                normalized.push(' ');
            }
            last_space = true;
        } else {
            normalized.push(ch);
            last_space = false;
        }
    }
    normalized.trim().to_string()
}

/// Format a unix timestamp as Beijing time "MM-DD HH:mm" without pulling in chrono.
pub fn format_beijing(epoch_secs: i64) -> String {
    if epoch_secs <= 0 {
        return String::new();
    }
    // `match_time` is a standard unix timestamp (UTC seconds); Beijing is UTC+8.
    let secs = epoch_secs + 8 * 3_600;
    let days = secs.div_euclid(86_400);
    let rem = secs.rem_euclid(86_400);
    let (y, m, d) = civil_from_days(days);
    let _ = y;
    let hh = rem / 3600;
    let mm = (rem % 3600) / 60;
    format!("{:02}-{:02} {:02}:{:02}", m, d, hh, mm)
}

/// Howard Hinnant's days -> civil date algorithm.
fn civil_from_days(z: i64) -> (i64, u32, u32) {
    let z = z + 719_468;
    let era = if z >= 0 { z } else { z - 146_096 } / 146_097;
    let doe = (z - era * 146_097) as u64;
    let yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365;
    let y = yoe as i64 + era * 400;
    let doy = doe - (365 * yoe + yoe / 4 - yoe / 100);
    let mp = (5 * doy + 2) / 153;
    let d = (doy - (153 * mp + 2) / 5 + 1) as u32;
    let m = if mp < 10 { mp + 3 } else { mp - 9 } as u32;
    (if m <= 2 { y + 1 } else { y }, m, d)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn hides_blue_ray() {
        assert!(is_blue_ray("蓝光线路 高清"));
        assert!(is_blue_ray("Blu-Ray 4K"));
        assert!(!is_blue_ray("中文解说36"));
    }

    #[test]
    fn formats_shanghai_time() {
        assert_eq!(format_beijing(1_795_277_226), "11-22 00:07");
        assert_eq!(format_beijing(0), "");
    }
}
