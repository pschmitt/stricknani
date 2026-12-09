import { untrack } from "svelte";
import {
  clearDraft,
  createDraftMirror,
  defaultDraftStore,
  findRestorableDraft,
  type DraftStore,
  type StoredDraft,
} from "./draft-persistence.ts";

export type DraftRestoreOptions<T> = {
  /** The storage key (user and resource), or null while signed out. */
  key: () => string | null;
  /** True once the editor shows its loaded (or blank) form. */
  ready: () => boolean;
  /** The current draft; read inside an effect, so edits are tracked. */
  draft: () => T;
  /** True while the form differs from what is saved. */
  isDirty: () => boolean;
  /** The resource version the draft started from. */
  base: () => string | null;
  /** The storable form of a draft (drop ephemeral keys). */
  serialize?: (draft: T) => unknown;
  /** Accepts a stored value as a draft, or null when it does not fit. */
  validate: (value: unknown) => T | null;
  store?: DraftStore | null;
};

/**
 * Keeps a debounced sessionStorage copy of a dirty editor draft and offers to
 * restore it after a reload. The offer waits for the person's answer: nothing
 * is written or cleared while it is open.
 */
export function useDraftRestore<T>(options: DraftRestoreOptions<T>) {
  const store =
    options.store === undefined ? defaultDraftStore() : options.store;
  const serialize = options.serialize ?? ((draft: T): unknown => draft);
  let offer = $state<StoredDraft<T> | null>(null);

  $effect(() => {
    const key = options.key();
    if (!options.ready() || key === null) {
      offer = null;
      return;
    }
    offer = untrack(() =>
      findRestorableDraft(
        store,
        key,
        options.validate,
        serialize(options.draft()),
      ),
    );
  });

  $effect(() => {
    const key = options.key();
    if (!options.ready() || key === null || offer !== null) return;
    const dirty = options.isDirty();
    const draft = serialize(options.draft());
    const mirror = createDraftMirror<unknown>({
      store,
      key,
      base: options.base,
    });
    if (dirty) mirror.schedule(draft);
    else mirror.clear();
    const hide = (): void => mirror.flush();
    window.addEventListener("pagehide", hide);
    return () => {
      window.removeEventListener("pagehide", hide);
      mirror.cancel();
    };
  });

  return {
    /** The draft waiting for an answer, if any. */
    get offer(): StoredDraft<T> | null {
      return offer;
    },
    /** Take the stored draft; the caller applies it to the form. */
    restore(): T | null {
      const restored = offer?.draft ?? null;
      offer = null;
      return restored;
    },
    /** Forget the stored draft. */
    discard(): void {
      const key = options.key();
      if (key !== null) clearDraft(store, key);
      offer = null;
    },
    /** Drop the stored draft without touching an open offer's state. */
    clear(): void {
      const key = options.key();
      if (key !== null) clearDraft(store, key);
    },
  };
}
