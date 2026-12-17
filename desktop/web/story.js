// Calium's watch page advances via pushState after the ended event or a full outro bar.
// Observe that specific transition without modifying the player, profile or history API data.
(() => {
  "use strict";
  if (window !== window.top || location.origin !== "https://calium.fun") return;
  const player = ".watch-page-shell .anizium-player";
  const route = /^\/izle\/([\w-]+)\/([\w-]+)\/?$/;
  let enabled = false, cache, pending, playingPath, currentVideo;
  let manual = false;

  function reset() {
    pending?.abort();
    pending = cache = currentVideo = playingPath = null;
  }

  async function prepare(video) {
    if (!enabled || !video || video !== document.querySelector(player + " video")) return;
    const match = route.exec(location.pathname);
    if (!match || match[2] === "film") return;
    const anime = match[1];
    playingPath = location.pathname;
    currentVideo = video;
    if (cache?.anime === anime || pending?.anime === anime) return;
    pending?.abort();
    cache = null;
    const request = new AbortController();
    request.anime = anime;
    pending = request;
    const timeout = setTimeout(() => request.abort(), 10000);
    try {
      const response = await fetch("/api/anizium/anime/" + anime, {
        credentials: "omit", redirect: "error", referrerPolicy: "no-referrer", signal: request.signal,
      });
      if (!response.ok) return;
      const { data } = await response.json();
      if (request.signal.aborted || String(data?.ID) !== anime) return;
      const episodes = data.seasons.flatMap(season => season.episodes.map(ep => ({
        id: String(ep.ID ?? ""), filler: ep.filler === true,
      })));
      if (episodes.some(ep => !/^[\w-]+$/.test(ep.id)) ||
          new Set(episodes.map(ep => ep.id)).size !== episodes.length) return;
      cache = { anime, episodes };
    } catch {
      // Offline, incomplete or malformed data leaves the site's own behavior intact.
    } finally {
      clearTimeout(timeout);
      if (pending === request) pending = null;
    }
  }

  function destination(before) {
    if (manual || !cache || playingPath !== before ||
        currentVideo !== document.querySelector(player + " video")) return;
    const from = route.exec(before), to = route.exec(location.pathname);
    if (!from || !to || from[1] !== cache.anime || to[1] !== cache.anime) return;
    const index = cache.episodes.findIndex(ep => ep.id === from[2]);
    const next = cache.episodes[index + 1];
    if (index < 0 || next?.id !== to[2] || !next.filler) return;
    const bar = document.querySelector(
      player + ' button[aria-label="Sonraki bölüme geç"] > span[style], ' +
      player + ' button[aria-label="Go to the next episode"] > span[style]'
    );
    if (!currentVideo.ended && bar?.style.transform !== "scaleX(1)") return;
    const target = cache.episodes.slice(index + 2).find(ep => !ep.filler);
    return target ? "/izle/" + cache.anime + "/" + target.id : "/anime/" + cache.anime;
  }

  // Explicit choices (including clicking the directly following filler) always win.
  for (const name of ["click", "keydown"]) {
    document.addEventListener(name, () => {
      if (!enabled) return;
      manual = true;
      setTimeout(() => { manual = false; }, 0);
    }, true);
  }
  const push = history.pushState;
  history.pushState = function (...args) {
    const before = location.pathname;
    const result = push.apply(this, args);
    if (!enabled || before === location.pathname) return result;
    const target = destination(before);
    playingPath = currentVideo = null;
    if (!route.test(location.pathname)) reset();
    if (target) location.replace(target);
    return result;
  };
  document.addEventListener("playing", e => void prepare(e.target), true);
  window.addEventListener("pagehide", reset);
  window.addEventListener("calium-story", event => {
    enabled = event.detail === true;
    if (!enabled) return reset();
    const video = document.querySelector(player + " video");
    if (video && !video.paused) void prepare(video);
  });
})();
