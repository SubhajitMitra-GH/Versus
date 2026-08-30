import { chromium } from "playwright";

const DESKTOP = { width: 1440, height: 900 };
const MOBILE  = { width: 390,  height: 844 };
const BASE = "http://localhost:3000";

const browser = await chromium.launch();
const errors = [];

async function shot(path, file, viewport) {
  const ctx = await browser.newContext({ viewport, deviceScaleFactor: 2 });
  const page = await ctx.newPage();
  page.on("console", m => { if (m.type() === "error") errors.push(`${file}: ${m.text()}`); });
  page.on("pageerror", e => errors.push(`${file}: ${e.message}`));
  await page.goto(BASE + path, { waitUntil: "networkidle" });
  await page.waitForTimeout(1800); // let the GSAP timeline finish
  await page.screenshot({ path: `shots/${file}.png`, fullPage: false });
  // horizontal overflow check
  const overflow = await page.evaluate(() =>
    document.documentElement.scrollWidth - document.documentElement.clientWidth);
  if (overflow > 0) errors.push(`${file}: page scrolls horizontally by ${overflow}px`);
  await ctx.close();
}

for (const [p, name] of [["/", "marquee"], ["/signin", "signin"], ["/duel", "coinslot"]]) {
  await shot(p, `${name}-desktop`, DESKTOP);
  await shot(p, `${name}-mobile`, MOBILE);
}

/* --- drive a real duel: two guests, both queue, screenshot the match --- */
async function player(name, viewport) {
  const ctx = await browser.newContext({ viewport, deviceScaleFactor: 2 });
  const page = await ctx.newPage();
  page.on("pageerror", e => errors.push(`${name}: ${e.message}`));
  await page.goto(BASE + "/duel", { waitUntil: "networkidle" });
  await page.fill('input[placeholder="Pick a display name"]', name);
  await page.click('button[type="submit"]');
  await page.getByRole("button", { name: /find an opponent/i }).click({ timeout: 15000 });
  return { ctx, page };
}

try {
  const a = await player("alice", DESKTOP);
  await a.page.waitForTimeout(600);
  const b = await player("bob", DESKTOP);

  // Both should now be in a duel.
  await a.page.waitForSelector("text=Submit", { timeout: 20000 });
  await a.page.waitForTimeout(1200);
  await a.page.screenshot({ path: "shots/duel-desktop.png" });

  const mobileCheck = await browser.newContext({ viewport: MOBILE, deviceScaleFactor: 2 });
  const mp = await mobileCheck.newPage();
  await mp.goto(BASE + "/duel", { waitUntil: "networkidle" });
  await mp.screenshot({ path: "shots/coinslot-mobile2.png" });
  await mobileCheck.close();

  // Submit a deliberately wrong answer to capture the verdict + opponent feed.
  await a.page.keyboard.press("Meta+Enter");
  await a.page.waitForTimeout(6000);
  await a.page.screenshot({ path: "shots/duel-verdict.png" });
  await b.page.screenshot({ path: "shots/duel-opponent-view.png" });

  await a.ctx.close(); await b.ctx.close();
  console.log("DUEL: matched and screenshotted");
} catch (e) {
  console.log("DUEL FAILED:", e.message.split("\n")[0]);
}

await browser.close();
console.log(errors.length ? "PROBLEMS:\n" + errors.join("\n") : "no console errors, no overflow");
