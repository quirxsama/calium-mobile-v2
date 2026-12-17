// WebView document-start script. The native host separately enforces origin and consent.
(() => {
  "use strict";
  if (window !== window.top || location.origin !== "https://calium.fun") return;

  const playerSelector = ".watch-page-shell .anizium-player video";
  let enabled = false;
  let path = location.pathname;
  let active = null;
  let previousPlayer = null;
  let cached = null;

  function send(message) {
    window.ipc?.postMessage(JSON.stringify(message));
  }

  function stop() {
    if (!active) return;
    const session = active;
    active = null;
    clearInterval(session.timer);
    session.controller.abort();
    if (session.sent) send({ kind: "clear" });
  }

  // Next.js retains the old video while loading the new episode (including on failure).
  // Require the replacement source to load before accepting playback on the same element.
  function routeChanged() {
    if (path === location.pathname) return;
    previousPlayer = active?.video ?? document.querySelector(playerSelector);
    path = location.pathname;
    stop();
    if (!path.startsWith("/izle/")) cached = null;
  }

  function publish(session) {
    if (session !== active) return;
    routeChanged();
    if (session !== active) return;
    const { video } = session;
    if (video.paused || video.ended || video.error || video !== document.querySelector(playerSelector)) {
      stop();
      return;
    }
    if (!session.ready || video.seeking || video.readyState < 2 || !Number.isFinite(video.currentTime)) return;
    const duration = video.duration;
    send({
      kind: "playing",
      title: session.title,
      poster: session.coordinates?.poster,
      episode_title: session.coordinates?.name,
      season: session.coordinates?.season ?? null,
      episode: session.coordinates?.episode ?? null,
      position_secs: Math.max(0, Math.floor(video.currentTime)),
      duration_secs: Number.isFinite(duration) && duration > 0 ? Math.ceil(duration) : null,
    });
    session.sent = true;
  }

  // Route episode IDs are opaque. Resolve by ID, not position or a localized heading.
  // Only public image paths can enter the cache. The host independently verifies these.
  const publicPoster = /^https:\/\/(?:image\.tmdb\.org\/t\/p|s4\.anilist\.co\/file\/anilistcdn\/media\/anime\/cover|cdn\.myanimelist\.net\/images\/anime)\/[A-Za-z0-9_/-]+\.(?:jpg|jpeg|png|webp)$/;
  async function coordinates(animeId, episodeId, signal) {
    const language = document.documentElement?.lang?.split("-")[0] === "en" ? "en" : "tr";
    if (cached?.id !== animeId || cached.language !== language) {
      const response = await fetch("/api/anizium/anime/" + animeId + "?language=" + language, {
        credentials: "omit", redirect: "error", referrerPolicy: "no-referrer", signal,
      });
      if (!response.ok) return null;
      const { data } = await response.json();
      if (signal.aborted || String(data?.ID) !== animeId) return null;
      const episodes = new Map();
      for (const season of data.seasons ?? []) {
        if (!/^\d+$/.test(season.number)) continue;
        for (const episode of season.episodes ?? []) {
          if (!/^\d+$/.test(episode.number) || Number(episode.number) < 1) continue;
          const name = typeof episode.name === "string" && episode.name.length <= 160 ? episode.name.trim() : undefined;
          episodes.set(String(episode.ID), { season: Number(season.number), episode: Number(episode.number), name });
        }
      }
      const poster = typeof data.poster === "string" && data.poster.length <= 256 &&
        publicPoster.test(data.poster) ? data.poster : undefined;
      cached = { id: animeId, language, episodes, poster };
    }
    return { ...cached.episodes.get(episodeId), poster: cached.poster };
  }

  async function playing(video) {
    if (!enabled || !video || video.paused || video.ended) return;
    routeChanged();
    const match = /^\/izle\/([\w-]+)\/([\w-]+)\/?$/.exec(path);
    if (!match || video === previousPlayer || video !== document.querySelector(playerSelector)) return;
    if (video === active?.video) return;
    const [, animeId, episodeId] = match;
    const link = document.querySelector('.watch-page-shell a[href="/anime/' + animeId + '"]');
    const title = link?.textContent?.replace(/\s+/g, " ").trim();
    if (!title || document.querySelector(".watch-page-shell .anizium-player [role=alert], .watch-page-shell .anizium-player .inset-0 > [role=status]")) return;
    stop();
    previousPlayer = null;
    const session = { video, title, controller: new AbortController(), ready: false, sent: false };
    active = session;
    const timeout = setTimeout(() => session.controller.abort(), 5000);
    try {
      session.coordinates = await coordinates(animeId, episodeId, session.controller.signal);
    } catch {
      // The verified title remains usable when metadata cannot be resolved.
    } finally {
      clearTimeout(timeout);
    }
    if (active !== session) return;
    session.ready = true;
    session.timer = setInterval(() => publish(session), 15000);
    publish(session);
  }

  function mediaEvent({ type, target }) {
    if (!enabled) return;
    routeChanged();
    if (type === "loadstart" && previousPlayer === target) previousPlayer = null;
    if (type === "playing") {
      void playing(target);
    } else if (active?.video === target) {
      if (type === "seeked") publish(active);
      else stop();
    }
  }

  function resume() {
    if (enabled) void playing(document.querySelector(playerSelector));
  }

  function setEnabled(value) {
    if (value === enabled) return;
    enabled = value;
    if (!enabled) {
      stop();
      cached = previousPlayer = null;
      return;
    }
    path = location.pathname;
    resume();
  }

  window.addEventListener("calium-presence", event => setEnabled(event.detail === true));
  window.addEventListener("pagehide", stop);
  window.addEventListener("pageshow", resume);
  const onNavigate = () => { if (enabled) routeChanged(); };
  window.navigation?.addEventListener("currententrychange", onNavigate);
  window.addEventListener("popstate", onNavigate);
  for (const type of ["playing", "seeked", "pause", "ended", "emptied", "loadstart", "error", "abort"]) {
    document.addEventListener(type, mediaEvent, true);
  }
  setEnabled(window.__caliumPresenceEnabled === true);
})();
