use serde::{Deserialize, Serialize};

fn d_i64() -> i64 {
    0
}
fn d_string() -> String {
    String::new()
}

#[derive(Debug, Deserialize)]
pub struct Envelope<T> {
    pub code: i64,
    #[serde(default = "d_string")]
    pub message: String,
    pub data: T,
    #[serde(default = "d_i64")]
    pub server_time: i64,
}

#[derive(Debug, Clone, Deserialize, Default)]
pub struct MatchInfo {
    #[serde(default = "d_i64")]
    pub match_id: i64,
    #[serde(default = "d_string")]
    pub home_team: String,
    #[serde(default = "d_string")]
    pub away_team: String,
    #[serde(default = "d_string")]
    pub home_team_logo: String,
    #[serde(default = "d_string")]
    pub away_team_logo: String,
    #[serde(default = "d_i64")]
    pub home_score: i64,
    #[serde(default = "d_i64")]
    pub away_score: i64,
    #[serde(default = "d_string")]
    pub league_name: String,
    #[serde(default = "d_string")]
    pub status: String,
    #[serde(default = "d_i64")]
    pub match_time: i64,
}

#[derive(Debug, Clone, Deserialize, Default)]
pub struct LiveItem {
    #[serde(default = "d_i64")]
    pub archor_id: i64,
    #[serde(default = "d_i64")]
    pub id: i64,
    #[serde(default = "d_string")]
    pub room_id: String,
    #[serde(default = "d_string")]
    pub name: String,
    #[serde(default = "d_string")]
    pub status: String,
    #[serde(default = "d_i64")]
    pub category: i64,
    #[serde(default = "d_string")]
    pub stream_url: String,
    #[serde(default = "d_string")]
    pub title: String,
    #[serde(default = "d_string")]
    pub screenshot: String,
    #[serde(default = "d_string")]
    pub notice: String,
    #[serde(default = "d_i64")]
    pub match_id: i64,
    #[serde(default = "d_i64")]
    pub nami_id: i64,
    #[serde(default = "d_i64")]
    pub heat: i64,
    #[serde(default = "d_string")]
    pub league_name: String,
    #[serde(default = "d_string")]
    pub home_team: String,
    #[serde(default = "d_string")]
    pub away_team: String,
    #[serde(default = "d_i64")]
    pub home_score: i64,
    #[serde(default = "d_i64")]
    pub away_score: i64,
    #[serde(default)]
    pub match_info: Option<MatchInfo>,
}

impl LiveItem {
    pub fn line_id(&self) -> i64 {
        if self.archor_id != 0 {
            self.archor_id
        } else {
            self.id
        }
    }
}

#[derive(Debug, Clone, Deserialize, Serialize, Default)]
pub struct RecordingItem {
    #[serde(default = "d_i64")]
    pub match_id: i64,
    #[serde(default = "d_i64")]
    pub nami_id: i64,
    #[serde(default = "d_string", rename = "type")]
    pub type_: String,
    #[serde(default = "d_string")]
    pub league_name: String,
    #[serde(default = "d_string")]
    pub home_team: String,
    #[serde(default = "d_string")]
    pub away_team: String,
    #[serde(default = "d_string")]
    pub home_team_logo: String,
    #[serde(default = "d_string")]
    pub away_team_logo: String,
    #[serde(default = "d_i64")]
    pub home_score: i64,
    #[serde(default = "d_i64")]
    pub away_score: i64,
    #[serde(default = "d_string")]
    pub status: String,
    #[serde(default = "d_string")]
    pub start_time: String,
    #[serde(default = "d_i64")]
    pub recording_count: i64,
    #[serde(default = "d_string")]
    pub cover_image: String,
}

#[derive(Debug, Clone, Deserialize, Default)]
pub struct Replay {
    #[serde(default = "d_i64")]
    pub id: i64,
    #[serde(default = "d_string")]
    pub title: String,
    #[serde(default = "d_string")]
    pub video_url: String,
    #[serde(default = "d_string")]
    pub cover_image: String,
    #[serde(default = "d_string")]
    pub duration: String,
}

#[derive(Debug, Clone, Deserialize, Default)]
pub struct ReplayData {
    #[serde(default)]
    pub r#match: Option<MatchInfo>,
    #[serde(default)]
    pub replays: Vec<Replay>,
    #[serde(default)]
    pub is_cached: bool,
}

#[derive(Debug, Clone, Serialize)]
pub struct Line {
    pub id: i64,
    pub room_id: String,
    pub name: String,
    pub url: String,
    pub category: i64,
    pub category_label: String,
    pub heat: i64,
}

#[derive(Debug, Clone, Serialize)]
pub struct MatchGroup {
    pub match_id: i64,
    pub league: String,
    pub home: String,
    pub away: String,
    pub home_score: i64,
    pub away_score: i64,
    pub status: String,
    pub period: String,
    pub start_epoch: i64,
    pub start_text: String,
    pub heat: i64,
    pub home_logo: String,
    pub away_logo: String,
    pub lines: Vec<Line>,
    pub line_count: usize,
}

#[derive(Debug, Clone, Serialize)]
pub struct HomePayload {
    pub server_time: i64,
    pub fetched_at: i64,
    pub groups: Vec<MatchGroup>,
}

#[derive(Debug, Clone, Serialize)]
pub struct ReplayPayload {
    pub match_id: i64,
    pub league: String,
    pub home: String,
    pub away: String,
    pub home_score: i64,
    pub away_score: i64,
    pub start_time: String,
    pub lines: Vec<Line>,
}

#[derive(Debug, Clone, Serialize)]
pub struct RecordingsPayload {
    pub page: i64,
    pub items: Vec<RecordingItem>,
}
