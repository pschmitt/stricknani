/**
 * A debounced sessionStorage mirror of an editor draft, so a reload, a crash
 * or an accidental tab close does not lose typed text. Drafts live only in
 * this tab's session (never localStorage), are keyed by user and resource, and
 * never contain credentials: secret-looking keys are stripped before writing.
 */

export type DraftStore = Pick<Storage, "getItem" | "setItem" | "removeItem">;

export type DraftKind = "project" | "yarn";

export interface StoredDraft<T> {
  v: 1;
  savedAt: number;
  /** The resource version (updated_at) the draft started from, when known. */
  base: string | null;
  draft: T;
}

const SECRET_KEY = /pass(word|phrase)|token|secret|csrf|authorization|cookie/i;

export function draftKey(
  kind: DraftKind,
  userId: number,
  resourceId: number | null,
): string {
  return `stricknani:draft:${kind}:${userId}:${resourceId ?? "new"}`;
}

/** Drops secret-looking keys at any depth; the input is not changed. */
export function stripSecrets<T>(value: T): T {
  if (Array.isArray(value)) return value.map((item) => stripSecrets(item)) as T;
  if (typeof value === "object" && value !== null) {
    return Object.fromEntries(
      Object.entries(value as Record<string, unknown>)
        .filter(([key]) => !SECRET_KEY.test(key))
        .map(([key, item]) => [key, stripSecrets(item)]),
    ) as T;
  }
  return value;
}

export function defaultDraftStore(): DraftStore | null {
  try {
    return typeof sessionStorage === "undefined" ? null : sessionStorage;
  } catch {
    return null;
  }
}

export function writeDraft<T>(
  store: DraftStore | null,
  key: string,
  draft: T,
  base: string | null,
  now: () => number = Date.now,
): void {
  if (!store) return;
  const entry: StoredDraft<T> = {
    v: 1,
    savedAt: now(),
    base,
    draft: stripSecrets(draft),
  };
  try {
    store.setItem(key, JSON.stringify(entry));
  } catch {
    // Storage is full or blocked: the draft simply stays in memory.
  }
}

/** The stored draft, or null when none exists or `validate` rejects it. */
export function readDraft<T>(
  store: DraftStore | null,
  key: string,
  validate: (value: unknown) => T | null,
): StoredDraft<T> | null {
  if (!store) return null;
  try {
    const raw = store.getItem(key);
    if (raw === null) return null;
    const parsed: unknown = JSON.parse(raw);
    if (
      typeof parsed !== "object" ||
      parsed === null ||
      (parsed as { v?: unknown }).v !== 1
    ) {
      store.removeItem(key);
      return null;
    }
    const entry = parsed as StoredDraft<unknown>;
    const draft = validate(entry.draft);
    if (draft === null) {
      store.removeItem(key);
      return null;
    }
    return {
      v: 1,
      savedAt: typeof entry.savedAt === "number" ? entry.savedAt : 0,
      base: typeof entry.base === "string" ? entry.base : null,
      draft,
    };
  } catch {
    return null;
  }
}

export function clearDraft(store: DraftStore | null, key: string): void {
  try {
    store?.removeItem(key);
  } catch {
    // Nothing to clear.
  }
}

/**
 * The stored draft worth offering: one that differs from the form as loaded.
 * A stored draft equal to the loaded form is stale and is removed.
 */
export function findRestorableDraft<T>(
  store: DraftStore | null,
  key: string,
  validate: (value: unknown) => T | null,
  current: unknown,
): StoredDraft<T> | null {
  const stored = readDraft(store, key, validate);
  if (!stored) return null;
  if (JSON.stringify(stored.draft) === JSON.stringify(current)) {
    clearDraft(store, key);
    return null;
  }
  return stored;
}

/** Debounces writes of one key; `clear` also drops a pending write. */
export function createDraftMirror<T>(options: {
  store: DraftStore | null;
  key: string;
  base: () => string | null;
  delayMs?: number;
}) {
  const delay = options.delayMs ?? 500;
  let timer: ReturnType<typeof setTimeout> | null = null;
  let pending: { snapshot: T } | null = null;

  const cancel = (): void => {
    if (timer !== null) clearTimeout(timer);
    timer = null;
    pending = null;
  };

  const flush = (): void => {
    const waiting = pending;
    if (timer !== null) clearTimeout(timer);
    timer = null;
    pending = null;
    if (waiting)
      writeDraft(options.store, options.key, waiting.snapshot, options.base());
  };

  return {
    schedule(draft: T): void {
      if (timer !== null) clearTimeout(timer);
      // Reactive proxies are not structured-cloneable; JSON is enough here.
      pending = { snapshot: JSON.parse(JSON.stringify(draft)) as T };
      timer = setTimeout(flush, delay);
    },
    /** Write a waiting draft now (the page is being hidden). */
    flush,
    cancel,
    clear(): void {
      cancel();
      clearDraft(options.store, options.key);
    },
  };
}
