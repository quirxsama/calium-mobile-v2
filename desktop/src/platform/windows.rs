use std::{
    env, io,
    path::{Path, PathBuf},
};
use tao::{
    platform::windows::IconExtWindows,
    window::{Icon, Window, WindowBuilder},
};
use wry::{
    Rect, WebContext, WebView, WebViewBuilder, WebViewBuilderExtWindows,
    dpi::{PhysicalPosition, PhysicalSize},
};

pub fn report_error(error: &dyn std::error::Error) {
    let text = format!(
        "Calium PC başlatılamadı. Microsoft Edge WebView2 Runtime kurulumunu ve yerel veri klasörünü kontrol et.\n\n{error}\0"
    );
    let wide: Vec<u16> = text.encode_utf16().collect();
    // The two nul-terminated buffers outlive this synchronous dialog.
    unsafe {
        use windows_sys::Win32::UI::WindowsAndMessaging::{MB_ICONERROR, MessageBoxW};
        MessageBoxW(
            std::ptr::null_mut(),
            wide.as_ptr(),
            windows_sys::w!("Calium PC"),
            MB_ICONERROR,
        );
    }
}

pub fn config_dir() -> io::Result<PathBuf> {
    Ok(
        PathBuf::from(env::var_os("LOCALAPPDATA").ok_or_else(|| io::Error::other("LOCALAPPDATA"))?)
            .join("Calium"),
    )
}

pub fn storage_dir(config: &Path) -> PathBuf {
    config.to_owned()
}

pub fn window() -> WindowBuilder {
    WindowBuilder::new().with_window_icon(Icon::from_resource(1, None).ok())
}

pub fn context(config: &Path) -> WebContext {
    WebContext::new(Some(config.join("WebView2")))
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

pub fn attach<'a>(
    window: &'a Window,
    builder: WebViewBuilder<'a>,
    panel: bool,
) -> wry::Result<WebView> {
    let (top, body) = bounds(window, false, false);
    builder
        .with_browser_accelerator_keys(false)
        .with_bounds(if panel { top } else { body })
        .build_as_child(window)
}

pub fn layout(window: &Window, strip: &WebView, content: &WebView, expanded: bool) {
    let fullscreen = window.fullscreen().is_some();
    let (top, body) = bounds(window, expanded, fullscreen);
    let _ = strip.set_visible(!fullscreen);
    let _ = strip.set_bounds(top);
    let _ = content.set_bounds(body);
}
