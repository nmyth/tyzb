use std::collections::HashMap;
use std::time::Duration;

use aes::cipher::{block_padding::Pkcs7, BlockDecryptMut, BlockEncryptMut, KeyIvInit};
use base64::{engine::general_purpose::STANDARD, Engine as _};
use serde::{Deserialize, Deserializer};
use serde_json::Value;

use crate::filter::{clean_label, format_beijing, is_blue_ray};
use crate::model::{HomePayload, Line, MatchGroup};

const SPORTS_URL: &str = "https://api.46d5umpk.com/gz/live/sports";
const DETAIL_URL: &str = "https://api.46d5umpk.com/gz/live/detail";
const KEY: &[u8] = b"KANGEQIU@8868!~.";
const IV: &[u8] = b"0200010900030207";

type Aes128CbcEnc = cbc::Encryptor<aes::Aes128>;
type Aes128CbcDec = cbc::Decryptor<aes::Aes128>;

#[derive(Debug, Deserialize)]
struct Envelope {
    #[serde(default)]
    code: i64,
    #[serde(default)]
    message: String,
    #[serde(default, deserialize_with = "deserialize_data")]
    data: String,
}

fn deserialize_data<'de, D>(deserializer: D) -> Result<String, D::Error>
where
    D: Deserializer<'de>,
{
    let value = Value::deserialize(deserializer)?;
    Ok(match value {
        Value::String(text) => text,
        _ => String::new(),
    })
}

#[derive(Debug, Clone, Deserialize, Default)]
pub struct Team {
    #[serde(default)]
    pub name: String,
    #[serde(default)]
    pub logo: String,
    #[serde(default)]
    pub score: Value,
}

#[derive(Debug, Clone, Deserialize, Default)]
pub struct GuaLine {
    #[serde(default)]
    pub name: String,
    #[serde(default, alias = "m3u8")]
    pub url: String,
}

#[derive(Debug, Clone, Deserialize, Default)]
pub struct GuaItem {
    #[serde(default)]
    pub mid: i64,
    #[serde(default)]
    pub match_id: i64,
    #[serde(default)]
    pub event_name: String,
    #[serde(default)]
    pub match_time: i64,
    #[serde(default)]
    pub m_status: i64,
    #[serde(default)]
    pub match_status_info: String,
    #[serde(default)]
    pub hot: i64,
    #[serde(default)]
    pub ball_type: i64,
    #[serde(default)]
    pub home: Team,
    #[serde(default)]
    pub visiting: Team,
    #[serde(default)]
    pub line_list: Vec<GuaLine>,
    #[serde(default)]
    pub live_line: Vec<GuaLine>,
}

impl GuaItem {
    pub fn lines(&self) -> impl Iterator<Item = &GuaLine> {
        self.line_list
            .iter()
            .chain(self.live_line.iter())
            .filter(|line| !line.url.is_empty() && !is_blue_ray(&line.name))
    }
}

pub fn fetch(kind: &str) -> Result<Vec<GuaItem>, String> {
    // Each tab has its own upstream payload (`hot` / `tag=37` / `type=1|2`).
    // Reusing the generic payload returns only the live window.
    let plain = fetch_raw(kind)?;
    let items: Vec<GuaItem> =
        serde_json::from_str(&plain).map_err(|e| format!("瓜子赛事解析失败: {e}"))?;
    // The upstream `sports` endpoint returns the full match list and ignores
    // `hot` / `type` / `tag`, so every tab has to be filtered locally.
    Ok(items
        .into_iter()
        .filter(|item| match kind {
            // 瓜子「热门」与 FongMi 的瓜子体育一致：展示所有未结束赛事。
            "hot" => item.m_status < 2,
            "1" => item.ball_type == 1 && item.m_status < 2,
            "2" => item.ball_type == 2 && item.m_status < 2,
            "nba" => item.event_name.eq_ignore_ascii_case("NBA") && item.m_status < 2,
            "live" => item.m_status == 1,
            _ => true,
        })
        .collect())
}

/// Build the app home payload directly from the GuaZi sports API.
pub fn home(kind: &str) -> Result<HomePayload, String> {
    let items = fetch(kind)?;
    let mut groups = Vec::new();
    let mut seen = std::collections::HashSet::new();

    for item in items {
        if item.mid == 0 || item.home.name.is_empty() || item.visiting.name.is_empty() {
            continue;
        }
        if !seen.insert(item.mid) {
            continue;
        }
        let lines = lines_for_item(&item);
        // The list omits the original-audio feed; the Android shell corrects
        // this count from the detail endpoint when a card becomes visible.
        let line_count = lines.len();
        let status = match item.m_status {
            1 => "live",
            2 => "finished",
            _ => "upcoming",
        };
        groups.push(MatchGroup {
            // The detail endpoint keys off `mid`; `match_id` is a different
            // upstream identifier and returns an empty line list.
            match_id: item.mid,
            league: item.event_name.clone(),
            home: item.home.name.clone(),
            away: item.visiting.name.clone(),
            home_score: score(&item.home.score),
            away_score: score(&item.visiting.score),
            status: status.to_string(),
            period: period_text(&item.match_status_info),
            start_epoch: item.match_time,
            start_text: format_beijing(item.match_time),
            heat: item.hot,
            home_logo: item.home.logo.clone(),
            away_logo: item.visiting.logo.clone(),
            lines,
            line_count,
        });
    }

    groups.sort_by(|a, b| {
        status_rank(&a.status)
            .cmp(&status_rank(&b.status))
            .then(b.heat.cmp(&a.heat))
            .then(a.start_epoch.cmp(&b.start_epoch))
    });

    Ok(HomePayload {
        server_time: crate::now_secs(),
        fetched_at: crate::now_secs(),
        groups,
    })
}

fn status_rank(status: &str) -> u8 {
    match status {
        "live" => 0,
        "upcoming" => 1,
        _ => 2,
    }
}

/// Raw decrypted JSON, used by the probe to inspect new fields.
pub fn fetch_raw(kind: &str) -> Result<String, String> {
    let payload = match kind {
        "1" => r#"{"frame":"0","hot":"0","tag":"0","type":"1"}"#,
        "2" => r#"{"frame":"0","hot":"0","tag":"0","type":"2"}"#,
        "nba" => r#"{"frame":"0","hot":"0","tag":"37","type":"0"}"#,
        "hot" => r#"{"frame":"0","hot":"1","tag":"0","type":"0"}"#,
        _ => r#"{"frame":"0","hot":"0","tag":"0","type":"0"}"#,
    };
    request(SPORTS_URL, payload)
}

/// Debug helper: request the list endpoint with a literal JSON payload.
pub fn fetch_payload(payload: &str) -> Result<String, String> {
    request(SPORTS_URL, payload)
}

/// Debug helper: hit an arbitrary GuaZi path with a literal JSON payload.
pub fn try_path(path: &str, payload: &str) -> Result<String, String> {
    request(&format!("https://api.46d5umpk.com{path}"), payload)
}

pub fn detail_raw(mid: i64) -> Result<String, String> {
    let payload = format!("{{\"mid\":{mid}}}");
    request(DETAIL_URL, &payload)
}

/// Fetch the per-match detail and return every playable line it exposes.
/// Detail carries `line_list`, `live_line` and `lines`; the live page can add
/// commentary feeds that the list endpoint does not return.
pub fn detail_lines(mid: i64) -> Result<Vec<Line>, String> {
    match detail_lines_once(mid) {
        Ok(lines) if !lines.is_empty() => Ok(lines),
        Ok(_) => list_lines(mid),
        Err(detail_error) => {
            let retry_list = detail_error.starts_with("瓜子接口错误")
                || detail_error.contains("返回空数据");
            if retry_list {
                if let Ok(lines) = list_lines(mid) {
                    if !lines.is_empty() {
                        return Ok(lines);
                    }
                }
            }
            Err(detail_error)
        }
    }
}

fn detail_lines_once(mid: i64) -> Result<Vec<Line>, String> {
    let plain = detail_raw(mid)?;
    let value: Value =
        serde_json::from_str(&plain).map_err(|e| format!("瓜子详情解析失败: {e}"))?;
    if value.get("mid").and_then(Value::as_i64).unwrap_or(0) == 0 {
        return Ok(Vec::new());
    }
    Ok(detail_lines_from_value(mid, &value))
}

fn list_lines(mid: i64) -> Result<Vec<Line>, String> {
    let plain = fetch_raw("hot")?;
    let items: Vec<GuaItem> =
        serde_json::from_str(&plain).map_err(|e| format!("瓜子赛事解析失败: {e}"))?;
    let Some(item) = items.into_iter().find(|item| item.mid == mid) else {
        return Ok(Vec::new());
    };
    let mut lines = lines_for_item(&item);
    lines.sort_by_key(|line| line_kind(&line.name));
    Ok(lines)
}

fn lines_for_item(item: &GuaItem) -> Vec<Line> {
    item.lines()
        .filter(|line| !line.url.is_empty() && !is_blue_ray(&line.name))
        .enumerate()
        .map(|(index, line)| {
            let kind = line_kind(&line.name);
            Line {
                id: item.mid.saturating_mul(10).saturating_add(index as i64),
                room_id: format!("gua:{}", item.mid),
                name: clean_label(&line.name),
                url: line.url.clone(),
                category: category_for(kind),
                category_label: category_label_for(kind).to_string(),
                heat: 0,
            }
        })
        .collect()
}

fn detail_lines_from_value(mid: i64, value: &Value) -> Vec<Line> {
    let mut lines: Vec<Line> = Vec::new();
    let mut seen = std::collections::HashSet::new();
    // Prefer `live_line`: its labels identify the commentary feed. `lines`
    // nests the same feeds under `list`, and older responses only populate
    // this nested form, so both shapes have to be expanded.
    for key in ["live_line", "line_list", "lines"] {
        let Some(array) = value.get(key).and_then(Value::as_array) else {
            continue;
        };
        for item in array {
            collect_detail_line(mid, item, "线路", &mut lines, &mut seen);
        }
    }
    lines.sort_by_key(|line| line_kind(&line.name));
    lines
}

fn collect_detail_line(
    mid: i64,
    item: &Value,
    fallback_name: &str,
    lines: &mut Vec<Line>,
    seen: &mut std::collections::HashSet<String>,
) {
    let item_name = item
        .get("name")
        .and_then(Value::as_str)
        .filter(|name| !name.trim().is_empty())
        .unwrap_or(fallback_name);
    if is_blue_ray(item_name) {
        return;
    }
    if let Some(nested) = item.get("list").and_then(Value::as_array) {
        for entry in nested {
            collect_detail_line(mid, entry, item_name, lines, seen);
        }
        return;
    }

    let url = item
        .get("m3u8")
        .and_then(Value::as_str)
        .or_else(|| item.get("url").and_then(Value::as_str))
        .unwrap_or("");
    if url.is_empty() || !seen.insert(url.to_string()) {
        return;
    }
    let name = clean_label(item_name);
    let kind = line_kind(&name);
    lines.push(Line {
        id: mid.saturating_mul(10).saturating_add(lines.len() as i64),
        room_id: format!("gua:{mid}"),
        name,
        url: url.to_string(),
        category: category_for(kind),
        category_label: category_label_for(kind).to_string(),
        heat: 0,
    });
}

fn request(url: &str, payload: &str) -> Result<String, String> {
    let parameter = encrypt(payload)?;
    let agent = ureq::AgentBuilder::new()
        .timeout_connect(Duration::from_secs(5))
        .timeout_read(Duration::from_secs(10))
        .user_agent("okhttp/3.12.0")
        .build();
    let mut last = String::new();
    for attempt in 0..3 {
        match request_once(&agent, url, &parameter) {
            Ok(plain) => return Ok(plain),
            Err(error) => {
                last = error;
                if attempt < 2 {
                    std::thread::sleep(Duration::from_millis(250 * (attempt as u64 + 1)));
                }
            }
        }
    }
    Err(last)
}

fn request_once(agent: &ureq::Agent, url: &str, parameter: &str) -> Result<String, String> {
    // The upstream ignores GET for the sports/detail endpoints: it answers
    // with a short "live window" only. The spider always POSTs the encrypted
    // `parameter` as a form field, and only then returns the full schedule
    // (including未开赛) plus all three detail feeds.
    let result = agent
        .post(url)
        .query("parameter", "key")
        .set("content-type", "application/x-www-form-urlencoded")
        .set("client-version", "3.0.1.1")
        .set("user-platform", "null")
        .set("client-channel", "")
        .set("token", "")
        .send_form(&[("parameter", parameter)]);
    let response = match result {
        Ok(response) => response,
        Err(ureq::Error::Status(code, response)) => {
            let body = response.into_string().unwrap_or_default();
            return Err(http_error(code, &body));
        }
        Err(error) => return Err(format!("瓜子请求失败: {error}")),
    };
    let text = response
        .into_string()
        .map_err(|e| format!("瓜子响应读取失败: {e}"))?;
    let envelope: Envelope =
        serde_json::from_str(&text).map_err(|e| format!("瓜子响应解析失败: {e}"))?;
    decode_envelope(envelope)
}

fn decode_envelope(envelope: Envelope) -> Result<String, String> {
    if envelope.code != 0 && envelope.code != 200 {
        let message = envelope.message.trim();
        return Err(if message.is_empty() {
            format!("瓜子接口错误 {}", envelope.code)
        } else {
            format!("瓜子接口错误 {}: {message}", envelope.code)
        });
    }
    if envelope.data.trim().is_empty() {
        let message = envelope.message.trim();
        return Err(if message.is_empty() {
            "瓜子接口返回空数据".to_string()
        } else {
            format!("瓜子接口返回空数据: {message}")
        });
    }
    decrypt(&envelope.data)
}

fn http_error(code: u16, body: &str) -> String {
    if let Ok(envelope) = serde_json::from_str::<Envelope>(body) {
        return decode_envelope(envelope)
            .err()
            .unwrap_or_else(|| format!("瓜子接口 HTTP {code}"));
    }
    let body = body.trim();
    if body.is_empty() {
        format!("瓜子接口 HTTP {code}")
    } else {
        let preview: String = body.chars().take(120).collect();
        format!("瓜子接口 HTTP {code}: {preview}")
    }
}

/// Merge GuaZi into the existing TYZB match groups by team pair.
///
/// TYZB exposes three useful categories per match: 中文解说 / 直播 / 原声.
/// GuaZi exposes 中文 / 海外. We keep TYZB's 直播 room and prefer GuaZi for
/// 中文 and 原声, resulting in the same three line buttons users saw in the
/// phone and TV builds.
#[allow(dead_code)]
pub fn merge(groups: &mut Vec<MatchGroup>, items: Vec<GuaItem>, live_only: bool) {
    let mut lookup: HashMap<String, usize> = groups
        .iter()
        .enumerate()
        .map(|(index, group)| (team_key(&group.home, &group.away), index))
        .collect();

    for item in items {
        if item.mid == 0 || item.home.name.is_empty() || item.visiting.name.is_empty() {
            continue;
        }
        if live_only && item.m_status != 1 {
            continue;
        }
        if item.lines().next().is_none() {
            continue;
        }

        let key = team_key(&item.home.name, &item.visiting.name);
        let index = if let Some(index) = lookup.get(&key).copied() {
            index
        } else {
            let status = match item.m_status {
                1 => "live",
                2 => "finished",
                _ => "upcoming",
            };
            groups.push(MatchGroup {
                match_id: item.mid,
                league: item.event_name.clone(),
                home: item.home.name.clone(),
                away: item.visiting.name.clone(),
                home_score: score(&item.home.score),
                away_score: score(&item.visiting.score),
                status: status.to_string(),
                period: period_text(&item.match_status_info),
                start_epoch: item.match_time,
                start_text: format_beijing(item.match_time),
                heat: 0,
                home_logo: item.home.logo.clone(),
                away_logo: item.visiting.logo.clone(),
                lines: Vec::new(),
                line_count: 0,
            });
            let index = groups.len() - 1;
            lookup.insert(key, index);
            index
        };

        let group = &mut groups[index];
        if group.start_epoch == 0 {
            group.start_epoch = item.match_time;
            group.start_text = format_beijing(item.match_time);
        }
        if group.home_logo.is_empty() {
            group.home_logo = item.home.logo.clone();
        }
        if group.away_logo.is_empty() {
            group.away_logo = item.visiting.logo.clone();
        }
        if group.home_score == 0 && group.away_score == 0 {
            group.home_score = score(&item.home.score);
            group.away_score = score(&item.visiting.score);
        }
        if item.m_status == 1 {
            group.status = "live".to_string();
            let period = period_text(&item.match_status_info);
            if !period.is_empty() {
                group.period = period;
            }
        } else if group.status.is_empty() {
            group.status = if item.m_status == 2 {
                "finished".to_string()
            } else {
                "upcoming".to_string()
            };
        }

        for (line_index, line) in item.lines().enumerate() {
            let kind = line_kind(&line.name);
            let candidate = Line {
                id: item.mid.saturating_mul(10).saturating_add(line_index as i64),
                room_id: format!("gua:{}", item.mid),
                name: clean_label(&line.name),
                url: line.url.clone(),
                category: category_for(kind),
                category_label: category_label_for(kind).to_string(),
                heat: 0,
            };

            if let Some(existing) = group
                .lines
                .iter()
                .position(|current| line_kind(&current.name) == kind)
            {
                // The direct TYZB room is the third line; keep it. GuaZi wins
                // for the Chinese and original-audio feeds.
                if kind != KIND_LIVE {
                    group.lines[existing] = candidate;
                }
            } else {
                group.lines.push(candidate);
            }
        }

        group.lines.retain(|line| !line.url.is_empty());
        let mut seen = std::collections::HashSet::new();
        group.lines.retain(|line| seen.insert(line.url.clone()));
        group
            .lines
            .sort_by_key(|line| line_kind(&line.name));
        group.line_count = group.lines.len();
    }
}

const KIND_CHINESE: u8 = 0;
const KIND_LIVE: u8 = 1;
const KIND_ORIGINAL: u8 = 2;
const KIND_OTHER: u8 = 3;

fn line_kind(name: &str) -> u8 {
    let lower = name.to_lowercase();
    if lower.contains("中文") || lower.contains("解说") {
        KIND_CHINESE
    } else if lower.contains("直播") {
        KIND_LIVE
    } else if lower.contains("原声")
        || lower.contains("外语")
        || lower.contains("海外")
        || lower.contains("英文")
        || lower.contains("english")
        || lower.contains("hd-en")
    {
        KIND_ORIGINAL
    } else {
        KIND_OTHER
    }
}

fn category_for(kind: u8) -> i64 {
    match kind {
        KIND_CHINESE => 3,
        KIND_LIVE => 1,
        KIND_ORIGINAL => 2,
        _ => 0,
    }
}

fn category_label_for(kind: u8) -> &'static str {
    match kind {
        KIND_CHINESE => "解说",
        KIND_LIVE => "直播",
        KIND_ORIGINAL => "原声",
        _ => "线路",
    }
}

fn team_key(home: &str, away: &str) -> String {
    let mut teams = [normalize_team(home), normalize_team(away)];
    teams.sort();
    teams.join("|")
}

fn normalize_team(value: &str) -> String {
    let mut name: String = value
        .chars()
        .filter(|ch| !ch.is_whitespace() && *ch != '·' && *ch != '-' && *ch != '_')
        .collect::<String>()
        .to_lowercase();
    if name.ends_with('队') {
        name.pop();
    }
    name
}

fn score(value: &Value) -> i64 {
    value
        .as_i64()
        .or_else(|| value.as_str().and_then(|text| text.parse::<i64>().ok()))
        .unwrap_or(0)
}

/// Upstream `match_status_info` already carries the human period for a live
/// match: 上半场 / 下半场 for football, 第一节..第四节 for basketball.
fn period_text(value: &str) -> String {
    value.trim().to_string()
}

fn encrypt(value: &str) -> Result<String, String> {
    let cipher = Aes128CbcEnc::new(KEY.into(), IV.into());
    let encrypted = cipher.encrypt_padded_vec_mut::<Pkcs7>(value.as_bytes());
    Ok(STANDARD.encode(encrypted))
}

fn decrypt(value: &str) -> Result<String, String> {
    let bytes = STANDARD
        .decode(value.trim())
        .map_err(|e| format!("瓜子 Base64 解码失败: {e}"))?;
    let cipher = Aes128CbcDec::new(KEY.into(), IV.into());
    let plain = cipher
        .decrypt_padded_vec_mut::<Pkcs7>(&bytes)
        .map_err(|_| "瓜子 AES 解密失败".to_string())?;
    String::from_utf8(plain).map_err(|e| format!("瓜子解密文本无效: {e}"))
}

#[cfg(test)]
mod tests {
    use super::*;

    fn line(name: &str, url: &str) -> Line {
        Line {
            id: 1,
            room_id: String::new(),
            name: name.to_string(),
            url: url.to_string(),
            category: 3,
            category_label: String::new(),
            heat: 0,
        }
    }

    #[test]
    fn merge_keeps_three_semantic_lines() {
        let mut groups = vec![MatchGroup {
            match_id: 48262,
            league: "NBA".into(),
            home: "独行侠".into(),
            away: "快船".into(),
            home_score: 23,
            away_score: 26,
            status: "live".into(),
            period: String::new(),
            start_epoch: 1_795_280_400,
            start_text: String::new(),
            heat: 10,
            home_logo: String::new(),
            away_logo: String::new(),
            lines: vec![
                line("中文解说23", "https://tyzb/cn.m3u8"),
                line("直播16", "https://tyzb/live.m3u8"),
                line("原声23", "https://tyzb/en.m3u8"),
            ],
            line_count: 3,
        }];
        let item = GuaItem {
            mid: 8_466_716,
            match_id: 3_931_718,
            event_name: "NBA".into(),
            match_time: 1_795_280_400,
            m_status: 1,
            home: Team {
                name: "独行侠".into(),
                ..Default::default()
            },
            visiting: Team {
                name: "快船".into(),
                ..Default::default()
            },
            line_list: vec![
                GuaLine {
                    name: "中文".into(),
                    url: "https://gua/cn.m3u8".into(),
                },
                GuaLine {
                    name: "海外".into(),
                    url: "https://gua/en.m3u8".into(),
                },
            ],
            ..Default::default()
        };

        merge(&mut groups, vec![item], false);
        assert_eq!(groups.len(), 1);
        assert_eq!(groups[0].lines.len(), 3);
        assert_eq!(groups[0].lines[0].url, "https://gua/cn.m3u8");
        assert_eq!(groups[0].lines[1].url, "https://tyzb/live.m3u8");
        assert_eq!(groups[0].lines[2].url, "https://gua/en.m3u8");
    }

    #[test]
    fn aes_roundtrip() {
        let text = r#"{"frame":"0","hot":"1","tag":"0","type":"0"}"#;
        assert_eq!(decrypt(&encrypt(text).unwrap()).unwrap(), text);
    }

    #[test]
    fn envelope_accepts_server_error_array_data() {
        let envelope: Envelope =
            serde_json::from_str(r#"{"code":500,"name":"","message":"服务器异常","data":[]}"#)
                .unwrap();
        assert_eq!(envelope.code, 500);
        assert!(envelope.data.is_empty());
        let error = decode_envelope(envelope).unwrap_err();
        assert!(error.contains("500"));
        assert!(error.contains("服务器异常"));
    }

    #[test]
    fn empty_success_data_is_reported() {
        let envelope: Envelope =
            serde_json::from_str(r#"{"code":200,"message":"ok","data":[]}"#).unwrap();
        assert_eq!(
            decode_envelope(envelope).unwrap_err(),
            "瓜子接口返回空数据: ok"
        );
    }

    #[test]
    fn item_lines_skip_blue_ray_and_empty_urls() {
        let item = GuaItem {
            mid: 42,
            line_list: vec![
                GuaLine {
                    name: "中文解说".into(),
                    url: "https://gua/zh.m3u8".into(),
                },
                GuaLine {
                    name: "蓝光".into(),
                    url: "https://gua/blue.m3u8".into(),
                },
                GuaLine {
                    name: "空".into(),
                    url: String::new(),
                },
            ],
            live_line: vec![GuaLine {
                name: "原声".into(),
                url: "https://gua/en.m3u8".into(),
            }],
            ..Default::default()
        };
        let lines = lines_for_item(&item);
        assert_eq!(lines.len(), 2);
        assert_eq!(lines[0].name, "中文解说");
        assert_eq!(lines[1].name, "原声");
        assert_eq!(lines[0].room_id, "gua:42");
    }

    #[test]
    fn detail_expands_nested_line_groups() {
        let value = serde_json::json!({
            "mid": 8509165,
            "live_line": [
                {
                    "name": "中文解说",
                    "m3u8": "https://gua/zh.m3u8"
                }
            ],
            "lines": [
                {
                    "name": "中文线路",
                    "list": [
                        {
                            "name": "中文",
                            "m3u8": "https://gua/zh.m3u8"
                        },
                        {
                            "name": "高清",
                            "m3u8": "https://gua/sd.m3u8"
                        }
                    ]
                },
                {
                    "name": "海外线路",
                    "list": [
                        {
                            "name": "英文",
                            "m3u8": "https://gua/en.m3u8"
                        }
                    ]
                }
            ]
        });
        let lines = detail_lines_from_value(8509165, &value);
        assert_eq!(lines.len(), 3);
        assert!(lines.iter().any(|line| line.url == "https://gua/zh.m3u8"));
        assert!(lines.iter().any(|line| line.url == "https://gua/sd.m3u8"));
        assert!(lines.iter().any(|line| line.url == "https://gua/en.m3u8"));
    }
}
