// Only the embedded toolbar can initiate a transfer. Never forward cookies or persist URLs.
use crate::shell::Message;
use std::{
    fs::{self, File},
    io::{self, Read, Write},
    path::{Path, PathBuf},
    sync::{
        Arc,
        atomic::{AtomicBool, Ordering},
    },
    time::Duration,
};
use tao::event_loop::EventLoopProxy;
use url::Url;

const MAX: u64 = 32 << 30;

pub const SOURCE: &str = r#"(() => {
 if(location.origin !== 'https://calium.fun' || !/^\/izle\/[^/]+\/[^/]+\/?$/.test(location.pathname)) return null;
 const video = document.querySelector('.watch-page-shell .anizium-player video');
 if (!video || !video.readyState || video.error) return null;
 return [location.pathname, video.currentSrc];
})()"#;

fn source(raw: &str) -> Option<(String, Url)> {
    let [route, link]: [String; 2] = serde_json::from_str(raw).ok()?;
    let parts: Vec<_> = route.trim_end_matches('/').split('/').collect();
    let ["", "izle", anime, episode] = parts.as_slice() else {
        return None;
    };
    if anime.contains('_') || episode.contains('_') {
        return None;
    }
    let key = format!("{anime}_{episode}");
    if !valid(&key) || !crate::policy::trusted(&link) {
        return None;
    }
    let url = Url::parse(&link).ok()?;
    if url.path() != "/api/anizium/asset" || url.fragment().is_some() {
        return None;
    }
    let mut query = url.query_pairs();
    let (param, value) = query.next()?;
    let media = Url::parse(&value).ok()?;
    if param != "url"
        || query.next().is_some()
        || media.scheme() != "https"
        || !media.path().to_ascii_lowercase().ends_with(".mp4")
    {
        return None;
    }
    Some((key, url))
}

fn valid(key: &str) -> bool {
    key.len() <= 128
        && key
            .split_once('_')
            .is_some_and(|(a, b)| !a.is_empty() && !b.is_empty())
        && key
            .bytes()
            .all(|b| b.is_ascii_alphanumeric() || b == b'-' || b == b'_')
}

pub struct Downloads {
    root: PathBuf,
    proxy: EventLoopProxy<Message>,
    cancel: Option<Arc<AtomicBool>>,
}

impl Downloads {
    pub fn new(root: PathBuf, proxy: EventLoopProxy<Message>) -> Self {
        Self {
            root: root.join("downloads"),
            proxy,
            cancel: None,
        }
    }
    pub fn file(&self, key: &str) -> Option<PathBuf> {
        if !valid(key) {
            return None;
        }
        let path = self.root.join(format!("{key}.mp4"));
        path.symlink_metadata().ok()?.is_file().then_some(path)
    }
    pub fn list(&self) -> Vec<String> {
        let mut keys: Vec<_> = fs::read_dir(&self.root)
            .into_iter()
            .flatten()
            .flatten()
            .filter_map(|e| {
                e.file_name()
                    .to_str()?
                    .strip_suffix(".mp4")
                    .map(String::from)
            })
            .filter(|k| self.file(k).is_some())
            .collect();
        keys.sort();
        keys
    }
    pub fn busy(&self) -> bool {
        self.cancel.is_some()
    }
    pub fn cancel(&self) {
        if let Some(flag) = &self.cancel {
            flag.store(true, Ordering::Relaxed)
        }
    }
    pub fn done(&mut self) {
        self.cancel = None
    }
    pub fn start(&mut self, view: &wry::WebView) -> io::Result<()> {
        if self.busy() {
            return Ok(());
        }
        let proxy = self.proxy.clone();
        let dir = self.root.clone();
        let cancel = Arc::new(AtomicBool::new(false));
        let flag = cancel.clone();
        view.evaluate_script_with_callback(SOURCE, move |raw| {
            let proxy = proxy.clone();
            let dir = dir.clone();
            let flag = flag.clone();
            std::thread::spawn(move || {
                let result = match source(&raw) {
                    None => "İzleme ekranında desteklenen bir MP4 aç.",
                    Some((key, _)) if dir.join(format!("{key}.mp4")).exists() => {
                        "Bu bölüm zaten indirildi."
                    }
                    Some((key, url)) => {
                        let result = transfer(&dir, &key, url, &flag, &proxy);
                        if result.is_ok() {
                            "İndirme tamamlandı."
                        } else if flag.load(Ordering::Relaxed) {
                            "İndirme iptal edildi."
                        } else {
                            "İndirme başarısız. Bağlantıyı ve boş alanı kontrol et."
                        }
                    }
                };
                let _ = proxy.send_event(Message::Download(result.into(), true));
            });
        })
        .map_err(|_| io::Error::other("WebView"))?;
        self.cancel = Some(cancel);
        Ok(())
    }
}

fn transfer(
    dir: &Path,
    key: &str,
    url: Url,
    cancel: &AtomicBool,
    proxy: &EventLoopProxy<Message>,
) -> Result<(), Box<dyn std::error::Error>> {
    let agent: ureq::Agent = ureq::Agent::config_builder()
        .max_redirects(0)
        .timeout_connect(Some(Duration::from_secs(10)))
        .timeout_recv_response(Some(Duration::from_secs(30)))
        // ureq applies this budget to the whole response, including multi-GB videos.
        .timeout_recv_body(Some(Duration::from_secs(6 * 3600)))
        .build()
        .into();
    if cancel.load(Ordering::Relaxed) {
        return Err("cancel".into());
    }
    let mut res = agent.get(url.as_str()).call()?;
    if res.status() != 200 {
        return Err("status".into());
    }
    let size = res
        .headers()
        .get("Content-Length")
        .and_then(|v| v.to_str().ok()?.parse::<u64>().ok());
    if size.is_some_and(|s| s > MAX) {
        return Err("size".into());
    }
    let mut dirs = fs::DirBuilder::new();
    #[cfg(unix)]
    {
        use std::os::unix::fs::DirBuilderExt;
        dirs.mode(0o700);
    }
    dirs.recursive(true).create(dir)?;
    let tmp = dir.join(format!(".{key}.{}.part", std::process::id()));
    let mut file = File::create_new(&tmp)?;
    let result = copy_video(res.body_mut().as_reader(), &mut file, size, cancel, |mib| {
        let _ = proxy.send_event(Message::Download(format!("{mib} MiB indirildi"), false));
    })
    .and_then(|_| file.sync_all());
    drop(file);
    let result = result.and_then(|_| {
        if cancel.load(Ordering::Relaxed) {
            return Err(io::Error::other("cancel"));
        }
        fs::hard_link(&tmp, dir.join(format!("{key}.mp4")))
    });
    let _ = fs::remove_file(tmp);
    Ok(result?)
}

fn copy_video(
    mut input: impl Read,
    mut output: impl Write,
    expected: Option<u64>,
    cancel: &AtomicBool,
    progress: impl Fn(u64),
) -> io::Result<()> {
    let mut buf = [0; 65536];
    input.read_exact(&mut buf[..12])?;
    if &buf[4..8] != b"ftyp" {
        return Err(io::Error::other("MP4"));
    }
    output.write_all(&buf[..12])?;
    let mut count = 12;
    loop {
        if cancel.load(Ordering::Relaxed) {
            return Err(io::Error::other("cancel"));
        }
        let n = input.read(&mut buf)?;
        if n == 0 {
            break;
        }
        let old = count;
        count += n as u64;
        if count > MAX {
            return Err(io::Error::other("limit"));
        }
        output.write_all(&buf[..n])?;
        if old >> 22 != count >> 22 {
            progress(count >> 20)
        }
    }
    if count == 12 || expected.is_some_and(|len| len != count) {
        return Err(io::Error::other("incomplete"));
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn restricts_source_and_filename() {
        let raw = r#"["/izle/23/42","https://calium.fun/api/anizium/asset?url=https%3A%2F%2Fanizium.co%2Fv.mp4"]"#;
        assert_eq!(source(raw).unwrap().0, "23_42");
        for bad in [
            raw.replace("23", ".."),
            raw.replace("calium.fun", "evil.test"),
            raw.replace("mp4", "m3u8"),
            raw.replace("asset", "other"),
        ] {
            assert!(source(&bad).is_none())
        }
    }
    #[test]
    fn rejects_truncation_cancellation_and_error_pages() {
        let data = b"0000ftypisom0123";
        for (bytes, size, cancel, ok) in [
            (&data[..], 16, false, true),
            (data, 20, false, false),
            (data, 16, true, false),
            (b"not a video at all", 18, false, false),
        ] {
            let mut out = Vec::new();
            assert_eq!(
                copy_video(
                    bytes,
                    &mut out,
                    Some(size),
                    &AtomicBool::new(cancel),
                    |_| {}
                )
                .is_ok(),
                ok
            );
            if ok {
                assert_eq!(out, bytes)
            }
        }
    }
}
