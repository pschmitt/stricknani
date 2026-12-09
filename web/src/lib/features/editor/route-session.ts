import { tick } from "svelte";

/**
 * Guards asynchronous editor work against route and account changes: every
 * (re)load of the editor starts a new generation, and a result is applied
 * only while the resource, the user and the generation are still the ones the
 * request started with. Dynamic routes reuse the same component, so this is
 * what stops a slow response from landing in another resource's form.
 */
export class RouteSession {
  generation = 0;

  constructor(
    private readonly current: () => {
      resourceId: number | null;
      userId: number | null;
    },
  ) {}

  /** Start a new generation (a route change or a reload). */
  begin(): number {
    return ++this.generation;
  }

  /** Retire a generation when its effect is torn down. */
  end(generation: number): void {
    if (this.generation === generation) this.generation += 1;
  }

  isCurrent(
    resourceId: number | null,
    ownerId: number,
    generation: number,
  ): boolean {
    const now = this.current();
    return (
      now.resourceId === resourceId &&
      now.userId === ownerId &&
      this.generation === generation
    );
  }
}

type Focusable = HTMLInputElement | HTMLTextAreaElement | HTMLSelectElement;

/** Focus the first field marked invalid once the DOM shows the errors. */
export async function focusFirstValidationError(
  form: () => HTMLFormElement | undefined,
  stillCurrent: () => boolean,
): Promise<void> {
  await tick();
  if (!stillCurrent()) return;
  const target = form()?.querySelector<Focusable>('[aria-invalid="true"]');
  if (target?.isConnected) target.focus();
}
