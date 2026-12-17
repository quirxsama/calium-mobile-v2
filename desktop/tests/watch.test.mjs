import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { test } from "node:test";
import { runInNewContext } from "node:vm";

const script = readFileSync(new URL("../web/watch.js", import.meta.url), "utf8");
const flush = () => new Promise(resolve => setImmediate(resolve));
const data = { ID: "42", seasons: [
  { number: 3, episodes: [{ ID: "other", number: 3 }] },
  { number: "1", episodes: [{ ID: "abc", number: "2" }, { ID: "def", number: 3 }] },
] };

function events() {
  const handlers = new Map();
  return {
    addEventListener(name, handler) { handlers.set(name, handler); },
    emit(type, fields = {}) { handlers.get(type)?.({ type, ...fields }); },
  };
}

function fixture({ origin = "https://calium.fun", pathname = "/izle/42/abc",
  enabled = true, frame = false, paused = true, response = async () => ({ data }) } = {}) {
  const messages = [], requests = [], timers = new Set();
  const location = { origin, pathname };
  const video = { currentTime: 30.8, duration: 240.3, paused, readyState: 4 };
  const window = {
    ...events(), navigation: events(), __caliumPresenceEnabled: enabled,
    ipc: { postMessage: body => messages.push(JSON.parse(body)) },
  };
  window.top = frame ? {} : window;
  const document = {
    ...events(), player: video, overlay: false,
    querySelector(selector) {
      if (selector === ".watch-page-shell .anizium-player video") return this.player;
      if (selector === '.watch-page-shell a[href="/anime/42"]') return { textContent: "  Calium   Test " };
      if (this.overlay && selector.includes("role=alert")) return {};
      return null;
    },
  };
  runInNewContext(script, {
    window, document, location, AbortController, clearTimeout, setTimeout,
    setInterval(fn, ms) { assert.equal(ms, 15000); timers.add(fn); return fn; },
    clearInterval(fn) { timers.delete(fn); },
    async fetch(url, options) {
      requests.push({ url, ...options });
      return { ok: true, json: response };
    },
  });
  return {
    window, document, video, requests, messages, timers,
    media: type => document.emit(type, { target: video }),
    async play() {
      video.paused = false;
      document.emit("playing", { target: video });
      await flush();
    },
    navigate(path) { location.pathname = path; window.navigation.emit("currententrychange"); },
    consent(detail) { window.emit("calium-presence", { detail }); },
  };
}

test("disabled, embedded, foreign, non-watch and trailer videos never resolve or report", async () => {
  for (const options of [{ enabled: false }, { frame: true }, { origin: "https://calium.fun.fake" },
    { pathname: "/anime/42" }, { pathname: "/izle/42/abc/extra" }]) {
    const f = fixture(options);
    await f.play();
    assert.equal(f.messages.length + f.requests.length + f.timers.size, 0);
  }
  const f = fixture();
  f.document.emit("playing", { target: { ...f.video, paused: false } });
  f.document.overlay = true;
  await f.play();
  assert.equal(f.messages.length + f.requests.length, 0);
});

test("uses opaque ID match and only playback fields, seeks and a single heartbeat", async () => {
  const f = fixture();
  await f.play();
  await f.play();
  assert.equal(f.requests.length, 1);
  assert.equal(f.requests[0].url, "/api/anizium/anime/42?language=tr");
  assert.equal(f.requests[0].credentials, "omit");
  assert.equal(f.requests[0].referrerPolicy, "no-referrer");
  assert.deepEqual(f.messages, [{
    kind: "playing", title: "Calium Test", season: 1, episode: 2,
    position_secs: 30, duration_secs: 241,
  }]);
  assert.equal(f.timers.size, 1);
  f.video.currentTime = 135;
  f.media("seeked");
  assert.equal(f.messages.at(-1).position_secs, 135);
  f.video.currentTime = 150;
  for (const tick of f.timers) tick();
  assert.equal(f.messages.at(-1).position_secs, 150);
  f.document.player = null;
  for (const tick of f.timers) tick();
  assert.deepEqual(f.messages.at(-1), { kind: "clear" });
  assert.equal(f.timers.size, 0);
});

test("switch clears old playback, waits for the replacement source and reuses one series lookup", async () => {
  const f = fixture();
  await f.play();
  f.navigate("/izle/42/def");
  assert.deepEqual(f.messages.at(-1), { kind: "clear" });
  await f.play();
  assert.equal(f.messages.length, 2);
  f.media("loadstart");
  await f.play();
  assert.equal(f.messages.at(-1).episode, 3);
  assert.equal(f.requests.length, 1);
  f.navigate("/arama");
  assert.deepEqual(f.messages.at(-1), { kind: "clear" });
  assert.equal(f.timers.size, 0);
});

test("late metadata cannot resurrect an old episode", async () => {
  let resolve;
  const f = fixture({ response: () => new Promise(done => { resolve = done; }) });
  await f.play();
  f.navigate("/izle/42/def");
  assert.equal(f.requests[0].signal.aborted, true);
  resolve({ data });
  await flush();
  assert.deepEqual(f.messages, []);
  assert.equal(f.timers.size, 0);
});

test("films omit episode coordinates; opt-out and media lifecycle clear immediately", async () => {
  const f = fixture({ pathname: "/izle/42/film", paused: false, enabled: false });
  f.consent("true");
  assert.equal(f.messages.length, 0);
  f.consent(true);
  await flush();
  assert.equal(f.messages[0].season, null);
  assert.equal(f.messages[0].episode, null);
  f.consent(false);
  assert.deepEqual(f.messages.at(-1), { kind: "clear" });
  assert.equal(f.timers.size, 0);
  f.consent(true);
  await flush();
  for (const type of ["pause", "ended", "error", "emptied", "abort"]) {
    f.media(type);
    assert.deepEqual(f.messages.at(-1), { kind: "clear" });
    await f.play();
    assert.equal(f.messages.at(-1).kind, "playing");
  }
  f.window.emit("pagehide");
  assert.deepEqual(f.messages.at(-1), { kind: "clear" });
  assert.equal(f.timers.size, 0);
  assert.equal(f.requests.length, 2);
});

test("unavailable or invalid metadata falls back to the verified title, never guessed numbers", async () => {
  for (const response of [async () => { throw Error("offline"); }, async () => ({ data: { ...data, ID: "123" } })]) {
    const f = fixture({ response });
    await f.play();
    assert.equal(f.messages[0].title, "Calium Test");
    assert.equal(f.messages[0].season, null);
    assert.equal(f.messages[0].episode, null);
  }
});

test("reports matched episode names and allows only public posters", async () => {
  for (const poster of [
    "https://image.tmdb.org/t/p/w500/cover.jpg",
    "https://image.tmdb.org/t/p/w500/cover.jpg?token=private",
    "/api/anizium/asset?url=private",
    "https://image.tmdb.org.example/cover.jpg",
  ]) {
    const f = fixture({ response: async () => ({ data: {
      ID: "42", poster,
      seasons: [{ number: 2, episodes: [
        { ID: "other", name: "Other", number: 1 }, { ID: "abc", name: "Son", number: 7 },
      ] }],
    } }) });
    await f.play();
    assert.equal(f.messages[0].episode_title, "Son");
    assert.equal(f.messages[0].poster, poster.endsWith("w500/cover.jpg") ? poster : undefined);
  }
});
