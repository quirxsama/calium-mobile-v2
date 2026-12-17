use crate::policy::{Control, DISCORD_APP, Preferences, SiteEvent, parse_site, trusted};
use calium_discord_rpc::DiscordPresence;
use std::{
    env, fs, io,
    path::PathBuf,
    time::{Duration, Instant},
};
use tao::{
    dpi::LogicalSize,
    event::{Event, WindowEvent},
    event_loop::{ControlFlow, EventLoopBuilder},
    platform::windows::IconExtWindows,
    window::{Fullscreen, Icon, Window, WindowBuilder},
};
use wry::{
    NewWindowResponse, Rect, WebContext, WebView, WebViewBuilder, WebViewBuilderExtWindows,
    dpi::{PhysicalPosition, PhysicalSize},
};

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

enum Message {
    Panel(Control),
    Site(SiteEvent),
    Navigating,
}

struct Shell {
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

fn bounds(window: &Window, expanded: bool, fullscreen: bool) -> (Rect, Rect) {
    let size = window.inner_size();
    let logical = if expanded { 386.0 } else { 46.0 };
    let height = if fullscreen {
        0
    } else {
        ((logical * window.scale_factor()).round() as u32).min(size.height.saturating_sub(1))
    };
    let rect = |y, height| Rect {
        position: PhysicalPosition::new(0, y).into(),
        size: PhysicalSize::new(size.width.max(1), height).into(),
    };
    (
        rect(0, height.max(1)),
        rect(height, size.height.saturating_sub(height).max(1)),
    )
}

impl Shell {
    fn layout(&self) {
        let fullscreen = self.window.fullscreen().is_some();
        let (top, body) = bounds(&self.window, self.expanded, fullscreen);
        let _ = self.strip.set_visible(!fullscreen);
        let _ = self.strip.set_bounds(top);
        let _ = self.content.set_bounds(body);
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
        let json = serde_json::to_string(&self.settings).expect("boolean preferences");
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
              window.dispatchEvent(new CustomEvent('calium-presence', {{detail: {presence}}}));
              window.dispatchEvent(new CustomEvent('calium-subtitles', {{detail: {subs}}}));
            }}"#,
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

    fn panel(&mut self, cmd: Control) {
        match cmd {
            Control::Ready => self.configure_panel(),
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
    let data =
        PathBuf::from(env::var_os("LOCALAPPDATA").ok_or_else(|| io::Error::other("LOCALAPPDATA"))?)
            .join("Calium");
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
    let window = WindowBuilder::new()
        .with_title("Calium PC")
        .with_inner_size(LogicalSize::new(1360.0, 840.0))
        .with_min_inner_size(LogicalSize::new(800.0, 540.0))
        .with_window_icon(Icon::from_resource(1, None).ok())
        .build(&event_loop)?;
    let mut context = WebContext::new(Some(data.join("WebView2")));
    let (top, body) = bounds(&window, false, false);
    let panel_proxy = event_loop.create_proxy();
    // The strip is bundled HTML. It cannot navigate to a website or accept messages from the site.
    let strip = WebViewBuilder::new_with_web_context(&mut context)
        .with_bounds(top)
        .with_background_color((15, 15, 19, 255))
        .with_browser_accelerator_keys(false)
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
        })
        .build_as_child(&window)?;
    let site_proxy = event_loop.create_proxy();
    let navigation = event_loop.create_proxy();
    let content = WebViewBuilder::new_with_web_context(&mut context)
        .with_bounds(body)
        .with_background_color((10, 10, 12, 255))
        .with_browser_accelerator_keys(false)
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
        .with_initialization_script(include_str!("../web/watch.js"))
        .with_initialization_script(include_str!("../web/subtitles.js"))
        .with_ipc_handler(move |req| {
            if let Some(msg) = parse_site(&req.uri().to_string(), req.body()) {
                let _ = site_proxy.send_event(Message::Site(msg));
            }
        })
        .build_as_child(&window)?;
    let mut app = Shell {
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
    event_loop.run(move |event, _, flow| {
        if app.expires.is_some_and(|t| t <= Instant::now()) {
            app.clear();
        }
        match event {
            Event::WindowEvent {
                event: WindowEvent::CloseRequested,
                ..
            } => {
                app.clear();
                drop(app.discord.take());
                *flow = ControlFlow::Exit;
                return;
            }
            Event::WindowEvent {
                event: WindowEvent::Resized(_) | WindowEvent::ScaleFactorChanged { .. },
                ..
            } => app.layout(),
            Event::UserEvent(Message::Panel(command)) => app.panel(command),
            Event::UserEvent(Message::Site(event)) => app.site(event),
            Event::UserEvent(Message::Navigating) => app.clear(),
            _ => {}
        }
        *flow = app
            .expires
            .map_or(ControlFlow::Wait, ControlFlow::WaitUntil);
    })
}
