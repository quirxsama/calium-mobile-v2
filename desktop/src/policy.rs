use calium_discord_rpc::Playback;
use serde::{Deserialize, Serialize};
use std::{fs, io, path::Path};
use url::Url;

pub const DISCORD_APP: &str = "1583088989726838846";

#[derive(Debug, Clone, Copy, PartialEq, Eq, Deserialize, Serialize)]
#[serde(deny_unknown_fields)]
pub struct Preferences {
    pub discord_enabled: bool,
    pub open_subtitles: bool,
    #[serde(default)]
    pub main_story_only: bool,
}

impl Default for Preferences {
    fn default() -> Self {
        Self {
            discord_enabled: false,
            main_story_only: false,
            open_subtitles: true,
        }
    }
}

impl Preferences {
    pub fn load(path: &Path) -> Self {
        match fs::read(path) {
            Ok(bytes) => serde_json::from_slice(&bytes).unwrap_or(Self::disabled()),
            Err(e) if e.kind() == io::ErrorKind::NotFound => Self::default(),
            Err(_) => Self::disabled(),
        }
    }

    fn disabled() -> Self {
        Self {
            discord_enabled: false,
            main_story_only: false,
            open_subtitles: false,
        }
    }

    pub fn save(&self, path: &Path) -> io::Result<()> {
        let temp = path.with_extension(format!("{}.tmp", std::process::id()));
        fs::write(&temp, serde_json::to_vec(self)?)?;
        fs::rename(temp, path)
    }
}

// Only the local, bundled control strip can send these commands.
#[derive(Debug, Deserialize)]
#[serde(tag = "action", rename_all = "lowercase", deny_unknown_fields)]
pub enum Control {
    Downloads,
    Download,
    Cancel,
    Offline { key: String },
    Remove { key: String },
    Open,
    Ready,
    Home,
    Library,
    Calendar,
    Back,
    Forward,
    Reload,
    Fullscreen,
    Expand,
    Collapse,
    Save(Preferences),
}

#[derive(Debug, Deserialize)]
#[serde(tag = "kind", rename_all = "lowercase", deny_unknown_fields)]
pub enum SiteEvent {
    #[cfg(target_os = "linux")]
    Media {
        playing: bool,
    },
    Ready,
    Playing(Playback),
    Clear,
    Settings,
    Fullscreen,
    Enter,
    Leave,
}

pub fn trusted(url: &str) -> bool {
    Url::parse(url).is_ok_and(|url| {
        url.scheme() == "https"
            && url.host_str() == Some("calium.fun")
            && url.port().is_none()
            && url.username().is_empty()
            && url.password().is_none()
    })
}

pub fn parse_site(url: &str, json: &str) -> Option<SiteEvent> {
    if json.len() > 2048 || !trusted(url) {
        return None;
    }
    let mut event = serde_json::from_str(json).ok()?;
    if let SiteEvent::Playing(ref mut playback) = event {
        let url = Url::parse(url).ok()?;
        let mut path: Vec<_> = url.path_segments()?.collect();
        if path.last() == Some(&"") {
            path.pop();
        }
        if !matches!(path.as_slice(), ["izle", anime, episode] if !anime.is_empty() && !episode.is_empty())
            || playback.title.len() > 512
            || playback.position_secs > 604800
            || playback.duration_secs.is_some_and(|d| d > 604800)
        {
            return None;
        }
        playback.anime_id = Some(path[1].to_owned());
    }
    Some(event)
}

#[cfg(test)]
mod tests {
    use super::*;

    const PLAY: &str = r#"{"kind":"playing","title":"Bir anime","episode":2,"season":1,"position_secs":12,"duration_secs":1300}"#;

    #[test]
    fn commands_are_separate_and_activity_is_watch_only() {
        let watch = "https://calium.fun/izle/42/1234";
        let Some(SiteEvent::Playing(item)) =
            parse_site("https://calium.fun/izle/42/1234/?token=private", PLAY)
        else {
            panic!()
        };
        assert_eq!(item.anime_id.as_deref(), Some("42"));
        assert!(parse_site(watch, &PLAY.replace("1300", "1300, \"anime_id\":\"99\"")).is_none());
        assert!(parse_site("https://calium.fun/anime/42", PLAY).is_none());
        assert!(
            parse_site(
                watch,
                r#"{"action":"save","discord_enabled":true,"open_subtitles":false}"#
            )
            .is_none()
        );
        assert!(parse_site(watch, &PLAY.replace("1300", "1300, \"url\":\"private\"")).is_none());
        assert!(serde_json::from_str::<Control>(PLAY).is_err());
        let cmd = serde_json::from_str::<Control>(
            r#"{"action":"save","discord_enabled":true,"open_subtitles":false}"#,
        )
        .unwrap();
        assert!(matches!(cmd, Control::Save(p) if p.discord_enabled && !p.open_subtitles));
    }

    #[test]
    fn rejects_lookalikes_and_external_documents() {
        for url in [
            "http://calium.fun",
            "https://calium.fun.other",
            "https://other@calium.fun",
            "https://calium.fun:8443",
            "file:///test",
            "https://calium.fun@other.example/izle/1/2",
        ] {
            assert!(!trusted(url));
        }
        assert!(trusted("https://calium.fun/"));
        assert!(DISCORD_APP.parse::<u64>().is_ok());
    }

    #[test]
    fn opt_in_and_explicit_opt_out_survive_restart() {
        let path =
            std::env::temp_dir().join(format!("calium-settings-{}.json", std::process::id()));
        let _ = fs::remove_file(&path);
        let prefs = Preferences::load(&path);
        assert!(!prefs.discord_enabled && prefs.open_subtitles && !prefs.main_story_only);
        fs::write(&path, br#"{"discord_enabled":true,"open_subtitles":false}"#).unwrap();
        let legacy = Preferences::load(&path);
        assert!(legacy.discord_enabled && !legacy.open_subtitles && !legacy.main_story_only);
        let saved = Preferences {
            discord_enabled: true,
            main_story_only: true,
            open_subtitles: false,
        };
        saved.save(&path).unwrap();
        assert_eq!(Preferences::load(&path), saved);
        fs::write(&path, b"{").unwrap();
        assert_eq!(Preferences::load(&path), Preferences::disabled());
        fs::remove_file(path).unwrap();
    }
}
