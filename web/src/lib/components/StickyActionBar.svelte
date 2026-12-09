<script lang="ts">
  import type { Snippet } from "svelte";

  let {
    save,
    cancel,
    status,
  }: {
    save: Snippet;
    cancel: Snippet;
    status?: Snippet;
  } = $props();
</script>

<div class="sticky-action-bar">
  {#if status}
    <div class="sticky-action-bar__status">{@render status()}</div>
  {/if}
  <div class="sticky-action-bar__actions">
    {@render save()}
    {@render cancel()}
  </div>
</div>

<style>
  .sticky-action-bar {
    position: sticky;
    z-index: 4;
    bottom: 0;
    display: flex;
    min-width: 0;
    max-width: 100%;
    align-items: center;
    justify-content: space-between;
    flex-wrap: wrap;
    gap: 0.7rem 1rem;
    box-sizing: border-box;
    border-top: 1px solid var(--line);
    padding: 0.75rem max(1rem, env(safe-area-inset-right)) 0.75rem
      max(1rem, env(safe-area-inset-left));
    background: var(--surface);
  }

  .sticky-action-bar__status {
    min-width: 0;
    color: var(--ink-muted);
  }

  .sticky-action-bar__actions {
    display: flex;
    min-width: 0;
    max-width: 100%;
    align-items: center;
    justify-content: flex-end;
    flex-wrap: wrap;
    gap: 0.6rem;
  }

  .sticky-action-bar__actions :global(*) {
    max-width: 100%;
  }

  /* A disabled Save keeps readable text: muted ink on a quiet surface, not a
     faded accent. */
  .sticky-action-bar :global(.ui-button--primary:disabled) {
    border-color: var(--line);
    color: var(--ink-muted);
    background: var(--surface-raised);
    opacity: 1;
  }

  /* Phone: one compact row (status, Save, Cancel) so the form keeps its height
     above the bottom navigation. */
  @media (max-width: 760px) {
    .sticky-action-bar__status {
      display: -webkit-box;
      flex: 1 1 0;
      overflow: hidden;
      font-size: 0.82rem;
      line-height: 1.25;
      -webkit-box-orient: vertical;
      -webkit-line-clamp: 2;
      line-clamp: 2;
    }

    .sticky-action-bar__actions {
      flex: 0 0 auto;
      flex-wrap: nowrap;
      gap: 0.5rem;
    }

    .sticky-action-bar__actions :global(.ui-button) {
      padding-inline: 0.85rem;
    }

    .sticky-action-bar {
      flex-wrap: nowrap;
      gap: 0.5rem 0.75rem;
      bottom: calc(
        var(--app-mobile-nav-height, 57px) +
          var(
            --app-mobile-nav-bottom-inset,
            max(4px, env(safe-area-inset-bottom, 0px))
          )
      );
      padding-top: 0.5rem;
      padding-bottom: 0.5rem;
    }
  }
</style>
