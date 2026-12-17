// Exercise the same local HTML and WebView2 postMessage boundary as the Windows host.
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { createRequire } from "node:module";
import { test } from "node:test";

const html = readFileSync(new URL("../web/toolbar.html", import.meta.url), "utf8");
const require = createRequire(import.meta.url);
let chromium;
try { ({ chromium } = require("playwright")); } catch (error) {
  if (error.code !== "MODULE_NOT_FOUND") throw error;
}

test("settings remain local, emit only booleans and fit both desktop heights", {
  skip: chromium ? false : "Install Playwright for Chromium tests",
}, async t => {
  const browser = await chromium.launch({ executablePath: process.env.CHROMIUM_PATH, headless: true });
  t.after(() => browser.close());
  const page = await browser.newPage({ viewport: { width: 800, height: 46 } });
  page.setDefaultTimeout(3500);
  const errors = [], network = [];
  page.on("pageerror", error => errors.push(error.message));
  await page.route("**/*", route => { network.push(route.request().url()); return route.abort(); });
  await page.evaluate(() => {
    window.messages = [];
    window.ipc = { postMessage(raw) { window.messages.push(JSON.parse(raw)); } };
  });
  await page.setContent(html);
  const last = () => page.evaluate(() => window.messages.at(-1));
  assert.deepEqual(await last(), { action: "ready" });
  assert.ok(await page.locator("#settings").isDisabled());
  assert.equal(await page.locator("input:not([type=checkbox])").count(), 0);
  const defaults = { discord_enabled: false, open_subtitles: true };
  await page.evaluate(settings => window.caliumConfigure(settings), defaults);
  assert.equal((await page.locator("nav").boundingBox()).height, 46);
  assert.equal(await page.evaluate(() => document.documentElement.scrollWidth), 800);
  for (const action of ["home", "back", "forward", "reload", "library", "calendar", "open", "fullscreen"]) {
    await page.locator('[data-action="' + action + '"]').click();
    assert.deepEqual(await last(), { action });
  }

  await page.locator("#discord").click();
  assert.deepEqual(await last(), { action: "expand" });
  await page.setViewportSize({ width: 800, height: 386 });
  assert.equal((await page.locator("#panel").boundingBox()).height, 340);
  assert.equal(await page.locator("#panel").evaluate(el => el.scrollHeight), 340);
  assert.equal(await page.locator("#presence").isChecked(), false);
  assert.equal(await page.locator("#subtitles").isChecked(), true);
  await page.locator("#presence").click();
  await page.keyboard.press("Escape");
  assert.deepEqual(await last(), { action: "collapse" });
  await page.keyboard.press("Control+,");
  assert.deepEqual(await last(), { action: "expand" });
  assert.equal(await page.locator("#presence").isChecked(), false);
  await page.locator("#presence").click();
  assert.equal(await page.locator("#story").isChecked(), false);
  await page.locator("#story").click();
  await page.locator("#subtitles").click();
  await page.locator("#save").click();
  const changed = { discord_enabled: true, open_subtitles: false, main_story_only: true };
  assert.deepEqual(await last(), { action: "save", ...changed });
  assert.ok(await page.locator("#save").isDisabled());
  await page.evaluate(() => window.caliumError("<b>failed</b>"));
  assert.equal(await page.locator("#error").innerText(), "<b>failed</b>");
  assert.equal(await page.locator("#error b").count(), 0);
  await page.locator("#save").click();
  await page.evaluate(settings => window.caliumConfigure(settings), changed);
  assert.deepEqual(await last(), { action: "collapse" });
  assert.ok(await page.locator("#panel").isHidden());
  assert.equal(await page.locator("#sharing").innerText(), "Paylaşım açık");
  await page.keyboard.press("F11");
  assert.deepEqual(await last(), { action: "fullscreen" });
  await page.locator("#downloads").click();
  assert.deepEqual(await last(), {action:"downloads"});
  await page.locator("#fetch").click();
  assert.deepEqual(await last(), {action:"download"});
  await page.evaluate(() => window.caliumDownloads({keys:["23_42"],busy:true,message:"4 MiB"}));
  await page.locator("#abort").focus();
  await page.evaluate(() => window.caliumProgress("8 MiB"));
  assert.equal(await page.locator("#status").textContent(), "8 MiB");
  assert.equal(await page.evaluate(() => document.activeElement.id), "abort");
  await page.locator("#abort").click();
  assert.deepEqual(await last(), {action:"cancel"});
  await page.locator("#files button").first().click();
  assert.deepEqual(await last(), {action:"offline",key:"23_42"});
  await page.locator("#files button").last().click();
  assert.equal((await last()).action, "offline");
  await page.locator("#files button").last().click();
  assert.deepEqual(await last(), {action:"remove",key:"23_42"});
  await page.keyboard.press("Escape");
  assert.deepEqual(await last(), {action:"collapse"});
  assert.deepEqual(errors, []);
  assert.deepEqual(network, []);
});
