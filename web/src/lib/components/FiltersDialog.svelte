<script lang="ts">
  // The "Filters" button of a library and the dialog it opens: a centred dialog on desktop, a
  // bottom sheet on phones. The sections (Owner, Category, ...) are the children; the button
  // shows how many filters are active ("Filters · 2"). Android shows the same sheet.
  import type { Snippet } from "svelte";
  import Button from "#lib/components/Button.svelte";
  import CloseButton from "#lib/components/CloseButton.svelte";
  import NavIcon from "#lib/components/NavIcon.svelte";
  import { t } from "#lib/i18n.svelte.ts";

  interface Props {
    locale: "en" | "de";
    /** Active filters held by the sections of this dialog. */
    count: number;
    onclear: () => void;
    testid?: string;
    children: Snippet;
  }

  let { locale, count, onclear, testid, children }: Props = $props();

  const titleId = $props.id();
  let dialog = $state<HTMLDialogElement>();
  const label = $derived(
    count > 0 ? `${t("Filters", locale)} · ${count}` : t("Filters", locale),
  );

  function open() {
    if (!dialog?.open) dialog?.showModal();
  }

  function close() {
    if (dialog?.open) dialog.close();
  }

  // A click on the backdrop lands on the dialog element itself.
  function onbackdrop(event: MouseEvent) {
    if (event.target === dialog) close();
  }
</script>

<button
  class={["filters-trigger", { "filters-trigger--active": count > 0 }]}
  type="button"
  aria-haspopup="dialog"
  data-testid={testid ? `${testid}-open` : undefined}
  onclick={open}
>
  <NavIcon name="sliders" />
  <span>{label}</span>
</button>

<!-- svelte-ignore a11y_click_events_have_key_events, a11y_no_noninteractive_element_interactions -->
<dialog
  bind:this={dialog}
  class="filters-dialog"
  aria-labelledby={titleId}
  data-testid={testid}
  onclick={onbackdrop}
>
  <header class="filters-dialog__header">
    <h2 id={titleId}>{t("Filters", locale)}</h2>
    <CloseButton {locale} onclick={close} />
  </header>
  <div class="filters-dialog__body">{@render children()}</div>
  <footer class="filters-dialog__actions">
    <Button
      variant="ghost"
      icon="reset"
      disabled={count === 0}
      data-testid={testid ? `${testid}-clear` : undefined}
      onclick={onclear}
    >
      {t("Clear filters", locale)}
    </Button>
    <Button variant="primary" icon="check" onclick={close}>
      {t("Done", locale)}
    </Button>
  </footer>
</dialog>

<style>
  .filters-trigger {
    display: inline-flex;
    box-sizing: border-box;
    min-height: 44px;
    flex: 0 0 auto;
    align-items: center;
    gap: 0.4rem;
    border: 1px solid var(--control-border);
    border-radius: 999px;
    padding: 0 0.95rem 0 0.75rem;
    color: var(--ink);
    background: transparent;
    font: inherit;
    font-size: 0.875rem;
    font-weight: 600;
    cursor: pointer;
  }

  .filters-trigger--active {
    border-color: transparent;
    color: var(--on-primary-container);
    background: var(--primary-container);
    font-weight: 700;
  }

  .filters-trigger :global(svg) {
    width: 1.125rem;
    height: 1.125rem;
    flex: none;
  }

  .filters-trigger:hover {
    background: color-mix(in srgb, var(--ink) 8%, transparent);
  }

  .filters-trigger--active:hover {
    background: var(--primary-container);
  }

  .filters-trigger:focus-visible {
    outline: 3px solid var(--focus);
    outline-offset: 2px;
  }

  .filters-dialog {
    box-sizing: border-box;
    width: min(30rem, calc(100vw - 2rem));
    max-width: calc(100vw - 2rem);
    max-height: calc(100dvh - 2rem);
    overflow: auto;
    border: 1px solid var(--line);
    border-radius: var(--radius-md);
    padding: 0.5rem 1.25rem 1.25rem;
    color: var(--ink);
    background: var(--surface);
  }

  .filters-dialog::backdrop {
    background: rgb(15 28 44 / 72%);
  }

  .filters-dialog[open] {
    display: grid;
    gap: 1rem;
  }

  .filters-dialog__header {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 0.5rem;
    margin-right: -0.5rem;
  }

  .filters-dialog__header h2 {
    margin: 0;
    font-size: 1.25rem;
  }

  .filters-dialog__body {
    display: grid;
    gap: 1.25rem;
  }

  .filters-dialog__actions {
    display: flex;
    align-items: center;
    justify-content: space-between;
    flex-wrap: wrap;
    gap: 0.6rem;
  }

  /* Phones: a bottom sheet. */
  @media (max-width: 760px) {
    .filters-dialog {
      width: 100%;
      max-width: 100%;
      max-height: 85dvh;
      margin: auto 0 0;
      border-width: 1px 0 0;
      border-radius: var(--radius-lg) var(--radius-lg) 0 0;
      padding-bottom: max(1.25rem, env(safe-area-inset-bottom));
    }
  }
</style>
