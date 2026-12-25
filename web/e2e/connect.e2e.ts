import { test } from "@playwright/test";

import { runConnectJourney } from "./journeys/connect";
import { e2eConfig, withLiveFixture } from "./lib/harness";

test("connect an AI assistant with OAuth", async () => {
  const cfg = e2eConfig();
  await withLiveFixture("connect", {}, (f) => runConnectJourney(f, cfg));
});
