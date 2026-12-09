// Passkey journey: add a passkey on the Account page and sign in with it, using Chromium's CDP
// virtual authenticator. Needs no fixture support: the server enables passkeys by default and
// derives the relying party from its trusted hosts (default "localhost,127.0.0.1,[::1]"), so the
// RP ID is "localhost" and the browser must use the `localhost` host name, not the fixture's
// 127.0.0.1 address (WebAuthn refuses IP addresses as RP IDs).
import { check, closeBrowser } from "../lib/common";
import { expect, type Page } from "@playwright/test";

import {
  launchBrowser,
  stageMarker,
  type E2eConfig,
  type LiveFixture,
} from "../lib/harness";

async function signInWithPassword(
  page: Page,
  origin: string,
  f: LiveFixture,
): Promise<void> {
  await page.goto(`${origin}/app/account`, { waitUntil: "networkidle" });
  await page.locator("#email").waitFor({ state: "visible" });
  await page.locator("#email").fill(f.env.STRICKNANI_TEST_EMAIL);
  await page.locator("#password").fill(f.env.STRICKNANI_TEST_PASSWORD);
  await page.getByRole("button", { name: "Sign in", exact: true }).click();
  await page.getByRole("heading", { name: "Projects" }).waitFor({
    state: "visible",
  });
}

export async function runPasskeyJourney(
  f: LiveFixture,
  cfg: E2eConfig,
): Promise<void> {
  const stage = stageMarker(f.privateDir);
  // CDP is Chromium only.
  if (cfg.browser !== "chromium") return;
  const origin = f.origin.replace("//127.0.0.1:", "//localhost:");
  check(
    origin !== f.origin,
    "the fixture is not served from a loopback address",
  );
  const browser = await launchBrowser(cfg);
  try {
    const context = await browser.newContext({
      locale: "en-US",
      viewport: { width: 1280, height: 900 },
      serviceWorkers: "block",
    });
    try {
      const page = await context.newPage();
      stage.mark("virtual authenticator");
      const cdp = await context.newCDPSession(page);
      await cdp.send("WebAuthn.enable");
      await cdp.send("WebAuthn.addVirtualAuthenticator", {
        options: {
          protocol: "ctap2",
          transport: "internal",
          hasResidentKey: true,
          hasUserVerification: true,
          isUserVerified: true,
          automaticPresenceSimulation: true,
        },
      });

      stage.mark("sign in with the password");
      await signInWithPassword(page, origin, f);
      await page.goto(`${origin}/app/account`, { waitUntil: "networkidle" });

      stage.mark("add a passkey");
      const add = page.getByRole("button", { name: "Add a passkey" });
      await add.waitFor({ state: "visible" });
      await add.click();
      // A recent sign-in may be required first: confirm with the password.
      const reauth = page.locator("dialog[open] #reauth-password");
      const confirmNeeded = await reauth
        .waitFor({ state: "visible", timeout: 10_000 })
        .then(() => true)
        .catch(() => false);
      if (confirmNeeded) {
        await reauth.fill(f.env.STRICKNANI_TEST_PASSWORD);
        await page
          .locator("dialog[open]")
          .getByRole("button", { name: "Confirm", exact: true })
          .click();
      }
      await expect(
        page.getByText("Passkey added. You can rename it now."),
      ).toBeVisible();
      await expect(page.locator(".passkey-row")).toHaveCount(1);

      stage.mark("sign out, then sign in with the passkey");
      await page.getByRole("button", { name: "Sign out", exact: true }).click();
      await page.locator("#email").waitFor({ state: "visible" });
      // The form offers the passkey button and also a pending conditional (autofill) request.
      // The virtual authenticator answers the latter at once, so the sign-in may finish
      // before the button can be pressed. Either path ends in the app.
      const projects = page.getByRole("heading", { name: "Projects" });
      const signedInByAutofill = await projects
        .waitFor({ state: "visible", timeout: 10_000 })
        .then(() => true)
        .catch(() => false);
      if (!signedInByAutofill) {
        await page
          .getByRole("button", { name: "Sign in with a passkey" })
          .click();
        await projects.waitFor({ state: "visible" });
      }
      check(
        new URL(page.url()).pathname.startsWith("/app"),
        "passkey sign-in did not land in the app",
      );

      await cdp.send("WebAuthn.disable");
    } finally {
      await context.close();
    }
  } finally {
    await closeBrowser(browser);
  }
}
