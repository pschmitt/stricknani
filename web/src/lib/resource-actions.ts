/**
 * Actions the project and the yarn reader share, parameterised by kind, so both behave (and
 * word things) the same way: leaving after access was lost, leaving or receiving a transferred
 * resource, and the favourite toggle with its stale-result guards.
 */
import { goto } from "$app/navigation";
import { resolve } from "$app/paths";
import { ApiError } from "#lib/api.ts";
import { isAccessLost } from "#lib/access.ts";
import { publishFeedback } from "#lib/feedback.ts";
import { t, type Locale } from "#lib/i18n.svelte.ts";

export type ResourceKind = "project" | "yarn";

function listPath(kind: ResourceKind): string {
  return kind === "project" ? resolve("/projects") : resolve("/yarns");
}

/** The viewer lost access (the owner revoked it): say so and go back to the list. */
export async function leaveForLostAccess(
  kind: ResourceKind,
  userId: number | null,
  locale: Locale,
): Promise<void> {
  if (userId !== null)
    publishFeedback({
      ownerId: userId,
      kind: "error",
      message:
        kind === "project"
          ? t("You no longer have access to this project.", locale)
          : t("You no longer have access to this yarn.", locale),
    });
  await goto(listPath(kind));
}

/** The viewer left a shared resource on purpose. */
export async function leftResource(
  kind: ResourceKind,
  userId: number | null,
  locale: Locale,
): Promise<void> {
  if (userId !== null)
    publishFeedback({
      ownerId: userId,
      kind: "success",
      message:
        kind === "project"
          ? t("You left the project.", locale)
          : t("You left the yarn.", locale),
    });
  await goto(listPath(kind));
}

/** The owner handed the resource to somebody else; the previous owner stays an editor. */
export function transferredResource(
  kind: ResourceKind,
  userId: number | null,
  locale: Locale,
  newOwnerName: string,
): void {
  if (userId === null) return;
  publishFeedback({
    ownerId: userId,
    kind: "success",
    message: (kind === "project"
      ? t("{name} now owns this project. You are an editor.", locale)
      : t("{name} now owns this yarn. You are an editor.", locale)
    ).replace("{name}", newOwnerName),
  });
}

export interface FavoriteToggleOptions<Result> {
  locale: Locale;
  /** False once the viewer, the resource or a newer toggle replaced this one. */
  isCurrent: () => boolean;
  request: () => Promise<Result>;
  apply: (result: Result) => void;
  onAccessLost: () => void;
  setError: (message: string) => void;
  /** Shown for a 404 (the resource is gone); without it the server's message is used. */
  notFoundMessage?: string;
}

/**
 * Run a favourite toggle. Results and failures of a toggle that is no longer current are
 * dropped, so a slow response cannot touch another user's or another resource's page.
 */
export async function runFavoriteToggle<Result>(
  options: FavoriteToggleOptions<Result>,
): Promise<void> {
  try {
    const result = await options.request();
    if (options.isCurrent()) options.apply(result);
  } catch (error) {
    if (!options.isCurrent()) return;
    if (isAccessLost(error)) {
      options.onAccessLost();
      return;
    }
    options.setError(
      options.notFoundMessage &&
        error instanceof ApiError &&
        error.status === 404
        ? options.notFoundMessage
        : error instanceof Error
          ? error.message
          : t("The favorite could not be updated.", options.locale),
    );
  }
}
