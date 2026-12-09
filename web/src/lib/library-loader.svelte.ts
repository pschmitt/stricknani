/**
 * The data of a library list (projects, yarns), shared by both libraries.
 *
 * Two effects with different keys, so typing in the search box or picking a filter does not throw
 * the whole page away:
 * - `createLibraryLoader` refetches the page on every query change. While it loads, the previous
 *   items stay on screen (`refreshing`); they are dropped only when the signed-in user or the
 *   scope changes, because they would belong to somebody else's data.
 * - `createScopedOptions` loads a list of filter options (categories, owners, tags) once per
 *   user and scope, and keeps it across query changes.
 *
 * Both must be created during component initialisation (they register an effect).
 */
import { untrack } from "svelte";

export type LibraryStatus = "loading" | "ready" | "error";

export interface LibraryPageMeta {
  page: number;
  per_page: number;
  has_more: boolean;
}

export interface LibraryLoader<Item> {
  readonly items: Item[];
  readonly meta: LibraryPageMeta;
  /** `loading`: nothing to show yet. `ready`: items are shown, possibly while `refreshing`. */
  readonly status: LibraryStatus;
  readonly refreshing: boolean;
  readonly error: string;
  /** Bumped when the signed-in user or the scope changes: async work started before is stale. */
  readonly generation: number;
  reload(): void;
  /** Change items in place (a favourite toggled); ignored for work that became stale. */
  update(generation: number, change: (items: Item[]) => Item[]): boolean;
  setError(message: string): void;
}

export interface LibraryLoaderOptions<Item> {
  userId: () => number | null;
  scope: () => string;
  /** The query string without the leading `?`. */
  search: () => string;
  list: (
    search: string,
    signal: AbortSignal,
    scope: string,
  ) => Promise<{ data: Item[]; meta: LibraryPageMeta }>;
  signedOutMessage: () => string;
  failedMessage: () => string;
}

const EMPTY_META: LibraryPageMeta = { page: 1, per_page: 50, has_more: false };

export function createLibraryLoader<Item>(
  options: LibraryLoaderOptions<Item>,
): LibraryLoader<Item> {
  let items = $state<Item[]>([]);
  let meta = $state<LibraryPageMeta>(EMPTY_META);
  let status = $state<LibraryStatus>("loading");
  let refreshing = $state(false);
  let error = $state("");
  let generation = $state(0);
  let attempt = $state(0);
  let loadedFor: string | null = null;

  $effect(() => {
    const userId = options.userId();
    const scope = options.scope();
    const search = options.search();
    void attempt;
    const identity = `${userId ?? ""}:${scope}`;
    const controller = new AbortController();

    const wasReady = untrack(() => {
      if (identity !== loadedFor) {
        loadedFor = identity;
        generation += 1;
        items = [];
        meta = EMPTY_META;
        status = "loading";
      }
      error = "";
      if (userId === null) {
        status = "error";
        refreshing = false;
        error = options.signedOutMessage();
        return null;
      }
      if (status === "error") status = "loading";
      refreshing = status === "ready";
      return status === "ready";
    });
    if (wasReady === null) return () => controller.abort();
    untrack(() => options.list(search, controller.signal, scope))
      .then((result) => {
        if (controller.signal.aborted) return;
        items = result.data;
        meta = result.meta;
        status = "ready";
        refreshing = false;
      })
      .catch((caught: unknown) => {
        if (controller.signal.aborted) return;
        items = [];
        status = "error";
        refreshing = false;
        error =
          caught instanceof Error ? caught.message : options.failedMessage();
      });
    return () => controller.abort();
  });

  return {
    get items() {
      return items;
    },
    get meta() {
      return meta;
    },
    get status() {
      return status;
    },
    get refreshing() {
      return refreshing;
    },
    get error() {
      return error;
    },
    get generation() {
      return generation;
    },
    reload() {
      attempt += 1;
    },
    update(at, change) {
      if (at !== generation) return false;
      items = change(items);
      return true;
    },
    setError(message) {
      error = message;
    },
  };
}

export interface ScopedOptions<Value> {
  readonly value: Value;
}

/** Filter options that depend on the user and the scope only, not on the query. */
export function createScopedOptions<Value>(
  key: () => string | null,
  load: (signal: AbortSignal) => Promise<Value>,
  empty: Value,
): ScopedOptions<Value> {
  let value = $state<Value>(empty);

  $effect(() => {
    const current = key();
    value = empty;
    if (current === null) return;
    const controller = new AbortController();
    load(controller.signal)
      .then((result) => {
        if (!controller.signal.aborted) value = result;
      })
      .catch(() => {
        if (!controller.signal.aborted) value = empty;
      });
    return () => controller.abort();
  });

  return {
    get value() {
      return value;
    },
  };
}
