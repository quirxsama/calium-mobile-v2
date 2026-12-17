use gtk::{glib, prelude::*};
use std::{
    fs, io,
    os::unix::fs::DirBuilderExt,
    path::{Path, PathBuf},
};
use tao::{
    platform::unix::WindowExtUnix,
    window::{Window, WindowBuilder},
};
use webkit2gtk::{
    CookieManagerExt, CookiePersistentStorage, SettingsExt, WebContextExt, WebViewExt,
};
use wry::{WebContext, WebView, WebViewBuilder, WebViewBuilderExtUnix, WebViewExtUnix};

pub fn report_error(_: &dyn std::error::Error) {
    eprintln!("Calium PC başlatılamadı. GTK, WebKitGTK ve yerel veri klasörünü kontrol et.");
}

pub fn config_dir() -> io::Result<PathBuf> {
    glib::set_prgname(Some("fun.calium.PC"));
    gtk::init().map_err(|_| io::Error::other("GTK"))?;
    Ok(glib::user_config_dir().join("calium"))
}

pub fn storage_dir(_config: &Path) -> PathBuf {
    data_dir()
}

fn data_dir() -> PathBuf {
    glib::user_data_dir().join("calium")
}

pub fn window() -> WindowBuilder {
    WindowBuilder::new()
}

pub fn context(_config: &Path) -> WebContext {
    // Let WebKit keep its data and disposable caches under separate XDG roots.
    WebContext::new(None)
}

pub fn attach<'a>(
    window: &'a Window,
    builder: WebViewBuilder<'a>,
    panel: bool,
) -> Result<WebView, Box<dyn std::error::Error>> {
    // GTK handles sizing in logical pixels under both Wayland and X11.
    let parent = window
        .default_vbox()
        .ok_or_else(|| io::Error::other("GTK container"))?;
    let view = builder.build_gtk(parent)?;
    let widget = view.webview();
    if panel {
        parent.set_child_packing(&widget, false, true, 0, gtk::PackType::Start);
        window.gtk_window().set_icon_name(Some("fun.calium.PC"));
        // Both views share one context. Persist cookies before loading the site.
        let dir = data_dir();
        fs::DirBuilder::new()
            .recursive(true)
            .mode(0o700)
            .create(&dir)?;
        let path = dir.join("cookies.sqlite");
        let cookies = widget
            .context()
            .and_then(|c| c.cookie_manager())
            .ok_or_else(|| io::Error::other("WebKit cookies"))?;
        cookies.set_persistent_storage(
            path.to_str()
                .ok_or_else(|| io::Error::other("XDG_DATA_HOME"))?,
            CookiePersistentStorage::Sqlite,
        );
    } else if let Some(settings) = WebViewExt::settings(&widget) {
        settings.set_enable_mediasource(true);
        settings.set_enable_fullscreen(true);
    }
    Ok(view)
}

pub fn layout(window: &Window, strip: &WebView, _content: &WebView, expanded: bool) {
    let widget = strip.webview();
    widget.set_height_request(if expanded { 386 } else { 46 });
    widget.set_visible(window.fullscreen().is_none());
}
