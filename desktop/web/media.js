(() => {
  if (window !== top || location.origin !== 'https://calium.fun') return;
  const video = () => location.pathname.startsWith('/izle/') &&
    document.querySelector('.watch-page-shell .anizium-player video');
  window.caliumMedia = action => {
    const v = video();
    if (!v) return;
    if (action === 'toggle') action = v.paused ? 'play' : 'pause';
    if (action === 'play') v.play().catch(() => {});
    if (action === 'pause' || action === 'stop') v.pause();
    if (action === 'stop') v.currentTime = 0;
  };
  for (const name of ['playing', 'pause', 'ended', 'emptied']) {
    document.addEventListener(name, e => {
      if (e.target === video()) {
        window.ipc.postMessage(JSON.stringify({kind:'media', playing:name === 'playing'}));
      }
    }, true);
  }
})();
