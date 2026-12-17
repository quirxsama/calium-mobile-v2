use crate::shell::Message;
use gtk::glib::MainContext;
use mpris_server::{PlaybackStatus, Player};
use std::{cell::OnceCell, rc::Rc};
use tao::event_loop::EventLoopProxy;

pub struct Media(Rc<OnceCell<Rc<Player>>>);

pub fn start(proxy: EventLoopProxy<Message>) -> Media {
    let slot = Rc::new(OnceCell::new());
    let media = Media(slot.clone());
    MainContext::default().spawn_local(async move {
        let Ok(player) = Player::builder("Calium")
            .identity("Calium PC")
            .desktop_entry("fun.calium.PC")
            .build()
            .await
        else {
            return; // No session bus, or another instance already owns the name.
        };
        let send = move |code| {
            let proxy = proxy.clone();
            move |_: &Player| {
                let _ = proxy.send_event(Message::Media(code));
            }
        };
        player.connect_play(send("window.caliumMedia?.('play')"));
        player.connect_pause(send("window.caliumMedia?.('pause')"));
        player.connect_stop(send("window.caliumMedia?.('stop')"));
        player.connect_play_pause(send("window.caliumMedia?.('toggle')"));
        let task = player.run();
        let _ = slot.set(Rc::new(player));
        task.await;
    });
    media
}

impl Media {
    pub fn status(&self, playing: Option<bool>) {
        let Some(player) = self.0.get().cloned() else {
            return;
        };
        MainContext::default().spawn_local(async move {
            let state = match playing {
                None => PlaybackStatus::Stopped,
                Some(true) => PlaybackStatus::Playing,
                Some(false) => PlaybackStatus::Paused,
            };
            let _ = player.set_playback_status(state).await;
            let _ = player.set_can_play(playing.is_some()).await;
            let _ = player.set_can_pause(playing.is_some()).await;
        });
    }
}
