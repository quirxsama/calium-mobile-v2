//! Discord local RPC v1. Only the handshake, SET_ACTIVITY and ping/pong are used.
//! https://discord.com/developers/docs/topics/rpc#ipc
use super::{now, Activity, State};
use serde_json::{json, Value};
use std::{future::Future, io, time::Duration};
use tokio::{
    io::{AsyncRead, AsyncReadExt, AsyncWrite, AsyncWriteExt},
    sync::watch,
    time::{sleep, sleep_until, timeout, Instant},
};

const HANDSHAKE: u32 = 0;
const FRAME: u32 = 1;
const PING: u32 = 3;
const PONG: u32 = 4;
const WRITE_TIMEOUT: Duration = Duration::from_millis(200);
const UPDATE_INTERVAL: Duration = Duration::from_secs(5);

#[cfg(windows)]
pub(super) async fn connect() -> io::Result<tokio::net::windows::named_pipe::NamedPipeClient> {
    use tokio::net::windows::named_pipe::ClientOptions;
    for n in 0..10 {
        if let Ok(pipe) = ClientOptions::new().open(format!(r"\\.\pipe\discord-ipc-{n}")) {
            return Ok(pipe);
        }
    }
    Err(io::ErrorKind::NotFound.into())
}

#[cfg(unix)]
pub(super) async fn connect() -> io::Result<tokio::net::UnixStream> {
    use std::{env, path::PathBuf};

    let runtime = env::var_os("XDG_RUNTIME_DIR")
        .map(PathBuf::from)
        .unwrap_or_else(env::temp_dir);
    connect_in(&runtime).await
}

#[cfg(unix)]
async fn connect_in(runtime: &std::path::Path) -> io::Result<tokio::net::UnixStream> {
    use tokio::net::UnixStream;
    let uid = rustix::process::geteuid().as_raw();
    for subdir in [
        "",
        "app/com.discordapp.Discord",
        "snap.discord",
        ".flatpak/com.discordapp.Discord/xdg-run",
    ] {
        for n in 0..10 {
            let path = runtime.join(subdir).join(format!("discord-ipc-{n}"));
            if let Ok(socket) = UnixStream::connect(path).await {
                if socket.peer_cred()?.uid() == uid {
                    return Ok(socket);
                }
            }
        }
    }
    Err(io::ErrorKind::NotFound.into())
}

async fn send(pipe: &mut (impl AsyncWrite + Unpin), opcode: u32, data: &Value) -> io::Result<()> {
    let payload = serde_json::to_vec(data)?;
    let mut frame = Vec::with_capacity(payload.len() + 8);
    frame.extend(opcode.to_le_bytes());
    frame.extend((payload.len() as u32).to_le_bytes());
    frame.extend(payload);
    timeout(WRITE_TIMEOUT, pipe.write_all(&frame)).await?
}

async fn receive(pipe: &mut (impl AsyncRead + Unpin)) -> io::Result<(u32, Value)> {
    let opcode = pipe.read_u32_le().await?;
    let size = pipe.read_u32_le().await?;
    if size > 64 * 1024 {
        return Err(io::ErrorKind::InvalidData.into());
    }
    let mut bytes = vec![0; size as usize];
    pipe.read_exact(&mut bytes).await?;
    Ok((opcode, serde_json::from_slice(&bytes)?))
}

fn payload(item: Option<&Activity>, nonce: u64) -> Value {
    let activity = item.map(|item| {
        let mut data = json!({
            "type": 3, // Watching
            "details": item.title,
            "timestamps": {"start": item.start},
        });
        if let Some(label) = &item.episode {
            data["state"] = json!(label);
        }
        if let Some(id) = &item.anime_id {
            data["buttons"] =
                json!([{"label":"Calium'da aç", "url":format!("https://calium.fun/anime/{id}")}]);
        }
        if let Some(poster) = &item.poster {
            data["assets"] = json!({"large_image":poster, "large_text":item.title});
        }
        if let Some(end) = item.end {
            data["timestamps"]["end"] = json!(end);
        }
        data
    });
    json!({"cmd": "SET_ACTIVITY", "args": {"pid": std::process::id(), "activity": activity}, "nonce": nonce.to_string()})
}

fn active(state: &State) -> Option<&Activity> {
    state
        .activity
        .as_ref()
        .filter(|item| item.end.is_none_or(|end| end > now()))
}

async fn session(
    pipe: impl AsyncRead + AsyncWrite + Unpin,
    rx: &mut watch::Receiver<State>,
) -> io::Result<()> {
    let (mut reader, mut writer) = tokio::io::split(pipe);
    let mut nonce = 0;
    let mut next_update = Instant::now();
    let mut pending = true;
    loop {
        // Keep a partial frame alive across playback updates. read_exact is not cancel safe.
        let incoming = receive(&mut reader);
        tokio::pin!(incoming);
        loop {
            let item = {
                let current = rx.borrow_and_update();
                pending |= current.has_changed();
                active(&current).cloned()
            };
            if rx.has_changed().is_err() || item.is_none() {
                if nonce > 0 {
                    send(&mut writer, FRAME, &payload(None, nonce + 1)).await?;
                }
                return Ok(());
            }
            if pending && next_update <= Instant::now() {
                nonce += 1;
                send(&mut writer, FRAME, &payload(item.as_ref(), nonce)).await?;
                next_update = Instant::now() + UPDATE_INTERVAL;
                pending = false;
            }
            let end = item.and_then(|i| i.end);
            let ttl =
                Duration::from_secs(end.unwrap_or(u64::MAX).saturating_sub(now()).min(86_400));
            tokio::select! {
                _ = rx.changed() => pending = true,
                _ = sleep_until(next_update), if pending => {},
                _ = sleep(ttl), if end.is_some() => {},
                message = &mut incoming => {
                    match message? {
                        (PING, body) => send(&mut writer, PONG, &body).await?,
                        (FRAME, body) if body["evt"] != "ERROR" => {},
                        _ => return Err(io::ErrorKind::ConnectionAborted.into()),
                    }
                    break;
                }
            }
        }
    }
}

pub(super) async fn run<P, F>(
    id: String,
    mut rx: watch::Receiver<State>,
    mut open: impl FnMut() -> F,
) where
    P: AsyncRead + AsyncWrite + Unpin,
    F: Future<Output = io::Result<P>>,
{
    let mut retry = 1;
    while let Ok(false) = rx
        .wait_for(|s| s.exiting || active(s).is_some())
        .await
        .map(|state| state.exiting)
    {
        let handshake = async {
            let mut pipe = open().await?;
            send(&mut pipe, HANDSHAKE, &json!({"v":1, "client_id": id})).await?;
            match receive(&mut pipe).await? {
                (FRAME, data) if data["evt"] == "READY" => Ok(pipe),
                _ => Err(io::Error::from(io::ErrorKind::InvalidData)),
            }
        };
        tokio::select! {
            changed = rx.changed() => {
                if changed.is_err() { break; }
                continue;
            },
            result = timeout(Duration::from_secs(2), handshake) => {
                if let Ok(Ok(pipe)) = result {
                    if session(pipe, &mut rx).await.is_ok() {
                        retry = 1;
                        continue;
                    }
                }
            }
        }
        tokio::select! {
            _ = sleep(Duration::from_secs(retry)) => retry = (retry * 2).min(30),
            stopped = rx.wait_for(|s| active(s).is_none()) => {
                if stopped.is_err() { break; }
                retry = 1;
            },
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use tokio::io::{duplex, DuplexStream};
    use tokio::sync::mpsc;

    fn watching(title: &str) -> State {
        State {
            enabled: true,
            activity: Some(Activity {
                title: title.into(),
                poster: None,
                anime_id: None,
                episode: Some("S01 E02".into()),
                start: now() - 60,
                end: Some(now() + 1200),
            }),
            ..State::default()
        }
    }

    async fn ready(pipe: &mut DuplexStream) -> Value {
        let (op, handshake) = receive(pipe).await.unwrap();
        assert_eq!(op, HANDSHAKE);
        assert_eq!(handshake, json!({"v":1, "client_id":"test"}));
        send(pipe, FRAME, &json!({"evt":"READY"})).await.unwrap();
        let (op, command) = receive(pipe).await.unwrap();
        assert_eq!(op, FRAME);
        assert_eq!(command["cmd"], "SET_ACTIVITY");
        command["args"]["activity"].clone()
    }

    #[cfg(unix)]
    #[tokio::test]
    async fn discovers_native_and_flatpak_unix_sockets() {
        use std::fs;
        use tokio::net::UnixListener;
        let runtime = std::env::temp_dir().join(format!("calium-rpc-{}", std::process::id()));
        fs::create_dir(&runtime).unwrap();
        for subdir in [
            "",
            "app/com.discordapp.Discord",
            ".flatpak/com.discordapp.Discord/xdg-run",
        ] {
            let directory = runtime.join(subdir);
            fs::create_dir_all(&directory).unwrap();
            let path = directory.join("discord-ipc-7");
            let listener = UnixListener::bind(&path).unwrap();
            let mut client = connect_in(&runtime).await.unwrap();
            let (mut server, _) = timeout(Duration::from_secs(1), listener.accept())
                .await
                .unwrap()
                .unwrap();
            send(&mut client, PING, &json!({"nonce":1})).await.unwrap();
            assert_eq!(
                receive(&mut server).await.unwrap(),
                (PING, json!({"nonce":1}))
            );
            fs::remove_file(path).unwrap();
        }
        assert_eq!(
            connect_in(&runtime).await.unwrap_err().kind(),
            io::ErrorKind::NotFound
        );
        fs::remove_dir_all(runtime).unwrap();
    }

    #[test]
    fn only_public_catalog_details_reach_discord() {
        let mut item = super::super::Playback {
            title: "Dizi".into(),
            anime_id: Some("42".into()),
            poster: Some("https://image.tmdb.org/t/p/w500/cover.jpg".into()),
            episode_title: Some("Buluşma".into()),
            season: Some(1),
            episode: Some(7),
            position_secs: 15,
            duration_secs: Some(90),
        };
        let command = payload(item.clone().activity(100).as_ref(), 1);
        let activity = &command["args"]["activity"];
        assert_eq!(activity["state"], "S01 E07 · Buluşma");
        assert_eq!(activity["buttons"][0]["url"], "https://calium.fun/anime/42");
        assert_eq!(
            activity["assets"]["large_image"],
            item.poster.as_ref().unwrap().as_str()
        );
        assert_eq!(activity["timestamps"], json!({"start":85,"end":175}));
        item.episode_title = Some("Cookie: private".into());
        item.anime_id = Some("42?token=private".into());
        for poster in [
            "https://image.tmdb.org/t/p/w500/cover.jpg?token=private",
            "https://image.tmdb.org/t/p/../private.jpg",
            "https://image.tmdb.org/t/p/private.mp4",
            "https://image.tmdb.org@private.example/t/p/cover.jpg",
            "https://calium.fun/api/anizium/asset?url=private",
        ] {
            item.poster = Some(poster.into());
            let command = payload(item.clone().activity(100).as_ref(), 2);
            let activity = &command["args"]["activity"];
            assert!(activity.get("buttons").is_none() && activity.get("assets").is_none());
            assert_eq!(activity["state"], "S01 E07");
            assert!(!command.to_string().contains("private"));
        }
    }

    #[tokio::test(start_paused = true)]
    async fn local_protocol_reconnects_coalesces_and_clears() {
        let (tx, rx) = watch::channel(State::default());
        let (connections, mut server) = mpsc::unbounded_channel();
        let worker = tokio::spawn(run("test".into(), rx, move || {
            let (client, pipe) = duplex(4096);
            connections.send(pipe).unwrap();
            std::future::ready(Ok(client))
        }));
        sleep(Duration::from_secs(30)).await;
        assert!(server.is_empty());

        tx.send(watching("Episode A")).unwrap();
        let mut first = server.recv().await.unwrap();
        let activity = ready(&mut first).await;
        assert_eq!(activity["details"], "Episode A");
        assert_eq!(activity["state"], "S01 E02");
        assert_eq!(activity["type"], 3);
        assert!(activity["timestamps"]["end"].is_number());
        send(&mut first, PING, &json!({"nonce":"test"}))
            .await
            .unwrap();
        assert_eq!(
            receive(&mut first).await.unwrap(),
            (PONG, json!({"nonce":"test"}))
        );
        drop(first);

        let mut second = server.recv().await.unwrap();
        assert_eq!(ready(&mut second).await["details"], "Episode A");
        tx.send(watching("Episode B")).unwrap();
        tx.send(watching("Episode C")).unwrap();
        let (_, latest) = receive(&mut second).await.unwrap();
        assert_eq!(latest["args"]["activity"]["details"], "Episode C");

        tx.send(State::default()).unwrap();
        let (_, clear) = receive(&mut second).await.unwrap();
        assert_eq!(clear["cmd"], "SET_ACTIVITY");
        assert_eq!(clear["args"]["activity"], Value::Null);
        tx.send(State {
            exiting: true,
            ..State::default()
        })
        .unwrap();
        worker.await.unwrap();
    }

    #[tokio::test(start_paused = true)]
    async fn shutting_down_interrupts_a_stalled_handshake() {
        let (tx, rx) = watch::channel(watching("Episode"));
        let (client, mut pipe) = duplex(256);
        let mut client = Some(client);
        let worker = tokio::spawn(run("test".into(), rx, move || {
            std::future::ready(Ok(client.take().unwrap()))
        }));
        assert_eq!(receive(&mut pipe).await.unwrap().0, HANDSHAKE);
        tx.send(State {
            exiting: true,
            ..State::default()
        })
        .unwrap();
        timeout(Duration::from_millis(100), worker)
            .await
            .unwrap()
            .unwrap();
        assert!(receive(&mut pipe).await.is_err());
    }

    #[tokio::test]
    async fn oversized_frames_are_rejected_before_allocation() {
        let (mut client, mut server) = duplex(32);
        client.write_u32_le(FRAME).await.unwrap();
        client.write_u32_le(u32::MAX).await.unwrap();
        assert_eq!(
            receive(&mut server).await.unwrap_err().kind(),
            io::ErrorKind::InvalidData
        );
    }
}
