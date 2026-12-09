<script lang="ts">
  import Button from "#lib/components/Button.svelte";
  import ConfirmDialog from "#lib/components/ConfirmDialog.svelte";
  import { t } from "#lib/i18n.svelte.ts";
  import { session } from "#lib/session.svelte.ts";

  let {
    titleId,
    busy = false,
    error = "",
    canConfirm = true,
    onconfirm,
    oncancel,
  }: {
    titleId: string;
    busy?: boolean;
    error?: string;
    canConfirm?: boolean;
    /** Replace the form with the latest saved version. */
    onconfirm: () => void;
    /** The dialog was dismissed with Cancel. */
    oncancel?: () => void;
  } = $props();

  const locale = $derived(session.data?.locale ?? "en");
  let dialog = $state<ReturnType<typeof ConfirmDialog>>();

  export function showModal(): void {
    dialog?.showModal();
  }

  export function close(): void {
    dialog?.close();
  }
</script>

<ConfirmDialog
  bind:this={dialog}
  {titleId}
  title={t("Replace your unsaved edits with the latest saved version?", locale)}
  {busy}
>
  {#snippet children()}
    {#if error}<p class="conflict-dialog-error" role="alert">{error}</p>{/if}
  {/snippet}
  {#snippet actions()}
    <Button
      type="button"
      variant="secondary"
      icon="cancel"
      disabled={busy}
      onclick={() => {
        oncancel?.();
        dialog?.close();
      }}
    >
      {t("Cancel", locale)}
    </Button>
    <Button
      type="button"
      variant="primary"
      icon="refresh"
      disabled={busy || !canConfirm}
      onclick={onconfirm}
    >
      {t("Load latest values", locale)}
    </Button>
  {/snippet}
</ConfirmDialog>

<style>
  .conflict-dialog-error {
    margin: 0;
    color: var(--danger);
  }
</style>
