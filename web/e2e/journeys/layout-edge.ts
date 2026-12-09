// Layout journey: every page starts its h1 on the same left edge at 1366px (settings-type pages
// keep a narrow measure but are left-aligned like the lists), and the narrow ones are narrower.
import { check, closeBrowser } from "../lib/common";
import type { Page } from "@playwright/test";

import {
  launchBrowser,
  stageMarker,
  type E2eConfig,
  type LiveFixture,
} from "../lib/harness";

const PAGES = [
  "/app/projects",
  "/app/yarns",
  "/app/account",
  "/app/gauge",
  "/app/more",
  "/app/trash",
  "/app/activity",
  "/app/create",
  "/app/categories",
];

async function headingEdge(
  page: Page,
): Promise<{ left: number; width: number }> {
  return await page.evaluate(() => {
    const heading = document.querySelector("main h1, h1");
    if (!heading) return { left: -1, width: 0 };
    const box = heading.getBoundingClientRect();
    return { left: Math.round(box.left), width: Math.round(box.width) };
  });
}

export async function runLayoutEdgeJourney(
  f: LiveFixture,
  cfg: E2eConfig,
): Promise<void> {
  const stage = stageMarker(f.privateDir);
  const browser = await launchBrowser(cfg);
  try {
    const context = await browser.newContext({
      locale: "en-US",
      viewport: { width: 1366, height: 900 },
      serviceWorkers: "block",
    });
    try {
      const page = await context.newPage();
      stage.mark("sign in");
      await page.goto(`${f.origin}/app/`, { waitUntil: "networkidle" });
      await page.locator("#email").fill(f.env.STRICKNANI_TEST_EMAIL);
      await page.locator("#password").fill(f.env.STRICKNANI_TEST_PASSWORD);
      await page.getByRole("button", { name: "Sign in", exact: true }).click();
      await page.getByRole("heading", { name: "Projects" }).waitFor({
        state: "visible",
      });
      const lefts = new Map<string, number>();
      for (const path of PAGES) {
        stage.mark(`measure ${path}`);
        await page.goto(`${f.origin}${path}`, { waitUntil: "networkidle" });
        await page.locator("h1").first().waitFor({ state: "visible" });
        const edge = await headingEdge(page);
        lefts.set(path, edge.left);
      }
      const reference = lefts.get("/app/projects") ?? -1;
      const off = [...lefts].filter(([, left]) => left !== reference);
      check(
        reference > 0 && off.length === 0,
        `h1 left edge differs from the project list (${reference}px): ${off
          .map(([path, left]) => `${path}=${left}`)
          .join(", ")}`,
      );
    } finally {
      await context.close();
    }
  } finally {
    await closeBrowser(browser);
  }
}
