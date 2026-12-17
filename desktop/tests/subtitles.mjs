// Run with Node 22+ and Playwright installed. No live accounts or requests.
import assert from "node:assert/strict";
import { createRequire } from "node:module";
import { test } from "node:test";
import { fileURLToPath } from "node:url";

const require = createRequire(import.meta.url);
let chromium;
try { ({ chromium } = require("playwright")); } catch (error) {
  if (error.code !== "MODULE_NOT_FOUND") throw error;
}
const script = fileURLToPath(new URL("../web/subtitles.js", import.meta.url));
const root = "https://calium.fun";
const headers = { "access-control-allow-origin": "*" };
const tracks = [
  { lang: "eng", url: "https://subs5.strem.io/1" },
  { lang: "eng", url: "https://subs5.strem.io/1" },
  { lang: "en", url: "https://subs5.strem.io/2" },
  { lang: "spa", url: "https://subs5.strem.io.bad.example/3" },
  { lang: "pob", url: "https://subs5.strem.io/4" },
  { lang: "tur", url: "https://subs5.strem.io/5" },
  { lang: "jpn", url: "https://subs5.strem.io/6" },
  { lang: "fra", url: "https://subs5.strem.io/7" },
];

test("Calium PC subtitle availability", { skip: chromium ? false : "Install Playwright for Chromium tests" }, async t => {
  const browser = await chromium.launch({ executablePath: process.env.CHROMIUM_PATH, headless: true });
  t.after(() => browser.close());
  const page = await browser.newPage({ viewport: { width: 390, height: 760 } });
  page.setDefaultTimeout(4000);
  const errors = [];
  page.on("pageerror", e => errors.push(e.message));
  await page.addInitScript({ path: script });
  const queries = [];
  let failed = false;
  await page.route("**/*", async route => {
    const req = route.request();
    const url = new URL(req.url());
    if (req.resourceType() === "document") {
      return route.fulfill({ contentType: "text/html", body:
        '<html lang="en"><body><main><div><h1>Fixture</h1><div><a href="/izle/9/32">Resume</a></div></div></main></body></html>' });
    }
    queries.push(url.href);
    if (url.pathname.startsWith("/api/anizium/anime/")) {
      const id = url.pathname.split("/").pop();
      const tr = url.searchParams.get("language") === "tr";
      const seasons = [
        { number: 1, episodes: [{ number: 1, name: null, ID: "31" }] },
        { number: 2, episodes: [{ number: 3, name: tr ? "Yeni" : "<b>New</b>", ID: "32",
          overview: tr ? "Bölüm özeti" : "An <i>unexpected</i> return" }] },
      ];
      return route.fulfill({ json: { success: true, data: {
        ID: id, imdb_id: id === "5" ? null : "tt2560140", type: id === "6" ? "movie" : "series",
        seasons: tr ? seasons.reverse() : seasons,
      } } });
    }
    if (url.pathname.endsWith("/episode")) {
      return route.fulfill({ json: { success: true, subtitles: [
        { group: "tr", link: "/api/anizium/asset?url=PRIVATE", name: "Türkçe" },
      ] } });
    }
    if (url.hostname !== "opensubtitles-v3.strem.io") return route.abort();
    assert.equal(req.headers().cookie, undefined);
    assert.equal(req.headers().referer, undefined);
    if (failed) return route.fulfill({ status: 503, headers, body: "" });
    return route.fulfill({ json: { subtitles: tracks }, headers });
  });

  const panel = page.locator("section");
  const open = panel.locator(".row").last();
  async function toggle(detail) {
    await page.evaluate(detail => window.dispatchEvent(new CustomEvent("calium-subtitles", { detail })), detail);
  }
  async function navigate(id) {
    await page.evaluate(id => {
      history.pushState(null, "", "/anime/" + id);
      document.querySelector("a").href = "/izle/" + id + "/31";
    }, id);
  }
  await page.goto("https://other.example/anime/9");
  assert.equal(await panel.count(), 0);
  assert.deepEqual(queries, []);
  await page.goto(root + "/anime/9");
  await open.getByText("Off").waitFor();
  assert.equal(queries.some(url => url.startsWith("https://opensubtitles")), false);
  await toggle(true);
  await open.getByText("English (2)").waitFor();
  await panel.locator(".row").first().getByText("Turkish").waitFor();
  assert.ok(queries.includes(root + "/api/anizium/episode?animeId=9&season=2&episode=3"));
  assert.ok(queries.includes("https://opensubtitles-v3.strem.io/subtitles/series/tt2560140%3A2%3A3.json"));
  assert.equal(await panel.locator("select").inputValue(), "1");
  const detail = panel.locator(".episode");
  assert.equal(await panel.locator("b,i").count(), 0);
  assert.equal(await detail.locator("strong").textContent(), "S2 E3  ·  <b>New</b>");
  assert.equal(await detail.locator("p").textContent(), "An <i>unexpected</i> return");
  assert.equal(await page.evaluate(() => document.documentElement.scrollWidth), 390);
  await open.getByRole("button").click();
  await open.getByText("French").waitFor();
  assert.doesNotMatch(await open.innerText(), /Spanish|PRIVATE|https:/);

  await toggle(false);
  await open.getByText("Off").waitFor();
  // A delayed account history response should update the automatic selection.
  await page.evaluate(() => { document.querySelector("a").href = "/izle/9/31"; });
  await page.waitForFunction(() => document.querySelector("section").shadowRoot.querySelector("select").value === "0");
  await panel.locator(".row").first().getByText("Turkish").waitFor();
  assert.equal(await detail.textContent(), "S1 E1");
  const previous = queries.length;
  await panel.locator("select").selectOption("1");
  await panel.locator(".row").first().getByText("Turkish").waitFor();
  assert.deepEqual(queries.slice(previous), [root + "/api/anizium/episode?animeId=9&season=2&episode=3"]);
  await page.evaluate(() => { document.querySelector("a").href = "/izle/9/31"; });
  failed = true;
  await toggle(true);
  await open.getByRole("button", { name: "Retry" }).waitFor();
  await panel.locator(".row").first().getByText("Turkish").waitFor();
  failed = false;
  await open.getByRole("button", { name: "Retry" }).click();
  await open.getByText("English (2)").waitFor();
  assert.ok(queries.at(-1).endsWith("tt2560140%3A2%3A3.json"));

  // A manual episode choice survives a locale change, even when the season order changes.
  await page.evaluate(() => { document.documentElement.lang = "tr-TR"; });
  await detail.getByText("Bölüm özeti").waitFor();
  assert.match(await detail.innerText(), /S2 B3.*Yeni/);
  assert.doesNotMatch(await detail.innerText(), /unexpected/);
  assert.equal(await panel.locator("select").inputValue(), "0");
  assert.ok(queries.includes(root + "/api/anizium/anime/9?externalIds=1&language=tr"));
  await page.evaluate(() => { document.documentElement.lang = "EN-us"; });
  await detail.getByText("An <i>unexpected</i> return").waitFor();
  assert.equal(await panel.locator("select").inputValue(), "1");
  await navigate("5");
  await open.getByText("IMDb ID unavailable").waitFor();
  assert.equal(await detail.textContent(), "S1 E1");
  await page.evaluate(() => { document.documentElement.lang = "tr"; });
  await open.getByText("IMDb kimliği bulunamadı").waitFor();
  await navigate("6");
  await open.getByText("İngilizce (2)").waitFor();
  assert.equal(await panel.locator("select").count(), 0);
  assert.equal(await detail.textContent(), "");
  assert.ok(queries.includes("https://opensubtitles-v3.strem.io/subtitles/movie/tt2560140.json"));
  await page.evaluate(() => history.pushState(null, "", "/"));
  await panel.waitFor({ state: "detached" });
  assert.deepEqual(errors, []);
});
