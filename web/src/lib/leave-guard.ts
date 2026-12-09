export type NavigationLike = {
  cancel: () => void;
  willUnload: boolean;
  type: string;
  to: { url: URL } | null;
  delta?: number;
};

export type LeaveGuardOptions = {
  /** True while the form holds changes that would be lost. */
  isDirty: () => boolean;
  /** The text asked before leaving. */
  message: () => string;
  /** Opens the in-app confirmation; resolves true to leave. */
  ask: (message: string) => Promise<boolean>;
  /** Called when the person confirms leaving (drop any stored draft). */
  onLeave?: () => void;
  /** Replays a cancelled navigation. */
  navigate: (url: URL) => unknown;
  /** Replays a cancelled history traversal (Back / Forward). */
  traverse: (delta: number) => unknown;
};

/**
 * The `beforeNavigate` handler behind `useLeaveGuard`. A navigation away from
 * a dirty form is cancelled synchronously (SvelteKit requires that), the
 * in-app confirmation opens, and a confirmed leave replays the navigation
 * once with the guard bypassed. Hard unloads (`willUnload`) are left to the
 * native `beforeunload` prompt, which browsers require.
 */
export function createLeaveGuard(options: LeaveGuardOptions) {
  let bypass = false;

  return function onBeforeNavigate(navigation: NavigationLike): void {
    if (bypass) {
      bypass = false;
      return;
    }
    if (navigation.willUnload || !options.isDirty()) return;
    const url = navigation.to?.url;
    if (!url) return;
    navigation.cancel();
    const delta =
      navigation.type === "popstate" && navigation.delta
        ? navigation.delta
        : undefined;
    void options.ask(options.message()).then((leave) => {
      if (!leave) return;
      bypass = true;
      options.onLeave?.();
      if (delta !== undefined) void options.traverse(delta);
      else void options.navigate(url);
    });
  };
}
