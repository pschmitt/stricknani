import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import {
  clearDraft,
  createDraftMirror,
  draftKey,
  findRestorableDraft,
  readDraft,
  stripSecrets,
  writeDraft,
  type DraftStore,
} from "./draft-persistence.ts";

function memoryStore(): DraftStore & { data: Map<string, string> } {
  const data = new Map<string, string>();
  return {
    data,
    getItem: (key) => data.get(key) ?? null,
    setItem: (key, value) => void data.set(key, value),
    removeItem: (key) => void data.delete(key),
  };
}

const accept = (value: unknown) =>
  typeof value === "object" && value !== null && "name" in value
    ? (value as { name: string })
    : null;

describe("draft persistence", () => {
  it("keys drafts by kind, user and resource", () => {
    expect(draftKey("project", 7, null)).toBe("stricknani:draft:project:7:new");
    expect(draftKey("yarn", 7, 12)).toBe("stricknani:draft:yarn:7:12");
    expect(draftKey("yarn", 8, 12)).not.toBe(draftKey("yarn", 7, 12));
  });

  it("round-trips a draft with its base version", () => {
    const store = memoryStore();
    writeDraft(store, "k", { name: "Sock" }, "2026-01-01", () => 42);
    expect(readDraft(store, "k", accept)).toEqual({
      v: 1,
      savedAt: 42,
      base: "2026-01-01",
      draft: { name: "Sock" },
    });
  });

  it("never stores secret-looking fields", () => {
    const store = memoryStore();
    writeDraft(
      store,
      "k",
      { name: "x", password: "hunter2", nested: { api_token: "t", ok: 1 } },
      null,
    );
    const raw = store.data.get("k") ?? "";
    expect(raw).not.toContain("hunter2");
    expect(raw).not.toContain("api_token");
    expect(raw).toContain('"ok":1');
    expect(stripSecrets([{ csrf_token: "a", name: "n" }])).toEqual([
      { name: "n" },
    ]);
  });

  it("drops corrupt or invalid entries", () => {
    const store = memoryStore();
    store.data.set("a", "{not json");
    store.data.set("b", JSON.stringify({ v: 1, draft: 3 }));
    store.data.set("c", JSON.stringify({ v: 2, draft: { name: "x" } }));
    expect(readDraft(store, "a", accept)).toBeNull();
    expect(readDraft(store, "b", accept)).toBeNull();
    expect(readDraft(store, "c", accept)).toBeNull();
    expect(store.data.has("b")).toBe(false);
    expect(store.data.has("c")).toBe(false);
  });

  it("survives missing or throwing storage", () => {
    expect(() => writeDraft(null, "k", {}, null)).not.toThrow();
    expect(readDraft(null, "k", accept)).toBeNull();
    const broken: DraftStore = {
      getItem: () => {
        throw new Error("blocked");
      },
      setItem: () => {
        throw new Error("full");
      },
      removeItem: () => {
        throw new Error("blocked");
      },
    };
    expect(() => writeDraft(broken, "k", {}, null)).not.toThrow();
    expect(readDraft(broken, "k", accept)).toBeNull();
    expect(() => clearDraft(broken, "k")).not.toThrow();
  });
});

describe("draft mirror", () => {
  beforeEach(() => vi.useFakeTimers());
  afterEach(() => vi.useRealTimers());

  it("debounces writes to the latest draft", () => {
    const store = memoryStore();
    const mirror = createDraftMirror<{ name: string }>({
      store,
      key: "k",
      base: () => "v1",
      delayMs: 500,
    });
    mirror.schedule({ name: "a" });
    vi.advanceTimersByTime(300);
    mirror.schedule({ name: "ab" });
    vi.advanceTimersByTime(300);
    expect(store.data.has("k")).toBe(false);
    vi.advanceTimersByTime(250);
    expect(readDraft(store, "k", accept)?.draft).toEqual({ name: "ab" });
  });

  it("clear drops a pending write and the stored draft", () => {
    const store = memoryStore();
    const mirror = createDraftMirror<{ name: string }>({
      store,
      key: "k",
      base: () => null,
    });
    writeDraft(store, "k", { name: "old" }, null);
    mirror.schedule({ name: "new" });
    mirror.clear();
    vi.advanceTimersByTime(2000);
    expect(store.data.has("k")).toBe(false);
  });

  it("flush writes a waiting draft at once", () => {
    const store = memoryStore();
    const mirror = createDraftMirror<{ name: string }>({
      store,
      key: "k",
      base: () => null,
    });
    mirror.schedule({ name: "typed" });
    mirror.flush();
    expect(readDraft(store, "k", accept)?.draft).toEqual({ name: "typed" });
    mirror.flush();
    vi.advanceTimersByTime(2000);
    expect(readDraft(store, "k", accept)?.draft).toEqual({ name: "typed" });
  });
});

describe("restorable draft", () => {
  it("offers a stored draft that differs from the loaded form", () => {
    const store = memoryStore();
    writeDraft(store, "k", { name: "typed" }, null);
    const found = findRestorableDraft(store, "k", accept, { name: "saved" });
    expect(found?.draft).toEqual({ name: "typed" });
    expect(store.data.has("k")).toBe(true);
  });

  it("drops a stored draft equal to the loaded form", () => {
    const store = memoryStore();
    writeDraft(store, "k", { name: "same" }, null);
    expect(
      findRestorableDraft(store, "k", accept, { name: "same" }),
    ).toBeNull();
    expect(store.data.has("k")).toBe(false);
  });

  it("offers nothing when no draft is stored", () => {
    expect(
      findRestorableDraft(memoryStore(), "k", accept, { name: "x" }),
    ).toBeNull();
  });
});
