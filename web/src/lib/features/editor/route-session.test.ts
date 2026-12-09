import { describe, expect, it } from "vitest";
import { RouteSession } from "./route-session.ts";

describe("RouteSession", () => {
  it("accepts results only for the same resource, user and generation", () => {
    const state = {
      resourceId: 5 as number | null,
      userId: 1 as number | null,
    };
    const session = new RouteSession(() => state);
    const generation = session.begin();
    expect(session.isCurrent(5, 1, generation)).toBe(true);
    expect(session.isCurrent(6, 1, generation)).toBe(false);
    expect(session.isCurrent(5, 2, generation)).toBe(false);
    state.resourceId = 6;
    expect(session.isCurrent(5, 1, generation)).toBe(false);
  });

  it("invalidates a generation when a newer one begins", () => {
    const session = new RouteSession(() => ({ resourceId: 1, userId: 1 }));
    const first = session.begin();
    const second = session.begin();
    expect(session.isCurrent(1, 1, first)).toBe(false);
    expect(session.isCurrent(1, 1, second)).toBe(true);
  });

  it("retires a generation on teardown, but not a replaced one", () => {
    const session = new RouteSession(() => ({ resourceId: 1, userId: 1 }));
    const first = session.begin();
    session.end(first);
    expect(session.isCurrent(1, 1, first)).toBe(false);
    const second = session.begin();
    session.end(first);
    expect(session.isCurrent(1, 1, second)).toBe(true);
  });
});
