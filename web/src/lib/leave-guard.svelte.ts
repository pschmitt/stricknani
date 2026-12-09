import { beforeNavigate, goto } from "$app/navigation";
import { createLeaveGuard, type LeaveGuardOptions } from "#lib/leave-guard.ts";

/**
 * Guard in-app navigation away from a dirty form with the in-app
 * ConfirmPrompt instead of `window.confirm`. Keep the native `beforeunload`
 * prompt (see `useUnloadWarning`) for hard unloads.
 */
export function useLeaveGuard(
  options: Omit<LeaveGuardOptions, "navigate" | "traverse">,
): void {
  beforeNavigate(
    createLeaveGuard({
      ...options,
      navigate: (url) => goto(url),
      traverse: (delta) => history.go(delta),
    }),
  );
}

/** The native prompt browsers require for a reload, tab close or address-bar leave. */
export function useUnloadWarning(isDirty: () => boolean): void {
  $effect(() => {
    if (!isDirty() || typeof window === "undefined") return;
    const warn = (event: BeforeUnloadEvent) => {
      event.preventDefault();
      event.returnValue = "";
    };
    window.addEventListener("beforeunload", warn);
    return () => window.removeEventListener("beforeunload", warn);
  });
}
