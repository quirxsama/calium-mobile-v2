#![cfg_attr(all(windows, not(debug_assertions)), windows_subsystem = "windows")]

#[cfg(any(windows, test))]
mod policy;
#[cfg(windows)]
mod shell;

#[cfg(windows)]
fn main() {
    if let Err(error) = shell::run() {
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
        std::process::exit(1);
    }
}

#[cfg(not(windows))]
fn main() {
    eprintln!("Calium PC requires Windows and Microsoft Edge WebView2 Runtime.");
    std::process::exit(1);
}
