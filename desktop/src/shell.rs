use crate::platform;
use crate::policy::{Control, DISCORD_APP, Preferences, SiteEvent, parse_site, trusted};
use calium_discord_rpc::DiscordPresence;
use std::{
    fs, io,
    path::PathBuf,
    time::{Duration, Instant},
};
use tao::{
    dpi::LogicalSize,
    event::{Event, WindowEvent},
    event_loop::{ControlFlow, EventLoopBuilder},
    window::{Fullscreen, Window},
};
use wry::{NewWindowResponse, WebContext, WebView, WebViewBuilder};

const HOME: &str = "https://calium.fun/";
const SHORTCUTS: &str = r#"
(() => {
  if (window !== top || location.origin !== 'https://calium.fun') return;
  window.__caliumPresenceEnabled = false;
  window.__caliumOpenSubtitlesEnabled = false;
  const send = kind => window.ipc.postMessage(JSON.stringify({kind}));
  document.addEventListener('fullscreenchange', () => send(document.fullscreenElement ? 'enter' : 'leave'));
  window.addEventListener('keydown', e => {
    if (e.repeat) return;
    if (e.key === 'F11') send('fullscreen');
    else if (e.ctrlKey && e.code === 'Comma') send('settings');
    else if (e.key === 'Escape' && !document.fullscreenElement) { send('leave'); return; }
    else return;
    e.preventDefault();
  }, true);
  window.addEventListener('pageshow', () => send('ready'));
})();
"#;

pub(crate) enum Message {
    #[cfg(target_os = "linux")]
    Media(&'static str),
    Download(String, bool),
    Panel(Control),
    Site(SiteEvent),
    Navigating,
}

struct Shell {
    downloads: crate::downloads::Downloads,
    local: Option<std::process::Child>,
    strip: WebView,
    content: WebView,
    _context: WebContext,
    window: Window,
    expanded: bool,
    settings: Preferences,
    path: PathBuf,
    discord: Option<DiscordPresence>,
    expires: Option<Instant>,
}

impl Shell {
    fn layout(&self) {
        platform::layout(&self.window, &self.strip, &self.content, self.expanded);
    }

    fn fullscreen(&mut self, enabled: bool) {
        if enabled != self.window.fullscreen().is_some() {
            self.window
                .set_fullscreen(enabled.then_some(Fullscreen::Borderless(None)));
            self.layout();
            let _ = self.content.focus();
        }
    }

    fn configure_panel(&self) {
        let mut json = serde_json::json!(self.settings);
        json["native_player"] = crate::native::available().into();
        let _ = self
            .strip
            .evaluate_script(&format!("window.caliumConfigure({json})"));
    }

    fn configure_site(&self) {
        // No secrets or user-provided strings are inserted into JavaScript.
        let _ = self.content.evaluate_script(&format!(
            r#"
            if (location.origin === 'https://calium.fun') {{
              window.__caliumPresenceEnabled = {presence};
              window.__caliumOpenSubtitlesEnabled = {subs};
              window.dispatchEvent(new CustomEvent('calium-story', {{detail: {story}}}));
              window.dispatchEvent(new CustomEvent('calium-presence', {{detail: {presence}}}));
              window.dispatchEvent(new CustomEvent('calium-subtitles', {{detail: {subs}}}));
            }}"#,
            story = self.settings.main_story_only,
            presence = self.settings.discord_enabled,
            subs = self.settings.open_subtitles
        ));
    }

    fn clear(&mut self) {
        self.expires = None;
        if let Some(rpc) = &self.discord {
            rpc.clear();
        }
    }

    fn save(&mut self, next: Preferences) -> io::Result<()> {
        if next.discord_enabled && self.discord.is_none() {
            self.discord = Some(DiscordPresence::new(DISCORD_APP)?);
        }
        next.save(&self.path)?;
        if !next.discord_enabled {
            self.clear();
        }
        if let Some(rpc) = &self.discord {
            rpc.set_enabled(next.discord_enabled);
        }
        self.settings = next;
        self.configure_site();
        self.configure_panel();
        Ok(())
    }

    fn stop_local(&mut self) {
        if let Some(mut child) = self.local.take() {
            let _ = child.kill();
            let _ = child.wait();
        }
    }

    fn play_local(&mut self, path: &std::path::Path) {
        match crate::native::play(path) {
            Ok(child) => {
                self.stop_local();
                self.local = Some(child);
                self.clear();
                let _ = self
                    .content
                    .evaluate_script("document.querySelectorAll('video').forEach(v => v.pause())");
            }
            Err(_) => self.player_error(),
        }
    }

    fn player_error(&self) {
        let _ = self.strip.evaluate_script("window.caliumPlayerError()");
    }

    fn show_downloads(&self, message: &str) {
        let state = serde_json::json!({"keys":self.downloads.list(),"busy":self.downloads.busy(),"message":message});
        let _ = self
            .strip
            .evaluate_script(&format!("window.caliumDownloads({state})"));
    }

    fn panel(&mut self, cmd: Control) {
        match cmd {
            Control::Downloads => self.show_downloads(""),
            Control::Download => {
                if self.downloads.start(&self.content).is_err() {
                    self.show_downloads("Oynatıcıya ulaşılamadı.")
                } else {
                    self.show_downloads("İndirme başlatılıyor…")
                }
            }
            Control::Cancel => {
                self.downloads.cancel();
                self.show_downloads("İptal ediliyor…");
            }
            Control::Offline { key } => {
                if let Some(path) = self.downloads.file(&key) {
                    self.play_local(&path)
                } else {
                    self.show_downloads("Dosya bulunamadı.")
                }
            }
            Control::Remove { key } => {
                let removed = self
                    .downloads
                    .file(&key)
                    .is_some_and(|p| fs::remove_file(p).is_ok());
                self.show_downloads(if removed {
                    "Silindi."
                } else {
                    "Dosya silinemedi."
                });
            }
            Control::Ready => self.configure_panel(),
            Control::Open => {
                if let Some(path) = crate::native::choose(&self.window) {
                    self.play_local(&path);
                }
            }
            Control::Expand | Control::Collapse => {
                self.expanded = matches!(cmd, Control::Expand);
                self.layout();
                if !self.expanded {
                    let _ = self.content.focus();
                }
            }
            Control::Save(next) => {
                if self.save(next).is_err() {
                    let _ = self.strip.evaluate_script(
                        "window.caliumError('Ayarlar kaydedilemedi. Lütfen tekrar dene.')",
                    );
                }
            }
            Control::Fullscreen => self.fullscreen(self.window.fullscreen().is_none()),
            Control::Home => {
                let _ = self.content.load_url(HOME);
            }
            Control::Library => {
                let _ = self.content.load_url("https://calium.fun/kutuphanem");
            }
            Control::Calendar => {
                let _ = self.content.load_url("https://calium.fun/yayin-takvimi");
            }
            Control::Back => {
                let _ = self.content.go_back();
            }
            Control::Forward => {
                let _ = self.content.go_forward();
            }
            Control::Reload => {
                let _ = self.content.reload();
            }
        }
    }

    fn site(&mut self, event: SiteEvent) {
        match event {
            SiteEvent::Media { playing } => {
                if playing == Some(true) {
                    self.stop_local()
                }
            }
            SiteEvent::Ready => self.configure_site(),
            SiteEvent::Settings => {
                self.fullscreen(false);
                let _ = self.strip.focus();
                let _ = self.strip.evaluate_script("window.caliumToggleSettings()");
            }
            SiteEvent::Playing(item) => {
                if self.settings.discord_enabled
                    && let Some(rpc) = &self.discord
                {
                    rpc.update(item);
                    // The player sends a 15-second heartbeat. Bound stale activity after a renderer crash.
                    self.expires = Some(Instant::now() + Duration::from_secs(55));
                }
            }
            SiteEvent::Clear => self.clear(),
            SiteEvent::Fullscreen => self.fullscreen(self.window.fullscreen().is_none()),
            SiteEvent::Enter => self.fullscreen(true),
            SiteEvent::Leave => self.fullscreen(false),
        }
    }
}

pub fn run() -> Result<(), Box<dyn std::error::Error>> {
    let mut panel_start = std::env::var_os("CALIUM_TIMINGS")
        .filter(|value| value == "1")
        .map(|_| Instant::now());
    let mut site_start = panel_start;
    let data = platform::config_dir()?;
    fs::create_dir_all(&data)?;
    let path = data.join("desktop.json");
    let mut settings = Preferences::load(&path);
    let discord = if settings.discord_enabled {
        DiscordPresence::new(DISCORD_APP).ok()
    } else {
        None
    };
    if let Some(rpc) = &discord {
        rpc.set_enabled(true);
    } else {
        settings.discord_enabled = false;
    }

    let event_loop = EventLoopBuilder::<Message>::with_user_event().build();
    #[cfg(target_os = "linux")]
    let media = crate::media::start(event_loop.create_proxy());
    let window = platform::window()
        .with_title("Calium PC")
        .with_inner_size(LogicalSize::new(1360.0, 840.0))
        .with_min_inner_size(LogicalSize::new(800.0, 540.0))
        .build(&event_loop)?;
    let mut context = platform::context(&data);
    let panel_proxy = event_loop.create_proxy();
    // The strip is bundled HTML. It cannot navigate to a website or accept messages from the site.
    let strip = WebViewBuilder::new_with_web_context(&mut context)
        .with_background_color((15, 15, 19, 255))
        .with_hotkeys_zoom(false)
        .with_devtools(false)
        .with_html(include_str!("../web/toolbar.html"))
        .with_navigation_handler(|url| url == "about:blank")
        .with_new_window_req_handler(|_, _| NewWindowResponse::Deny)
        .with_ipc_handler(move |req| {
            if req.body().len() < 512
                && let Ok(control) = serde_json::from_str(req.body())
            {
                let _ = panel_proxy.send_event(Message::Panel(control));
            }
        });
    let strip = platform::attach(&window, strip, true)?;
    let site_proxy = event_loop.create_proxy();
    let navigation = event_loop.create_proxy();
    let content = WebViewBuilder::new_with_web_context(&mut context)
        .with_background_color((10, 10, 12, 255))
        .with_devtools(false)
        .with_url(HOME)
        .with_navigation_handler(move |url| {
            if !trusted(&url) {
                return false;
            }
            let _ = navigation.send_event(Message::Navigating);
            true
        })
        .with_new_window_req_handler(|_, _| NewWindowResponse::Deny)
        .with_initialization_script(SHORTCUTS)
        .with_initialization_script(include_str!("../web/story.js"))
        .with_initialization_script(include_str!("../web/watch.js"))
        .with_initialization_script(include_str!("../web/subtitles.js"))
        .with_ipc_handler(move |req| {
            if let Some(msg) = parse_site(&req.uri().to_string(), req.body()) {
                let _ = site_proxy.send_event(Message::Site(msg));
            }
        });
    let content = content.with_initialization_script(include_str!("../web/media.js"));
    let content = platform::attach(&window, content, false)?;
    let storage = platform::storage_dir(&data);
    let mut app = Shell {
        downloads: crate::downloads::Downloads::new(storage, event_loop.create_proxy()),
        local: None,
        strip,
        content,
        window,
        _context: context,
        settings,
        path,
        expanded: false,
        discord,
        expires: None,
    };
    app.layout();
    let mut poll_player = None;
    event_loop.run(move |event, _, flow| {
        if poll_player.is_some_and(|deadline| deadline <= Instant::now()) {
            poll_player = None;
            if let Some(child) = app.local.as_mut()
                && let Ok(Some(status)) = child.try_wait()
            {
                app.local = None;
                if !status.success() {
                    app.player_error();
                }
            }
        }
        if app.expires.is_some_and(|t| t <= Instant::now()) {
            app.clear();
        }
        match event {
            Event::WindowEvent {
                event: WindowEvent::CloseRequested,
                ..
            } => {
                app.clear();
                app.downloads.cancel();
                app.stop_local();
                drop(app.discord.take());
                *flow = ControlFlow::Exit;
                return;
            }
            Event::WindowEvent {
                event: WindowEvent::Resized(_) | WindowEvent::ScaleFactorChanged { .. },
                ..
            } => app.layout(),
            Event::UserEvent(Message::Download(message, done)) => {
                if done {
                    app.downloads.done();
                    app.show_downloads(&message);
                } else {
                    // Keep selection and keyboard focus stable during a transfer.
                    let message = serde_json::json!(message);
                    let _ = app
                        .strip
                        .evaluate_script(&format!("window.caliumProgress({message})"));
                }
            }
            Event::UserEvent(Message::Panel(command)) => {
                if matches!(command, Control::Ready)
                    && let Some(start) = panel_start.take()
                {
                    eprintln!("toolbar_ready_ms={}", start.elapsed().as_millis());
                }
                app.panel(command);
            }
            #[cfg(target_os = "linux")]
            Event::UserEvent(Message::Site(SiteEvent::Media { playing })) => {
                media.status(playing);
                app.site(SiteEvent::Media { playing });
            }
            #[cfg(target_os = "linux")]
            Event::UserEvent(Message::Media(script)) => {
                let _ = app.content.evaluate_script(script);
            }
            Event::UserEvent(Message::Site(event)) => {
                if matches!(event, SiteEvent::Ready)
                    && let Some(start) = site_start.take()
                {
                    eprintln!("site_ready_ms={}", start.elapsed().as_millis());
                }
                app.site(event);
            }
            Event::UserEvent(Message::Navigating) => {
                #[cfg(target_os = "linux")]
                media.status(None);
                app.clear();
            }
            _ => {}
        }
        let mut deadline = app.expires;
        if app.local.is_some() {
            // Keep one deadline even during mouse movement and WebView updates.
            let next = *poll_player.get_or_insert_with(|| Instant::now() + Duration::from_secs(1));
            deadline = Some(deadline.map_or(next, |t| t.min(next)));
        } else {
            poll_player = None;
        }
        *flow = deadline.map_or(ControlFlow::Wait, ControlFlow::WaitUntil);
    })
}
