;(() => {
  "use strict";
  if (window !== window.top || location.origin !== "https://calium.fun") return;

  const strings = {
    tr: {
      title: "Altyazılar", builtIn: "Yerleşik", episode: "Bölüm seç", prefix: "B",
      loading: "Yükleniyor…", none: "Altyazı bulunamadı", unknown: "Bilinmeyen dil",
      missing: "IMDb kimliği bulunamadı", off: "Kapalı", failed: "Yüklenemedi",
      retry: "Tekrar dene", less: "Daha az göster", more: n => `+${n} dil`,
    },
    en: {
      title: "Subtitles", builtIn: "Built-in", episode: "Choose an episode", prefix: "E",
      loading: "Loading…", none: "No subtitles found", unknown: "Unknown language",
      missing: "IMDb ID unavailable", off: "Off", failed: "Could not load",
      retry: "Retry", less: "Show less", more: n => `+${n} languages`,
    },
  };

  function element(tag, value, style) {
    const node = document.createElement(tag);
    if (style) node.className = style;
    if (value != null) node.textContent = value;
    return node;
  }

  // Only metadata is read. No track, media, cookie or watch URL is forwarded.
  async function request(url, signal) {
    const response = await fetch(url, {
      signal: AbortSignal.any([signal, AbortSignal.timeout(10000)]),
      credentials: "omit", redirect: "error", referrerPolicy: "no-referrer",
    });
    if (!response.ok) throw new Error("HTTP");
    const json = await response.json();
    if (json.success === false) throw new Error("Source");
    return json;
  }

  function languageCounts(tracks, community, locale) {
    const names = new Intl.DisplayNames(locale, { type: "language", fallback: "none" });
    const aliases = new Map([["pob", "pt-BR"], ["zht", "zh-TW"], ["zhs", "zh-CN"]]);
    const seen = new Set();
    const counts = new Map();
    for (const track of tracks) {
      const link = community ? track?.url : track?.link;
      if (!link || typeof link !== "string" || seen.has(link)) continue;
      let url;
      try { url = new URL(link, location.origin); } catch { continue; }
      if (url.protocol !== "https:" || url.port || url.username || url.password) continue;
      if (community && !/(^|\.)strem\.io$/i.test(url.hostname)) continue;
      if (!community && url.origin !== location.origin) continue;
      seen.add(link);
      const raw = String(community ? track.lang || track.language : track.group).toLowerCase().replaceAll("_", "-");
      let label;
      try { label = names.of(aliases.get(raw) || raw); } catch { /* provider-specific labels */ }
      label ||= (!community && track.name) || strings[locale].unknown;
      counts.set(label, (counts.get(label) || 0) + 1);
    }
    const local = names.of(locale);
    return [...counts].sort(([a], [b]) => Number(b === local) - Number(a === local));
  }

  function episodeOptions(data, movie, text) {
    if (movie) return [{ season: 1, episode: 1, id: "film" }];
    return data.seasons.flatMap(season => season.episodes.flatMap(item => {
      const s = Number(season.number), e = Number(item.number);
      if (season.number == null || !Number.isSafeInteger(s) || s < 0 || !Number.isSafeInteger(e) || e < 1) return [];
      return [{ season: s, episode: e, id: String(item.ID), label: `S${s} ${text.prefix}${e}  ·  ${item.name}` }];
    }));
  }

  let enabled = window.__caliumOpenSubtitlesEnabled === true;
  let panel;

  function mount(parent, id, locale, watch) {
    const text = strings[locale];
    const lifetime = new AbortController();
    const host = element("section");
    host.setAttribute("aria-label", text.title);
    const root = host.attachShadow({ mode: "open" });
    const header = element("header");
    const title = element("h2", text.title);
    title.prepend(element("span", "CC"));
    title.firstChild.setAttribute("aria-hidden", "true");
    header.append(title);
    const builtIn = element("div", text.loading, "row");
    const community = element("div", "", "row");
    root.append(element("style", `
      :host {display:block; margin-top:18px; border:1px solid var(--border); background:var(--card);
        border-radius:16px; color:var(--foreground); font:inherit; overflow:hidden}
      header,h2,.row,.list {display:flex; align-items:center; flex-wrap:wrap; gap:8px}
      header,.row {padding:12px 16px; font-size:13px}
      header {justify-content:space-between}
      h2 {font-size:15px; margin:0; letter-spacing:-.02em}
      h2 span {color:var(--primary); border:1.5px solid; padding:0 3px; font-size:11px; border-radius:5px}
      .row {border-top:1px solid var(--border)}
      .row:empty {display:none}
      strong {min-width:110px; font-weight:600}
      .list {flex:1 1 250px; gap:6px; color:var(--muted-foreground)}
      .list span,select {color:var(--foreground); background:var(--muted); padding:4px 9px; border-radius:9px}
      select,button {cursor:pointer; font:inherit; border:none}
      select {max-width:min(320px,100%); text-overflow:ellipsis; padding:7px}
      button {background:transparent; color:var(--primary); font-weight:600; padding:5px 7px}
      button:focus-visible,select:focus-visible {outline:2px solid var(--primary); outline-offset:2px}
    `), header, builtIn, community);
    parent.append(host);

    function retry(row, run) {
      const button = element("button", text.retry);
      button.onclick = run;
      row.replaceChildren(element("span", text.failed), button);
    }

    function render(list, results, expanded = false) {
      list.replaceChildren();
      if (!results.length) list.textContent = text.none;
      for (const [label, count] of expanded ? results : results.slice(0, 4)) {
        list.append(element("span", count > 1 ? `${label} (${count})` : label));
      }
      if (results.length > 4) {
        const button = element("button", expanded ? text.less : text.more(results.length - 4));
        button.setAttribute("aria-expanded", String(expanded));
        button.onclick = () => {
          render(list, results, !expanded);
          list.lastChild.focus({ preventScroll: true });
        };
        list.append(button);
      }
    }

    let selection, imdb, movie, followWatch;
    let selectedManually = false;
    const pending = new Map();
    async function refresh(row) {
      if (!selection || lifetime.signal.aborted) return;
      pending.get(row)?.abort();
      const controller = new AbortController();
      pending.set(row, controller);
      const signal = AbortSignal.any([lifetime.signal, controller.signal]);
      const remote = row === community;
      const list = element("div", text.loading, "list");
      list.setAttribute("aria-live", "polite");
      row.replaceChildren(element("strong", remote ? "OpenSubtitles" : text.builtIn), list);
      if (remote && (!enabled || !imdb)) {
        list.textContent = enabled ? text.missing : text.off;
        return;
      }
      const { season, episode } = selection;
      const lookup = movie ? imdb : `${imdb}:${season}:${episode}`;
      const url = remote
        ? `https://opensubtitles-v3.strem.io/subtitles/${movie ? "movie" : "series"}/${encodeURIComponent(lookup)}.json`
        : `/api/anizium/episode?animeId=${id}&season=${season}&episode=${episode}`;
      try {
        const { subtitles } = await request(url, signal);
        if (!signal.aborted) render(list, languageCounts(subtitles || [], remote, locale));
      } catch {
        if (!signal.aborted) retry(list, () => refresh(row));
      }
    }

    async function load() {
      builtIn.textContent = text.loading;
      try {
        const { data } = await request(`/api/anizium/anime/${id}?externalIds=1&language=${locale}`, lifetime.signal);
        if (lifetime.signal.aborted) return;
        if (String(data.ID) !== id) throw new Error("Anime");
        movie = /^(film|movie)$/i.test(data.type?.trim());
        imdb = /^tt\d{7,10}$/.test(data.imdb_id) ? data.imdb_id : null;
        const episodes = episodeOptions(data, movie, text);
        const select = element("select");
        select.setAttribute("aria-label", text.episode);
        function pick() {
          const index = Number(select.value);
          selection = episodes[index];
          refresh(builtIn);
          refresh(community);
        }
        if (!episodes.length) {
          builtIn.textContent = text.none;
          return;
        }
        if (!movie) {
          episodes.forEach((episode, i) => select.add(new Option(episode.label, i)));
          select.selectedIndex = Math.max(0, episodes.findIndex(item => item.id === watch));
          select.onchange = () => {
            selectedManually = true;
            pick();
          };
          followWatch = episodeId => {
            if (selectedManually || watch === episodeId) return;
            watch = episodeId;
            const index = episodes.findIndex(item => item.id === watch);
            if (index < 0 || select.selectedIndex === index) return;
            select.selectedIndex = index;
            pick();
          };
          header.append(select);
        }
        pick();
      } catch {
        if (!lifetime.signal.aborted) retry(builtIn, load);
      }
    }
    load();
    return {
      host, parent, id, locale,
      refresh: () => refresh(community),
      // WatchCta can change after Calium finishes loading the account history.
      resume(episodeId) {
        if (followWatch) followWatch(episodeId);
        else watch = episodeId;
      },
      remove() { lifetime.abort(); host.remove(); },
    };
  }

  // Next.js swaps page content without reloading the WebView. Match the title's
  // actual WatchCta so that an outgoing page cannot receive the next show's panel.
  function sync() {
    const id = /^\/anime\/(\d+)\/?$/.exec(location.pathname)?.[1];
    const locale = document.documentElement.lang.startsWith("en") ? "en" : "tr";
    const parent = id && document.querySelector("main h1")?.parentElement;
    const link = parent && parent.querySelector(`a[href^="/izle/${id}/"]`);
    const watch = link && link.pathname.split("/")[3];
    if (link && panel?.parent === parent && panel.id === id && panel.locale === locale && panel.host.isConnected) {
      panel.resume(watch);
      return;
    }
    panel?.remove();
    panel = link ? mount(parent, id, locale, watch) : null;
  }
  window.addEventListener("calium-subtitles", event => {
    if (typeof event.detail !== "boolean" || enabled === event.detail) return;
    enabled = event.detail;
    panel?.refresh();
  });
  let frame;
  function schedule() {
    if (frame || (!panel && !location.pathname.startsWith("/anime/"))) return;
    frame = requestAnimationFrame(() => { frame = null; sync(); });
  }
  function start() {
    const observer = new MutationObserver(schedule);
    observer.observe(document.documentElement, { attributes: true, attributeFilter: ["lang"] });
    observer.observe(document.body, { childList: true, subtree: true, attributes: true, attributeFilter: ["href"] });
    window.navigation?.addEventListener("currententrychange", schedule);
    window.addEventListener("popstate", schedule);
    schedule();
  }
  if (document.readyState === "complete") start();
  else window.addEventListener("load", start, { once: true });
})();
