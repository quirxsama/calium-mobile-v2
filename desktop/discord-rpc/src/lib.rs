//! Opt-in Discord activity over a local socket. All IPC stays off the player thread.
mod ipc;

use serde::Deserialize;
use std::{
    io, thread,
    time::{SystemTime, UNIX_EPOCH},
};
use tokio::sync::watch;

/// Pass the anime title (not the source filename) only while video is playing.
/// Positions and lengths are seconds. The host supplies the catalog ID from the trusted route.
#[derive(Clone, Debug, Deserialize)]
#[serde(deny_unknown_fields)]
pub struct Playback {
    pub title: String,
    #[serde(skip)]
    pub anime_id: Option<String>,
    pub poster: Option<String>,
    pub episode_title: Option<String>,
    pub season: Option<u32>,
    pub episode: Option<u32>,
    pub position_secs: u64,
    pub duration_secs: Option<u64>,
}

#[derive(Clone, Debug)]
struct Activity {
    title: String,
    episode: Option<String>,
    poster: Option<String>,
    anime_id: Option<String>,
    start: u64,
    end: Option<u64>,
}

fn now() -> u64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .unwrap_or_default()
        .as_secs()
}

fn display_text(input: &str) -> Option<String> {
    let text = input.trim();
    let lower = text.to_ascii_lowercase();
    if text.is_empty()
        || text.chars().any(char::is_control)
        || [
            "//",
            "magnet:",
            "data:",
            "bearer ",
            "cookie:",
            "token=",
            "session=",
            "authorization:",
            "api_key=",
            ".m3u8",
            ".mp4",
            "%2f",
            "\\",
        ]
        .iter()
        .any(|word| lower.contains(word))
    {
        return None;
    }
    let mut length = text.len().min(128);
    while !text.is_char_boundary(length) {
        length -= 1;
    }
    Some(text[..length].trim_end().to_owned())
}

// The Anizium asset proxy can carry private media credentials. Only accept simple
// public poster paths, never a proxy, arbitrary authority, encoded path or query.
fn public_poster(value: &str) -> bool {
    let Some(path) = [
        "https://image.tmdb.org/t/p/",
        "https://s4.anilist.co/file/anilistcdn/media/anime/cover/",
        "https://cdn.myanimelist.net/images/anime/",
    ]
    .iter()
    .find_map(|base| value.strip_prefix(base)) else {
        return false;
    };
    value.len() <= 256
        && path
            .split('/')
            .all(|part| !part.is_empty() && !part.starts_with('.'))
        && path
            .bytes()
            .all(|b| b.is_ascii_alphanumeric() || b"-_./".contains(&b))
        && path
            .rsplit_once('.')
            .is_some_and(|(_, ext)| matches!(ext, "jpg" | "jpeg" | "png" | "webp"))
}

impl Playback {
    fn activity(self, at: u64) -> Option<Activity> {
        let mut details = display_text(&self.title)?;
        if details.chars().count() == 1 {
            details.push_str(" · Calium");
        }
        let start = at.checked_sub(self.position_secs)?;
        let end = match self.duration_secs {
            Some(0) | None => None,
            Some(duration) if duration <= self.position_secs => return None,
            Some(duration) => Some(start.checked_add(duration)?),
        };
        Some(Activity {
            title: details,
            anime_id: self.anime_id.filter(|id| {
                (1..=64).contains(&id.len())
                    && id
                        .bytes()
                        .all(|b| b.is_ascii_alphanumeric() || b"-_".contains(&b))
            }),
            poster: self.poster.filter(|url| public_poster(url)),
            episode: self.episode.map(|ep| {
                let label = match self.season {
                    Some(season) => format!("S{season:02} E{ep:02}"),
                    None => format!("E{ep:02}"),
                };
                self.episode_title
                    .as_deref()
                    .and_then(display_text)
                    .and_then(|name| display_text(&format!("{label} · {name}")))
                    .unwrap_or(label)
            }),
            start,
            end,
        })
    }
}

impl Activity {
    // Timer rounding and player ticks do not need another Discord update.
    fn equivalent(&self, other: &Self) -> bool {
        self.title == other.title
            && self.anime_id == other.anime_id
            && self.poster == other.poster
            && self.episode == other.episode
            && self.start.abs_diff(other.start) <= 2
            && match (self.end, other.end) {
                (Some(a), Some(b)) => a.abs_diff(b) <= 2,
                (None, None) => true,
                _ => false,
            }
    }
}

#[derive(Default)]
struct State {
    enabled: bool,
    exiting: bool,
    activity: Option<Activity>,
}

/// One instance per app. The watch channel keeps only the latest playback snapshot.
pub struct DiscordPresence {
    state: watch::Sender<State>,
    worker: Option<thread::JoinHandle<()>>,
}

impl DiscordPresence {
    /// The public Application ID from Discord's Developer Portal, never a secret or bot token.
    /// No socket is opened until the user opts in *and* starts watching.
    pub fn new(application_id: &str) -> io::Result<Self> {
        let id = application_id.trim();
        if !(17..=20).contains(&id.len())
            || id.starts_with('0')
            || !id.bytes().all(|b| b.is_ascii_digit())
            || id.parse::<u64>().is_err()
        {
            return Err(io::Error::new(
                io::ErrorKind::InvalidInput,
                "invalid Discord application ID",
            ));
        }
        let id = id.to_owned();
        let runtime = tokio::runtime::Builder::new_current_thread()
            .enable_io()
            .enable_time()
            .build()?;
        let (state, rx) = watch::channel(State::default());
        let worker = thread::Builder::new()
            .name("calium-discord".into())
            .spawn(move || {
                runtime.block_on(ipc::run(id, rx, ipc::connect));
            })?;
        Ok(Self {
            state,
            worker: Some(worker),
        })
    }

    /// Disabling forgets the current title. Re-enabling requires a fresh playback event.
    pub fn set_enabled(&self, enabled: bool) {
        self.state.send_if_modified(|state| {
            if state.enabled == enabled {
                return false;
            }
            *state = State {
                enabled,
                ..State::default()
            };
            true
        });
    }

    pub fn update(&self, playback: Playback) {
        self.state.send_if_modified(|state| {
            if !state.enabled {
                return false;
            }
            let next = playback.activity(now());
            match (&state.activity, &next) {
                (Some(a), Some(b)) if a.equivalent(b) => return false,
                (None, None) => return false,
                _ => {}
            }
            state.activity = next;
            true
        });
    }

    /// Call on pause, stop, player close, or logout.
    pub fn clear(&self) {
        self.state
            .send_if_modified(|state| state.activity.take().is_some());
    }
}

impl Drop for DiscordPresence {
    fn drop(&mut self) {
        // The worker cancels discovery and retry sleeps on shutdown. IPC writes have a timeout.
        self.state.send_replace(State {
            exiting: true,
            ..State::default()
        });
        if let Some(worker) = self.worker.take() {
            let _ = worker.join();
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn playback(title: &str) -> Playback {
        Playback {
            title: title.to_owned(),
            anime_id: None,
            poster: None,
            episode_title: None,
            season: Some(2),
            episode: Some(5),
            position_secs: 60,
            duration_secs: Some(1500),
        }
    }

    #[test]
    fn only_explicitly_enabled_playback_can_be_published() {
        fn check_send_sync<T: Send + Sync>() {}
        check_send_sync::<DiscordPresence>();

        let (state, rx) = watch::channel(State::default());
        let rpc = DiscordPresence {
            state,
            worker: None,
        };
        rpc.update(playback("Example"));
        assert!(rx.borrow().activity.is_none());
        rpc.set_enabled(true);
        assert!(rx.borrow().activity.is_none());
        rpc.update(playback("Example"));
        assert!(rx.borrow().activity.is_some());
        rpc.clear();
        assert!(rx.borrow().activity.is_none());
        rpc.update(playback("Example"));
        rpc.set_enabled(false);
        rpc.set_enabled(true);
        assert!(rx.borrow().activity.is_none());
        drop(rpc);
        assert!(rx.borrow().exiting);
    }

    #[test]
    fn never_accepts_secrets_or_source_urls() {
        for id in ["", "token", "11111111111111111111a", "00000000000000000"] {
            assert!(DiscordPresence::new(id).is_err());
        }
        for title in [
            " ",
            "https://example.org/media?token=secret",
            "Bearer private",
            "line\nbreak",
        ] {
            assert!(playback(title).activity(120).is_none());
        }
        assert!(serde_json::from_str::<Playback>(
            r#"{"title":"Example","position_secs":0,"url":"secret"}"#
        )
        .is_err());
    }

    #[test]
    fn rounds_ticks_but_keeps_seeks_and_episode_switches() {
        let mut item = playback("旅".repeat(64).as_str());
        let first = item.clone().activity(160).unwrap();
        assert_eq!(first.title.len(), 126);
        assert_eq!(first.episode.as_deref(), Some("S02 E05"));
        assert_eq!((first.start, first.end), (100, Some(1600)));
        item.position_secs += 3;
        assert!(first.equivalent(&item.clone().activity(164).unwrap()));
        item.episode = Some(6);
        assert!(!first.equivalent(&item.clone().activity(164).unwrap()));
        item.episode = Some(5);
        item.position_secs += 30;
        assert!(!first.equivalent(&item.clone().activity(164).unwrap()));
        item.position_secs = 1500;
        assert!(item.activity(1800).is_none());
    }
}
