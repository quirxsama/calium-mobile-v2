#![cfg_attr(all(windows, not(debug_assertions)), windows_subsystem = "windows")]

mod downloads;
#[cfg(target_os = "linux")]
mod media;
mod native;
mod policy;
mod shell;

#[cfg_attr(windows, path = "platform/windows.rs")]
#[cfg_attr(target_os = "linux", path = "platform/linux.rs")]
mod platform;

fn main() {
    if let Err(error) = shell::run() {
        platform::report_error(error.as_ref());
        std::process::exit(1);
    }
}
