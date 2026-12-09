import { describe, expect, it, vi } from "vitest";
import { createLeaveGuard, type NavigationLike } from "./leave-guard.ts";

function setup(dirty: boolean, answer: boolean) {
  const onLeave = vi.fn();
  const ask = vi.fn(() => Promise.resolve(answer));
  const navigate = vi.fn();
  const traverse = vi.fn();
  const guard = createLeaveGuard({
    isDirty: () => dirty,
    message: () => "Leave?",
    ask,
    onLeave,
    navigate,
    traverse,
  });
  const nav = (overrides: Partial<NavigationLike> = {}): NavigationLike => ({
    cancel: vi.fn(),
    willUnload: false,
    type: "link",
    to: { url: new URL("https://example.test/app/projects") },
    ...overrides,
  });
  return { guard, ask, navigate, traverse, nav, onLeave };
}

const flush = () => new Promise((resolve) => setTimeout(resolve, 0));

describe("leave guard", () => {
  it("lets a clean form navigate", () => {
    const { guard, ask, nav } = setup(false, true);
    const navigation = nav();
    guard(navigation);
    expect(navigation.cancel).not.toHaveBeenCalled();
    expect(ask).not.toHaveBeenCalled();
  });

  it("cancels synchronously, asks, and replays once on confirm", async () => {
    const { guard, ask, navigate, onLeave, nav } = setup(true, true);
    const navigation = nav();
    guard(navigation);
    expect(navigation.cancel).toHaveBeenCalledTimes(1);
    expect(ask).toHaveBeenCalledWith("Leave?");
    await flush();
    expect(navigate).toHaveBeenCalledWith(navigation.to?.url);
    expect(onLeave).toHaveBeenCalledTimes(1);
    const replay = nav();
    guard(replay);
    expect(replay.cancel).not.toHaveBeenCalled();
    const next = nav();
    guard(next);
    expect(next.cancel).toHaveBeenCalledTimes(1);
  });

  it("stays on the form when the person keeps editing", async () => {
    const { guard, navigate, onLeave, nav } = setup(true, false);
    guard(nav());
    await flush();
    expect(navigate).not.toHaveBeenCalled();
    expect(onLeave).not.toHaveBeenCalled();
  });

  it("replays Back as a history traversal", async () => {
    const { guard, navigate, traverse, nav } = setup(true, true);
    guard(nav({ type: "popstate", delta: -1 }));
    await flush();
    expect(traverse).toHaveBeenCalledWith(-1);
    expect(navigate).not.toHaveBeenCalled();
  });

  it("leaves hard unloads to the native prompt", () => {
    const { guard, ask, nav } = setup(true, true);
    const navigation = nav({ willUnload: true });
    guard(navigation);
    expect(navigation.cancel).not.toHaveBeenCalled();
    expect(ask).not.toHaveBeenCalled();
  });
});
