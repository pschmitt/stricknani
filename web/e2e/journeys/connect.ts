// An AI assistant signs in with OAuth: register, sign in on the connect page,
// allow, exchange the code, use the tools, and find the app under Account.
import { createHash, randomBytes } from "node:crypto";
import { createServer } from "node:http";
import { join } from "node:path";

import { check, closeBrowser } from "../lib/common";
import {
  launchBrowser,
  stageMarker,
  type E2eConfig,
  type LiveFixture,
} from "../lib/harness";

/** The assistant's side: a local address that waits for the browser. */
async function callbackServer(): Promise<{
  uri: string;
  answers: URLSearchParams[];
  close(): void;
}> {
  const answers: URLSearchParams[] = [];
  const server = createServer((request, response) => {
    const url = new URL(request.url ?? "/", "http://127.0.0.1");
    if (url.pathname === "/callback") answers.push(url.searchParams);
    response.setHeader("content-type", "text/html");
    response.end("<h1>Back in the app</h1>");
  });
  await new Promise<void>((done) => server.listen(0, "127.0.0.1", done));
  const address = server.address();
  const port = typeof address === "object" && address ? address.port : 0;
  return {
    uri: `http://127.0.0.1:${port}/callback`,
    answers,
    close: () => server.close(),
  };
}

export async function runConnectJourney(
  f: LiveFixture,
  cfg: E2eConfig,
): Promise<void> {
  const stage = stageMarker(f.privateDir);
  const callback = await callbackServer();
  const browser = await launchBrowser(cfg);
  try {
    stage.mark("register");
    const registration = await fetch(`${f.origin}/oauth/register`, {
      method: "POST",
      headers: { "content-type": "application/json" },
      body: JSON.stringify({
        client_name: "Knit Bot",
        redirect_uris: ["http://127.0.0.1/callback"],
      }),
    });
    const { client_id: clientId } = (await registration.json()) as {
      client_id: string;
    };
    const verifier = randomBytes(32).toString("base64url");
    const connectUrl = `${f.origin}/app/connect?${new URLSearchParams({
      response_type: "code",
      client_id: clientId,
      redirect_uri: callback.uri,
      code_challenge: createHash("sha256").update(verifier).digest("base64url"),
      code_challenge_method: "S256",
      state: "journey",
      resource: `${f.origin}/mcp`,
    })}`;

    const context = await browser.newContext({
      locale: "en-US",
      viewport: { width: 390, height: 844 },
      serviceWorkers: "block",
    });
    const page = await context.newPage();

    stage.mark("sign in on the connect page");
    await page.goto(connectUrl, { waitUntil: "networkidle" });
    await page.getByText("An app wants to connect to Stricknani.").waitFor();
    await page.locator("#email").fill(f.env.STRICKNANI_TEST_EMAIL);
    await page.locator("#password").fill(f.env.STRICKNANI_TEST_PASSWORD);
    await page.getByRole("button", { name: "Sign in", exact: true }).click();

    stage.mark("refuse");
    const title = page.getByRole("heading", { name: "Connect Knit Bot?" });
    await title.waitFor();
    check(page.url() === connectUrl, "signing in lost the connection request");
    await page.getByText("An app on this computer (127.0.0.1)").waitFor();
    await page.screenshot({
      path: join(f.screenshotDir, "connect-phone.png"),
      fullPage: true,
    });
    await page.getByRole("button", { name: "Cancel" }).click();
    await page.getByRole("heading", { name: "Back in the app" }).waitFor();
    check(
      callback.answers[0]?.get("error") === "access_denied",
      "cancelling did not refuse the request",
    );

    stage.mark("allow");
    await page.setViewportSize({ width: 1280, height: 900 });
    await page.goto(connectUrl, { waitUntil: "networkidle" });
    await title.waitFor();
    await page.screenshot({
      path: join(f.screenshotDir, "connect-desktop.png"),
    });
    await page.getByRole("button", { name: "Allow" }).click();
    await page.getByRole("heading", { name: "Back in the app" }).waitFor();
    const answer = callback.answers[1];
    check(answer?.get("state") === "journey", "the state did not come back");
    check(answer?.get("iss") === f.origin, "the issuer is not this server");

    stage.mark("use the tools");
    const exchange = await fetch(`${f.origin}/oauth/token`, {
      method: "POST",
      body: new URLSearchParams({
        grant_type: "authorization_code",
        client_id: clientId,
        code: answer?.get("code") ?? "",
        code_verifier: verifier,
        redirect_uri: callback.uri,
      }),
    });
    const { access_token: accessToken } = (await exchange.json()) as {
      access_token: string;
    };
    const call = await fetch(`${f.origin}/mcp`, {
      method: "POST",
      headers: {
        authorization: `Bearer ${accessToken}`,
        "content-type": "application/json",
      },
      body: JSON.stringify({
        jsonrpc: "2.0",
        id: 1,
        method: "tools/call",
        params: { name: "list_projects", arguments: {} },
      }),
    });
    const reply = (await call.json()) as { result?: { isError?: boolean } };
    check(reply.result?.isError === false, "the tool call did not work");

    stage.mark("listed under Account");
    await page.goto(`${f.origin}/app/account`, { waitUntil: "networkidle" });
    await page.getByText("Knit Bot (MCP)").first().waitFor();

    stage.mark("a broken request is explained");
    await page.goto(`${f.origin}/app/connect?client_id=nobody`, {
      waitUntil: "networkidle",
    });
    await page
      .getByRole("heading", { name: "This app cannot be connected" })
      .waitFor();
  } catch (error) {
    throw new Error(`connect journey failed at: ${stage.current()}`, {
      cause: error,
    });
  } finally {
    callback.close();
    await closeBrowser(browser);
  }
}
