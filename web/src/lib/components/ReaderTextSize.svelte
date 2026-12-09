<script lang="ts">
  // The "Text size" block at the top of a reader's ⋮ menu (project and yarn): A−, the current
  // size, A+ and a reset link. The segment styles come from ActionOverflow.
  import { t } from "#lib/i18n.svelte.ts";
  import { textSize } from "#lib/text-size.svelte.ts";

  let { locale }: { locale: "en" | "de" } = $props();
  const labelId = $props.id();
</script>

<div class="action-overflow__section">
  <p class="action-overflow__heading" id={labelId}>
    {t("Text size", locale)}
  </p>
  <div
    class="action-overflow__segmented text-size-controls"
    role="group"
    aria-labelledby={labelId}
  >
    <button
      class="action-overflow__segment"
      type="button"
      aria-label={t("Decrease text size", locale)}
      disabled={textSize.isMin}
      onclick={() => textSize.down()}
    >
      A−
    </button>
    <span class="action-overflow__segment action-overflow__value">
      {textSize.label}
    </span>
    <button
      class="action-overflow__segment"
      type="button"
      aria-label={t("Increase text size", locale)}
      disabled={textSize.isMax}
      onclick={() => textSize.up()}
    >
      A+
    </button>
  </div>
  {#if !textSize.isDefault}
    <button
      class="text-size-reset"
      type="button"
      onclick={() => textSize.reset()}
    >
      {t("Reset text size", locale)}
    </button>
  {/if}
</div>

<style>
  .text-size-reset {
    justify-self: start;
    min-height: var(--tap-min, 44px);
    padding: 0 0.4rem;
    border: 0;
    border-radius: var(--radius-xs);
    color: var(--link, var(--accent-strong));
    background: transparent;
    font: inherit;
    font-size: 0.85rem;
    font-weight: 700;
    text-decoration: underline;
    cursor: pointer;
  }

  .text-size-reset:focus-visible {
    outline: 2px solid var(--focus);
  }
</style>
