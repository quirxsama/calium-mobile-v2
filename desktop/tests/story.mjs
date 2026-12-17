import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { test } from "node:test";
import { runInNewContext } from "node:vm";

const source = readFileSync(new URL("../web/story.js", import.meta.url), "utf8");
const flush = () => new Promise(resolve => setImmediate(resolve));
const seasons = [
  { episodes: [{ ID: "first" }, { ID: "optional", filler: true }] },
  { episodes: [{ ID: "extra", filler: true }, { ID: "return", filler: false }] },
];

async function fixture({ enabled = true, ended = true, bar, data = { ID: "42", seasons } } = {}) {
  const requests = [], redirects = [], listeners = {};
  const video = { ended: false, paused: false };
  const location = {
    origin: "https://calium.fun", pathname: "/izle/42/first",
    replace: target => redirects.push(target),
  };
  const history = { pushState(_state, _title, path) { location.pathname = path; } };
  const window = { addEventListener(name, handler) { listeners[name] = handler; } };
  window.top = window;
  const document = {
    ...window,
    querySelector: selector => selector.endsWith(" video") ? video : { style: { transform: bar } },
  };
  runInNewContext(source, {
    window, document, location, history, AbortController, clearTimeout, setTimeout,
    async fetch(url, options) {
      requests.push({ url, ...options });
      return { ok: true, json: async () => ({ data }) };
    },
  });
  if (enabled) listeners["calium-story"]({ detail: true });
  listeners.playing({ target: video });
  await flush();
  video.ended = ended;
  return { requests, redirects, listeners, push: path => history.pushState(null, "", path) };
}

test("main story skips only confirmed consecutive fillers at automatic advance", async () => {
  for (const config of [{}, { ended: false, bar: "scaleX(1)" }]) {
    const f = await fixture(config);
    assert.equal(f.requests.length, 1);
    assert.equal(f.requests[0].credentials, "omit");
    f.push("/izle/42/optional");
    assert.deepEqual(f.redirects, ["/izle/42/return"]);
  }
  const f = await fixture({ data: { ID: "42", seasons: [seasons[0]] } });
  f.push("/izle/42/optional");
  assert.deepEqual(f.redirects, ["/anime/42"]);
});

test("default off, manual choices, incomplete or wrong metadata do not redirect", async () => {
  const off = await fixture({ enabled: false });
  off.push("/izle/42/optional");
  assert.equal(off.requests.length + off.redirects.length, 0);
  for (const name of ["click", "keydown", "pagehide", "calium-story"]) {
    const f = await fixture();
    f.listeners[name]({ detail: false });
    f.push("/izle/42/optional");
    assert.deepEqual(f.redirects, []);
  }
  for (const config of [
    { ended: false, bar: "scaleX(0.5)" }, { data: { ID: "other", seasons } },
    { data: { ID: "42", seasons: [...seasons, seasons[0]] } }, { data: null },
  ]) {
    const f = await fixture(config);
    f.push("/izle/42/optional");
    assert.deepEqual(f.redirects, []);
  }
  for (const path of ["/izle/42/extra", "/izle/other/optional", "/anime/42"]) {
    const f = await fixture();
    f.push(path);
    assert.deepEqual(f.redirects, []);
  }
});
