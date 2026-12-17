(() => {
  if (window !== top || location.origin !== 'https://calium.fun') return;
  const selector = '.watch-page-shell .anizium-player video';
  const video = () => /^\/izle\/[^/]+\/[^/]+\/?$/.test(location.pathname) &&
    document.querySelector(selector);
  // During an SPA episode switch the old video may stay visible under the new route.
  const sources = new WeakMap();
  window.caliumDownloadSource = () => {
    const v = video(), source = v && sources.get(v);
    if (!source || !v.readyState || v.error || v.currentSrc !== source[1] ||
        location.pathname !== source[0]) return null;
    return source;
  };
  const status = playing => window.ipc.postMessage(JSON.stringify({kind:'media', playing}));
  let stopped = false;
  window.caliumMedia = action => {
    const v = video();
    if (!v) return;
    if (action === 'toggle') action = v.paused ? 'play' : 'pause';
    if (action === 'play') v.play().catch(() => {});
    if (action === 'pause' || action === 'stop') v.pause();
    if (action === 'stop') {
      stopped = true;
      v.currentTime = 0;
      status(null);
    }
  };
  for (const name of ['loadstart', 'playing', 'pause', 'ended', 'emptied', 'error']) {
    document.addEventListener(name, e => {
      const v = e.target;
      if (v !== video()) return;
      if (name === 'playing') {
        stopped = false;
        if (!sources.has(v)) sources.set(v, [location.pathname, v.currentSrc]);
        status(true);
      } else if (name === 'pause') {
        if (!stopped && !v.ended) status(false);
      } else {
        sources.delete(v);
        status(null);
      }
    }, true);
  }
  window.addEventListener('pagehide', () => status(null));
})();
