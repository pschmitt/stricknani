<script lang="ts">
  import SharedButton from "#lib/components/Button.svelte";
  import NavIcon from "#lib/components/NavIcon.svelte";
  import LinkedLogins from "#lib/features/auth/LinkedLogins.svelte";
  import PasskeysSection from "#lib/features/auth/PasskeysSection.svelte";
  import { t, type Locale } from "#lib/i18n.svelte.ts";

  let {
    locale,
    email,
    operation,
    accountActionsEnabled,
    passwordOpen,
    passwordError,
    currentPasswordError,
    newPasswordError,
    confirmPasswordError,
    passwordButton = $bindable(null),
    currentPasswordInput = $bindable(null),
    currentPassword = $bindable(),
    newPassword = $bindable(),
    confirmPassword = $bindable(),
    onTogglePassword,
    onSubmitPassword,
    onCancelPassword,
  }: {
    locale: Locale;
    email: string;
    operation: string | null;
    accountActionsEnabled: boolean;
    passwordOpen: boolean;
    passwordError: string;
    currentPasswordError: string;
    newPasswordError: string;
    confirmPasswordError: string;
    passwordButton?: HTMLButtonElement | null;
    currentPasswordInput?: HTMLInputElement | null;
    currentPassword: string;
    newPassword: string;
    confirmPassword: string;
    onTogglePassword: () => void;
    onSubmitPassword: (event: SubmitEvent) => void;
    onCancelPassword: () => void;
  } = $props();
</script>

<section class="card" aria-labelledby="security-title">
  <header class="card__header">
    <span class="card__icon card__icon--security" aria-hidden="true">
      <NavIcon name="lock" />
    </span>
    <h2 id="security-title">{t("Sign-in and security", locale)}</h2>
  </header>
  <div class="rows">
    <div class="row row--top">
      <div class="row__text">
        <span class="row__label">{t("Password", locale)}</span>
        <p class="row__hint">
          {t(
            "Changing your password signs out this browser and other sessions.",
            locale,
          )}
        </p>
      </div>
      <div class="row__control">
        <SharedButton
          bind:element={passwordButton}
          variant="secondary"
          type="button"
          aria-expanded={passwordOpen}
          aria-controls="password-panel"
          disabled={!accountActionsEnabled}
          onclick={() => onTogglePassword()}
          icon="key"
        >
          {t("Change password", locale)}
        </SharedButton>
      </div>
    </div>
    <div class={["disclosure", { "disclosure--open": passwordOpen }]}>
      <div class="disclosure__clip" id="password-panel" inert={!passwordOpen}>
        {#if passwordError}<p class="notice-error" role="alert">
            {passwordError}
          </p>{/if}
        <form class="stack-form" onsubmit={(event) => onSubmitPassword(event)}>
          <!-- Lets password managers match the form to the account. -->
          <input
            type="text"
            name="username"
            autocomplete="username"
            value={email}
            readonly
            hidden
            aria-hidden="true"
            tabindex="-1"
          />
          <label class="form-field" for="current-password">
            <span>{t("Current password", locale)}</span>
            <input
              id="current-password"
              bind:this={currentPasswordInput}
              bind:value={currentPassword}
              type="password"
              autocomplete="current-password"
              aria-invalid={currentPasswordError ? "true" : undefined}
              aria-describedby={currentPasswordError
                ? "current-password-error"
                : undefined}
              disabled={operation !== null || !accountActionsEnabled}
            />
            {#if currentPasswordError}<small
                id="current-password-error"
                class="field-error"
                role="alert"
              >
                {currentPasswordError}
              </small>{/if}
          </label>
          <label class="form-field" for="new-password">
            <span>{t("New password", locale)}</span>
            <input
              id="new-password"
              bind:value={newPassword}
              type="password"
              autocomplete="new-password"
              aria-invalid={newPasswordError ? "true" : undefined}
              aria-describedby={newPasswordError
                ? "new-password-error"
                : "password-rule"}
              disabled={operation !== null || !accountActionsEnabled}
            />
            <small id="password-rule" class="muted">
              {t("At least 12 characters. Avoid common passwords.", locale)}
            </small>
            {#if newPasswordError}<small
                id="new-password-error"
                class="field-error"
                role="alert"
              >
                {newPasswordError}
              </small>{/if}
          </label>
          <label class="form-field" for="confirm-password">
            <span>{t("Confirm new password", locale)}</span>
            <input
              id="confirm-password"
              bind:value={confirmPassword}
              type="password"
              autocomplete="new-password"
              aria-invalid={confirmPasswordError ? "true" : undefined}
              aria-describedby={confirmPasswordError
                ? "confirm-password-error"
                : undefined}
              disabled={operation !== null || !accountActionsEnabled}
            />
            {#if confirmPasswordError}<small
                id="confirm-password-error"
                class="field-error"
                role="alert"
              >
                {confirmPasswordError}
              </small>{/if}
          </label>
          <div class="button-row">
            <SharedButton
              variant="primary"
              class="password-submit"
              type="submit"
              disabled={operation !== null || !accountActionsEnabled}
              icon="save"
            >
              {operation === "password"
                ? t("Changing password…", locale)
                : t("Save new password", locale)}
            </SharedButton>
            <SharedButton
              variant="ghost"
              type="button"
              disabled={operation !== null}
              onclick={onCancelPassword}
            >
              {t("Cancel", locale)}
            </SharedButton>
          </div>
        </form>
      </div>
    </div>
    <PasskeysSection />
    <LinkedLogins />
  </div>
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

  .card__icon {
    display: inline-flex;
    width: 2.5rem;
    height: 2.5rem;
    flex: none;
    align-items: center;
    justify-content: center;
    border-radius: 50%;
    font-size: 1.35rem;
  }

  .card__icon--security {
    color: var(--tone-audit);
    background: var(--tone-audit-wash);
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

  .muted,
  .row__hint {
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

  /* Rows */

  .rows {
    display: grid;
  }

  .rows > :global(*) {
    border-top: 1px solid var(--line);
    padding-block: 0.9rem;
  }

  .rows > :global(:first-child) {
    border-top: 0;
    padding-top: 0;
  }

  .rows > :global(:last-child),
  .rows > .row:has(+ .disclosure:last-child) {
    padding-bottom: 0;
  }

  .row {
    display: flex;
    min-width: 0;
    align-items: center;
    justify-content: space-between;
    flex-wrap: wrap;
    gap: 0.6rem 1rem;
  }

  .row--top {
    align-items: flex-start;
  }

  .row__text {
    display: grid;
    min-width: 0;
    flex: 1 1 9rem;
    gap: 0.2rem;
  }

  .row__label {
    display: inline-flex;
    align-items: center;
    gap: 0.55rem;
    font-weight: 700;
  }

  .row__hint {
    font-size: 0.9rem;
    line-height: 1.45;
  }

  .row__control {
    flex: none;
    max-width: 100%;
    margin-inline-start: auto;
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

  .rows > .disclosure:last-child .stack-form {
    padding-bottom: 0;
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

  .rows > .disclosure {
    padding-block: 0;
    border-top: 0;
  }

  .stack-form {
    display: grid;
    gap: 1rem;
    padding: 0.9rem 0 0.9rem;
  }

  .form-field {
    display: grid;
    gap: 0.4rem;
  }

  .form-field small {
    line-height: 1.4;
  }

  .form-field > span {
    font-size: 0.9rem;
    font-weight: 650;
  }

  input:not([type="checkbox"]):not([type="file"]) {
    width: 100%;
    min-width: 0;
  }

  .field-error {
    margin: 0;
    color: var(--danger);
    font-size: 0.87rem;
  }

  .notice-error {
    border-left: 3px solid var(--danger);
    margin: 0;
    padding: 0.55rem 0.75rem;
    color: var(--danger);
    background: color-mix(in srgb, var(--danger) 7%, var(--surface));
  }

  :global(.copy-button),
  :global(.acknowledge-button) {
    justify-self: start;
  }

  @media (min-width: 40rem) {
    .card {
      padding: 1.5rem;
    }
  }

  @media (max-width: 39.99rem) {
    .row {
      flex-direction: column;
      align-items: stretch;
      gap: 0.6rem;
    }

    .row__text {
      flex: initial;
    }

    .row__control {
      flex: initial;
      margin-inline-start: 0;
    }

    .row__control :global(.preference-select),
    .row__control :global(.ui-button) {
      display: flex;
      width: 100%;
    }

    .row__control :global(.ui-button) {
      justify-content: center;
    }

    .stack-form .button-row :global(.ui-button) {
      flex: 1 1 auto;
    }
  }

  @media (prefers-reduced-motion: reduce) {
    .disclosure,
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
