import { test } from "@playwright/test";

import { runImpersonationJourney } from "./journeys/impersonation";
import { e2eConfig, withLiveFixture } from "./lib/harness";

test("admin impersonation browser journey", async () => {
  const cfg = e2eConfig();
  await withLiveFixture("impersonation", {}, (f) =>
    runImpersonationJourney(f, cfg),
  );
});
