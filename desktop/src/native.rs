//! Local playback is initiated exclusively by the bundled toolbar or a completed download.
//! No site message, cookie, media URL or shell command enters the player.
use std::{
    env, io,
    io::Read,
    path::{Path, PathBuf},
    process::{Child, Command, Stdio},
};
use tao::window::Window;

fn demuxer(path: &Path) -> Option<&'static str> {
    match path.extension()?.to_str()?.to_ascii_lowercase().as_str() {
        "mkv" | "webm" => Some("matroska"),
        "mp4" | "mov" | "m4v" => Some("mov"),
        _ => None,
    }
}

#[cfg(windows)]
pub fn choose(window: &Window) -> Option<PathBuf> {
    use std::{ffi::OsString, os::windows::ffi::OsStringExt};
    use tao::platform::windows::WindowExtWindows;
    use windows_sys::Win32::UI::Controls::Dialogs::{
        GetOpenFileNameW, OFN_FILEMUSTEXIST, OFN_NOCHANGEDIR, OFN_PATHMUSTEXIST, OPENFILENAMEW,
    };
    let mut file = vec![0u16; 32768];
    let mut dialog = OPENFILENAMEW {
        lStructSize: size_of::<OPENFILENAMEW>() as u32,
        hwndOwner: window.hwnd() as _,
        lpstrFilter: windows_sys::w!("Video\0*.mp4;*.mkv;*.webm;*.mov;*.m4v\0"),
        lpstrTitle: windows_sys::w!("Calium • Yerel video aç"),
        lpstrFile: file.as_mut_ptr(),
        nMaxFile: file.len() as u32,
        Flags: OFN_FILEMUSTEXIST | OFN_PATHMUSTEXIST | OFN_NOCHANGEDIR,
        ..Default::default()
    };
    // The filter and title are static. The writable buffer spans nMaxFile UTF-16 units.
    if unsafe { GetOpenFileNameW(&mut dialog) } == 0 {
        return None;
    }
    let len = file.iter().position(|c| *c == 0)?;
    Some(PathBuf::from(OsString::from_wide(&file[..len])))
}

#[cfg(target_os = "linux")]
pub fn choose(window: &Window) -> Option<PathBuf> {
    use gtk::{FileChooserAction, FileChooserNative, FileFilter, ResponseType, prelude::*};
    use tao::platform::unix::WindowExtUnix;
    let dialog = FileChooserNative::new(
        Some("Calium • Yerel video aç"),
        Some(window.gtk_window()),
        FileChooserAction::Open,
        Some("Aç"),
        Some("Vazgeç"),
    );
    let filter = FileFilter::new();
    filter.set_name(Some("Video • MKV, WEBM, MP4, MOV, M4V"));
    for extension in ["mkv", "webm", "mp4", "mov", "m4v"] {
        filter.add_pattern(&format!("*.{extension}"));
        filter.add_pattern(&format!("*.{}", extension.to_ascii_uppercase()));
    }
    dialog.add_filter(filter);
    dialog.set_local_only(true);
    dialog.set_modal(true);
    if dialog.run() == ResponseType::Accept {
        dialog.filename()
    } else {
        None
    }
}

pub fn available() -> bool {
    player().is_ok()
}

fn player() -> io::Result<PathBuf> {
    let name = if cfg!(windows) { "mpv.exe" } else { "mpv" };
    // Avoid implicit working-directory lookup on Windows.
    env::split_paths(&env::var_os("PATH").unwrap_or_default())
        .filter(|dir| dir.is_absolute())
        .map(|dir| dir.join(name))
        .find(|file| file.is_file())
        .ok_or_else(|| io::Error::from(io::ErrorKind::NotFound))
}

fn command(path: &Path) -> io::Result<Command> {
    let invalid = || io::Error::from(io::ErrorKind::InvalidInput);
    let format = demuxer(path).ok_or_else(invalid)?;
    #[cfg(windows)]
    if !matches!(path.components().next(), Some(std::path::Component::Prefix(p))
        if matches!(p.kind(), std::path::Prefix::Disk(_) | std::path::Prefix::VerbatimDisk(_)))
    {
        return Err(invalid());
    }
    if !path.is_absolute() || !path.is_file() {
        return Err(invalid());
    }
    // Forcing the lavf format globally also forces that format on ASS/SRT/VTT.
    // Check the container header here to reject renamed playlists before launch.
    let mut header = [0u8; 8];
    std::fs::File::open(path)?.read_exact(&mut header)?;
    let valid = match format {
        "matroska" => header.starts_with(&[0x1a, 0x45, 0xdf, 0xa3]),
        "mov" => matches!(&header[4..], b"ftyp" | b"moov" | b"mdat" | b"wide"),
        _ => false,
    };
    if !valid {
        return Err(invalid());
    }
    let mut cmd = Command::new(player()?);
    #[cfg(windows)]
    {
        use std::os::windows::process::CommandExt;
        cmd.creation_flags(0x08000000); // CREATE_NO_WINDOW
    }
    cmd.stdin(Stdio::null())
        .stdout(Stdio::null())
        .stderr(Stdio::null())
        .args([
            "--no-config",
            "--load-scripts=no",
            "--ytdl=no",
            "--no-terminal",
            "--demuxer=lavf",
            "--demuxer-lavf-o=protocol_whitelist=file",
            "--hwdec=auto-safe",
            "--vo=gpu-next,gpu",
            "--target-colorspace-hint=auto",
            "--sub-auto=fuzzy",
            "--osc=yes",
            "--title=Calium PC",
        ])
        .arg("--")
        .arg(path);
    Ok(cmd)
}

pub fn play(path: &Path) -> io::Result<Child> {
    command(path)?.spawn()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn rejects_disguised_playlist() {
        let path = env::temp_dir().join(format!("calium-playlist-{}.mp4", std::process::id()));
        std::fs::write(&path, b"#EXTM3U\nhttps://example.org/video").unwrap();
        assert_eq!(
            command(&path).unwrap_err().kind(),
            io::ErrorKind::InvalidInput
        );
        std::fs::remove_file(path).unwrap();
    }

    #[test]
    fn only_local_containers_are_accepted() {
        for path in [
            "https://example.org/episode.mp4",
            "example.mkv",
            "/tmp/a.m3u8",
            "file:///etc/a.mp4",
            "--script=bad.mp4",
        ] {
            assert_eq!(
                command(Path::new(path)).unwrap_err().kind(),
                io::ErrorKind::InvalidInput
            );
        }
        assert_eq!(demuxer(Path::new("video.MkV")), Some("matroska"));
        assert_eq!(demuxer(Path::new("video.MP4")), Some("mov"));
    }
}
