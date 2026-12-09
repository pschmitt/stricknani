// Impersonation journey: an administrator starts acting as a member from Admin > Users, sees the
// red "You are acting as" banner and the member's data (not their own), is refused the
// administration API meanwhile, and returns to Admin > Users when they stop.
import { expect, type Page } from "@playwright/test";

import { check, closeBrowser } from "../lib/common";
import {
  launchBrowser,
  stageMarker,
  type E2eConfig,
  type LiveFixture,
} from "../lib/harness";
import { PROJECT_NAME } from "../lib/seed";
import { createFixtureAdmin } from "./admin";

async function signIn(
  page: Page,
  origin: string,
  email: string,
  password: string,
): Promise<void> {
  await page.goto(`${origin}/app/`, { waitUntil: "networkidle" });
  await page.locator("#email").waitFor({ state: "visible" });
  await page.locator("#email").fill(email);
  await page.locator("#password").fill(password);
  await page.getByRole("button", { name: "Sign in", exact: true }).click();
  await page.getByRole("heading", { name: "Projects" }).waitFor({
    state: "visible",
  });
}

export async function runImpersonationJourney(
  f: LiveFixture,
  cfg: E2eConfig,
): Promise<void> {
  const stage = stageMarker(f.privateDir);
  const admin = await createFixtureAdmin(f, cfg);
  const memberEmail = f.env.STRICKNANI_TEST_EMAIL;
  const browser = await launchBrowser(cfg);
  try {
    const context = await browser.newContext({
      locale: "en-US",
      viewport: { width: 1280, height: 900 },
      serviceWorkers: "block",
    });
    try {
      const page = await context.newPage();
      stage.mark("sign in as the administrator");
      await signIn(page, f.origin, admin.email, admin.password);
      const banner = page.locator("[data-impersonation-banner]");
      check(
        (await banner.count()) === 0,
        "the impersonation banner showed before impersonating",
      );
      stage.mark("start impersonating the member");
      await page.goto(`${f.origin}/app/admin/users`, {
        waitUntil: "networkidle",
      });
      const row = page.locator(".user-row").filter({ hasText: memberEmail });
      await row.waitFor({ state: "visible" });
      await row.locator(".action-overflow__trigger").click();
      await page.getByRole("menuitem", { name: "Impersonate" }).click();
      const dialog = page.getByRole("dialog", {
        name: "Impersonate this account?",
      });
      await dialog.waitFor({ state: "visible" });
      await dialog
        .getByRole("button", { name: "Impersonate", exact: true })
        .click();

      stage.mark("the banner names the member and the library is theirs");
      await banner.waitFor({ state: "visible" });
      await expect(banner).toContainText("You are acting as");
      await page.goto(`${f.origin}/app/projects`, {
        waitUntil: "networkidle",
      });
      await expect(page.getByText(PROJECT_NAME).first()).toBeVisible();
      await expect(banner).toBeVisible();
      // The session now belongs to the member.
      const current: unknown = await (
        await page.request.get(`${f.origin}/api/v2/session`)
      ).json();
      check(
        JSON.stringify(current).includes(memberEmail),
        "the session did not describe the impersonated member",
      );

      stage.mark("the member's Account page opens while impersonating");
      // Its sign-in identities request once answered 401 here, which the app took for an
      // expired session and sent the administrator to the login page after stopping.
      const identities = page.waitForResponse((response) =>
        response.url().endsWith("/api/v2/account/identities"),
      );
      await page.goto(`${f.origin}/app/account`, { waitUntil: "networkidle" });
      const identitiesStatus = (await identities).status();
      check(
        identitiesStatus === 200,
        `the identities request answered ${identitiesStatus} while impersonating`,
      );
      await expect(banner).toBeVisible();

      stage.mark("administration is refused while impersonating");
      const refused = await page.request.get(`${f.origin}/api/v2/admin/users`);
      check(
        refused.status() === 403,
        `the administration API answered ${refused.status()} while impersonating`,
      );

      stage.mark("stop impersonating");
      await banner
        .getByRole("button", { name: "Stop impersonating", exact: true })
        .click();
      await page.waitForURL("**/app/admin/users");
      await banner.waitFor({ state: "hidden" });
      await page
        .locator(".user-row")
        .filter({ hasText: memberEmail })
        .waitFor({ state: "visible" });
      const allowed = await page.request.get(`${f.origin}/api/v2/admin/users`);
      check(
        allowed.status() === 200,
        `the administration API answered ${allowed.status()} after stopping`,
      );
    } finally {
      await context.close();
    }
  } finally {
    await closeBrowser(browser);
  }
}
