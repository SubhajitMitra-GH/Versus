import { chromium } from "playwright";
const BASE = "https://verzuz.duckdns.org";
const browser = await chromium.launch();
const errs = [];

async function player(name) {
  const ctx = await browser.newContext({ viewport: { width: 1440, height: 900 }, deviceScaleFactor: 2 });
  const page = await ctx.newPage();
  page.on("pageerror", e => errs.push(`${name}: ${e.message}`));
  page.on("console", m => { if (m.type() === "error") errs.push(`${name}: ${m.text()}`); });
  await page.goto(BASE + "/duel/", { waitUntil: "networkidle" });
  await page.fill('input[placeholder="Pick a display name"]', name);
  await page.click('button[type="submit"]');
  await page.getByRole("button", { name: /find an opponent/i }).click({ timeout: 20000 });
  return { ctx, page };
}

try {
  const a = await player("liveA");
  await a.page.waitForTimeout(700);
  const b = await player("liveB");

  await a.page.waitForSelector("text=Submit", { timeout: 30000 });
  await a.page.waitForTimeout(1500);
  await a.page.screenshot({ path: "shots/live-duel.png" });
  console.log("MATCHED on the live server");

  // Submit and wait for a real verdict from the EC2 judge.
  await a.page.keyboard.press("Meta+Enter");
  await a.page.waitForTimeout(9000);
  await a.page.screenshot({ path: "shots/live-verdict.png" });

  const verdict = await a.page.locator("text=/tests/").first().textContent().catch(() => null);
  console.log("VERDICT TEXT:", verdict);

  await a.ctx.close(); await b.ctx.close();
} catch (e) {
  console.log("FAILED:", e.message.split("\n")[0]);
}
await browser.close();
console.log(errs.length ? "CONSOLE ERRORS:\n" + errs.join("\n") : "no console errors");
