<script lang="ts">
  import SharedButton from "#lib/components/Button.svelte";
  import NavIcon from "#lib/components/NavIcon.svelte";
  import { t, type Locale } from "#lib/i18n.svelte.ts";
  import type { ApiToken } from "./account-api";
  import { formatLastUsed } from "./connect-app.ts";

  let {
    locale,
    tokens,
    tokenLoad,
    tokenLoadError,
    tokenError,
    tokenNameError,
    tokenFormOpen,
    revokingId,
    operation,
    accountActionsEnabled,
    newTokenButton = $bindable(null),
    tokenNameInput = $bindable(null),
    tokenName = $bindable(),
    onConnect,
    onToggleForm,
    onAddToken,
    onCancelForm,
    onRetry,
    onRevoke,
  }: {
    locale: Locale;
    tokens: ApiToken[];
    tokenLoad: "loading" | "ready" | "error";
    tokenLoadError: string;
    tokenError: string;
    tokenNameError: string;
    tokenFormOpen: boolean;
    revokingId: number | null;
    operation: string | null;
    accountActionsEnabled: boolean;
    newTokenButton?: HTMLButtonElement | null;
    tokenNameInput?: HTMLInputElement | null;
    tokenName: string;
    onConnect: () => void;
    onToggleForm: () => void;
    onAddToken: (event: SubmitEvent) => void;
    onCancelForm: () => void;
    onRetry: () => void;
    onRevoke: (token: ApiToken, opener: HTMLButtonElement) => void;
  } = $props();

  function formatDate(value: string): string {
    const date = new Date(value);
    if (Number.isNaN(date.getTime())) return value;
    return new Intl.DateTimeFormat(locale, { dateStyle: "medium" }).format(
      date,
    );
  }
</script>

<section class="card" aria-labelledby="tokens-title">
  <header class="card__header card__header--split">
    <div class="card__title">
      <span class="card__icon card__icon--apps" aria-hidden="true">
        <NavIcon name="device" />
      </span>
      <h2 id="tokens-title">{t("Apps and devices", locale)}</h2>
    </div>
    <div class="button-row">
      <SharedButton
        variant="primary"
        size="sm"
        type="button"
        disabled={operation !== null || !accountActionsEnabled}
        onclick={() => onConnect()}
        icon="key"
      >
        {t("Connect the app", locale)}
      </SharedButton>
      <SharedButton
        bind:element={newTokenButton}
        variant="secondary"
        size="sm"
        type="button"
        aria-expanded={tokenFormOpen}
        aria-controls="token-panel"
        disabled={operation !== null || !accountActionsEnabled}
        onclick={() => onToggleForm()}
        icon="action-create"
      >
        {t("New token", locale)}
      </SharedButton>
    </div>
  </header>
  <p class="card__intro">
    {t(
      "Use a token for a trusted app or device. You can only see a new token once.",
      locale,
    )}
  </p>

  {#if tokenError}<p class="notice-error" role="alert">{tokenError}</p>{/if}

  <div class="disclosure" class:disclosure--open={tokenFormOpen}>
    <div class="disclosure__clip" id="token-panel" inert={!tokenFormOpen}>
      <form class="token-create" onsubmit={(event) => onAddToken(event)}>
        <label for="token-name">{t("Token name", locale)}</label>
        <div class="token-create-row">
          <input
            id="token-name"
            bind:this={tokenNameInput}
            bind:value={tokenName}
            maxlength="255"
            autocomplete="off"
            placeholder={t("For example, my tablet", locale)}
            aria-describedby={tokenNameError ? "token-name-error" : undefined}
            aria-invalid={tokenNameError ? "true" : undefined}
            disabled={operation !== null || !accountActionsEnabled}
          />
          <div class="button-row">
            <SharedButton
              variant="primary"
              type="submit"
              disabled={operation !== null ||
                !accountActionsEnabled ||
                tokenLoad === "loading"}
              icon="key"
            >
              {operation === "token"
                ? t("Working…", locale)
                : t("Create token", locale)}
            </SharedButton>
            <SharedButton
              variant="ghost"
              type="button"
              disabled={operation !== null}
              onclick={onCancelForm}
            >
              {t("Cancel", locale)}
            </SharedButton>
          </div>
        </div>
        {#if tokenNameError}<p
            id="token-name-error"
            class="field-error"
            role="alert"
          >
            {tokenNameError}
          </p>{/if}
      </form>
    </div>
  </div>

  {#if tokenLoad === "loading"}
    <p class="muted" aria-live="polite">
      {t("Loading API tokens…", locale)}
    </p>
  {:else if tokenLoad === "error"}
    <div class="inline-error" role="alert">
      <p>{tokenLoadError}</p>
      <SharedButton
        variant="ghost"
        type="button"
        onclick={() => onRetry()}
        icon="refresh"
      >
        {t("Try again", locale)}
      </SharedButton>
    </div>
  {:else if tokens.length === 0}
    <p class="empty-state">
      {t("No API tokens yet. Create one when an app needs access.", locale)}
    </p>
  {:else}
    <ul class="token-list" aria-label={t("Active API tokens", locale)}>
      {#each tokens as token (token.id)}
        <li class="token-row">
          <span class="token-row__icon" aria-hidden="true">
            <NavIcon name="device" />
          </span>
          <div class="token-detail">
            <strong>{token.name}</strong>
            <span>{t("Created", locale)} {formatDate(token.created_at)}</span>
            {#if token.last_used_at}
              <span>
                {t("Last used", locale)}
                {formatLastUsed(token.last_used_at, locale)}
              </span>
            {:else}
              <span>{t("Never used", locale)}</span>
            {/if}
            {#if token.expires_at}
              <span>
                {t("Expires", locale)}
                {formatDate(token.expires_at)}
              </span>
            {/if}
          </div>
          <SharedButton
            variant="danger-ghost"
            size="sm"
            class="quiet-danger"
            type="button"
            icon="action-delete"
            aria-label={t("Revoke token", locale) + ` ${token.name}`}
            title={t("Revoke", locale)}
            aria-busy={revokingId === token.id ? "true" : undefined}
            disabled={operation !== null || !accountActionsEnabled}
            onclick={(event) => onRevoke(token, event.currentTarget)}
          />
        </li>
      {/each}
    </ul>
  {/if}
</section>

<style>
  .card {
    display: grid;
    min-width: 0;
    gap: 1rem;
    border: 1px solid var(--line);
    border-radius: var(--radius-md);
    padding: 1rem;
    background: var(--surface);
  }

  .card__header {
    display: flex;
    min-width: 0;
    align-items: center;
    gap: 0.75rem;
  }

  .card__header--split {
    justify-content: space-between;
    gap: 0.75rem;
  }

  .card__title {
    display: flex;
    min-width: 0;
    align-items: center;
    gap: 0.75rem;
  }

  .card__icon,
  .token-row__icon {
    display: inline-flex;
    width: 2.5rem;
    height: 2.5rem;
    flex: none;
    align-items: center;
    justify-content: center;
    border-radius: 50%;
    font-size: 1.35rem;
  }

  .card__icon--apps,
  .token-row__icon {
    color: var(--tone-gauge);
    background: var(--tone-gauge-wash);
  }

  .token-row__icon {
    width: 2.25rem;
    height: 2.25rem;
    font-size: 1.2rem;
  }

  h2,
  p {
    margin-top: 0;
  }

  h2 {
    margin: 0;
    font-size: 1.25rem;
    font-weight: 660;
    letter-spacing: -0.025em;
  }

  .card__intro {
    margin: -0.25rem 0 0;
    color: var(--ink-muted);
    line-height: 1.5;
  }

  .muted {
    margin: 0;
    color: var(--ink-muted);
  }

  :global(.signout-button) {
    width: 100%;
  }

  .button-row {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    gap: 0.5rem;
  }

  /* Icon-only revoke: a 20px glyph inside the 44px target. */

  .token-row :global(.quiet-danger.ui-button.ui-button > svg) {
    width: 20px;
    height: 20px;
  }

  /* Smooth disclosure: the grid row animates between 0fr and 1fr. */

  .disclosure {
    display: grid;
    grid-template-rows: 0fr;
    transition: grid-template-rows 240ms ease;
  }

  .disclosure--open {
    grid-template-rows: 1fr;
  }

  /* A closed disclosure must not add two grid gaps inside a card. */

  .card > .disclosure {
    margin-block: -0.5rem;
    transition:
      grid-template-rows 240ms ease,
      margin 240ms ease;
  }

  .card > .disclosure--open {
    margin-block: 0;
  }

  .disclosure__clip {
    min-height: 0;
    margin: -4px;
    padding: 4px;
    overflow: hidden;
    visibility: hidden;
    transition: visibility 0s 240ms;
  }

  .disclosure--open .disclosure__clip {
    visibility: visible;
    transition-delay: 0s;
  }

  .token-create label {
    font-size: 0.9rem;
    font-weight: 650;
  }

  input:not([type="checkbox"]):not([type="file"]) {
    width: 100%;
    min-width: 0;
  }

  /* Tokens */

  .token-create {
    display: grid;
    gap: 0.45rem;
    padding: 0.5rem 0 0.75rem;
  }

  .token-create-row {
    display: grid;
    gap: 0.6rem;
  }

  .token-list {
    margin: 0;
    padding: 0;
    list-style: none;
  }

  .token-row {
    display: grid;
    grid-template-columns: auto minmax(0, 1fr) auto;
    align-items: center;
    gap: 0.75rem;
    border-top: 1px solid var(--line);
    padding-block: 0.65rem;
  }

  .token-row:first-child {
    padding-top: 0;
    border-top: 0;
  }

  .token-row:last-child {
    padding-bottom: 0;
  }

  .token-detail {
    display: flex;
    min-width: 0;
    flex-wrap: wrap;
    gap: 0 0.75rem;
  }

  .token-detail strong {
    flex-basis: 100%;
    overflow-wrap: anywhere;
  }

  .token-detail span {
    color: var(--ink-muted);
    font-size: 0.85rem;
  }

  .empty-state {
    margin: 0;
    color: var(--ink-muted);
  }

  .field-error {
    margin: 0;
    color: var(--danger);
    font-size: 0.87rem;
  }

  .notice-error,
  .inline-error {
    border-left: 3px solid var(--danger);
    margin: 0;
    padding: 0.55rem 0.75rem;
    color: var(--danger);
    background: color-mix(in srgb, var(--danger) 7%, var(--surface));
  }

  .inline-error p {
    margin-bottom: 0.25rem;
  }

  :global(.copy-button),
  :global(.acknowledge-button) {
    justify-self: start;
  }

  @media (min-width: 40rem) {
    .card {
      padding: 1.5rem;
    }

    .token-create-row {
      grid-template-columns: minmax(0, 1fr) auto;
      align-items: start;
    }
  }

  @media (max-width: 39.99rem) {
    .token-create .button-row :global(.ui-button) {
      flex: 1 1 auto;
    }
  }

  @media (prefers-reduced-motion: reduce) {
    .disclosure,
    .card > .disclosure,
    .disclosure__clip {
      transition: none;
    }
  }

  /* Text fields keep 16px type (no iOS zoom) and a 44px target even when a
     parent sets a smaller font size. */

  input:not([type="checkbox"]):not([type="file"]) {
    min-height: var(--control-height, 44px);
    font-size: var(--input-font-size, 1rem);
  }
</style>
