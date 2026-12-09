<script lang="ts" module>
  export type PromptOptions = {
    title?: string;
    confirmLabel?: string;
    cancelLabel?: string;
  };
</script>

<script lang="ts">
  import SharedButton from "#lib/components/Button.svelte";
  import ConfirmDialog from "#lib/components/ConfirmDialog.svelte";
  import { t } from "#lib/i18n.svelte.ts";
  import { session } from "#lib/session.svelte.ts";

  let {
    titleId = "confirm-prompt-title",
  }: {
    titleId?: string;
  } = $props();

  const locale = $derived(session.data?.locale ?? "en");

  let dialog = $state<ReturnType<typeof ConfirmDialog>>();
  let message = $state("");
  let options = $state<PromptOptions>({});
  let settle: ((answer: boolean) => void) | null = null;

  /**
   * In-app replacement for `window.confirm`: resolves true when the person
   * confirms, false when they cancel, press Escape or another prompt replaces
   * this one.
   */
  export function ask(
    text: string,
    promptOptions: PromptOptions = {},
  ): Promise<boolean> {
    settle?.(false);
    message = text;
    options = promptOptions;
    return new Promise<boolean>((resolve) => {
      settle = resolve;
      dialog?.showModal();
    });
  }

  function answer(value: boolean): void {
    const resolve = settle;
    settle = null;
    dialog?.close();
    resolve?.(value);
  }
</script>

<ConfirmDialog
  bind:this={dialog}
  {titleId}
  title={options.title ?? t("Unsaved changes", locale)}
  onclose={() => answer(false)}
>
  {#snippet children()}
    <p data-testid="confirm-prompt-message">{message}</p>
  {/snippet}
  {#snippet actions()}
    <SharedButton variant="secondary" onclick={() => answer(false)}>
      {options.cancelLabel ?? t("Keep editing", locale)}
    </SharedButton>
    <SharedButton variant="danger" onclick={() => answer(true)}>
      {options.confirmLabel ?? t("Leave", locale)}
    </SharedButton>
  {/snippet}
</ConfirmDialog>
