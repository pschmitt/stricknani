<script lang="ts">
  import Button from "#lib/components/Button.svelte";
  import { t } from "#lib/i18n.svelte.ts";
  import { session } from "#lib/session.svelte.ts";

  let {
    onrestore,
    ondiscard,
    disabled = false,
  }: {
    onrestore: () => void;
    ondiscard: () => void;
    disabled?: boolean;
  } = $props();

  const locale = $derived(session.data?.locale ?? "en");
</script>

<section
  class="draft-restore"
  aria-label={t("Unsaved changes", locale)}
  data-testid="draft-restore"
>
  <p class="draft-restore__text">
    {t("Restore your unsaved changes?", locale)}
  </p>
  <div class="draft-restore__actions">
    <Button
      type="button"
      variant="primary"
      size="sm"
      {disabled}
      onclick={onrestore}
    >
      {t("Restore", locale)}
    </Button>
    <Button
      type="button"
      variant="secondary"
      size="sm"
      {disabled}
      onclick={ondiscard}
    >
      {t("Discard", locale)}
    </Button>
  </div>
</section>

<style>
  .draft-restore {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    justify-content: space-between;
    gap: 0.6rem 1rem;
    padding: 0.7rem 1rem;
    border: 1px solid var(--line);
    border-radius: var(--radius-sm);
    background: var(--surface-raised);
    color: var(--ink);
  }

  .draft-restore__text {
    margin: 0;
    font-weight: 600;
  }

  .draft-restore__actions {
    display: flex;
    gap: 0.5rem;
  }
</style>
