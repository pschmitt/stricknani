import { test } from "@playwright/test";

import { runLayoutEdgeJourney } from "./journeys/layout-edge";
import { e2eConfig, withLiveFixture } from "./lib/harness";

test("page left edge journey", async () => {
  const cfg = e2eConfig();
  await withLiveFixture("layout-edge", {}, (f) => runLayoutEdgeJourney(f, cfg));
});
