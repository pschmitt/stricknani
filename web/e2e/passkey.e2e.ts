import { test } from "@playwright/test";

import { runPasskeyJourney } from "./journeys/passkey";
import { e2eConfig, withLiveFixture } from "./lib/harness";

test("passkey browser journey", async () => {
  const cfg = e2eConfig();
  await withLiveFixture("passkey", {}, (f) => runPasskeyJourney(f, cfg));
});
