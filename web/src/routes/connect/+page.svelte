<script lang="ts">
  import { onMount } from "svelte";
  import { resolve } from "$app/paths";
  import SharedButton from "#lib/components/Button.svelte";
  import {
    answerConsent,
    getConsent,
    type ConsentInfo,
  } from "#lib/features/connect/connect-api.ts";
  import { t } from "#lib/i18n.svelte.ts";
  import { session } from "#lib/session.svelte.ts";

  let info = $state<ConsentInfo | null>(null);
  let failure = $state("");
  let answering = $state(false);
  // The browser is on its way back to the app.
  let answered = $state<"allowed" | "refused" | null>(null);

  const locale = $derived(session.data?.locale ?? "en");
  const email = $derived(session.data?.user?.email ?? "");

  function message(error: unknown): string {
    return error instanceof Error
      ? error.message
      : t("The request could not be completed.", locale);
  }

  onMount(() => {
    const controller = new AbortController();
    getConsent(new URLSearchParams(window.location.search), controller.signal)
      .then((result) => (info = result))
      .catch((error: unknown) => {
        if (!controller.signal.aborted) failure = message(error);
      });
    return () => controller.abort();
  });

  async function answer(approve: boolean): Promise<void> {
    if (answering) return;
    answering = true;
    failure = "";
    try {
      const target = await answerConsent(
        new URLSearchParams(window.location.search),
        approve,
        session.data?.csrf_token ?? "",
      );
      answered = approve ? "allowed" : "refused";
      window.location.assign(target);
    } catch (error) {
      failure = message(error);
      answering = false;
    }
  }
</script>

<svelte:head>
  <title>{t("Connect an app", locale)} · Stricknani</title>
</svelte:head>

<section class="card connect" aria-labelledby="connect-title">
  {#if answered}
    <h1 id="connect-title" role="status">
      {answered === "allowed"
        ? t("Connected", locale)
        : t("Not connected", locale)}
    </h1>
    <p>{t("Back to the app. You can close this page.", locale)}</p>
  {:else if info}
    <h1 id="connect-title">
      {t("Connect {name}?", locale).replaceAll("{name}", info.client_name)}
    </h1>
    <p>
      {t("It will use Stricknani as {email}.", locale).replaceAll(
        "{email}",
        email,
      )}
    </p>
    <dl>
      <dt>{t("Who is asking", locale)}</dt>
      <dd>
        {info.client_host ??
          t("An app that chose its own name. Nobody checked it.", locale)}
      </dd>
      <dt>{t("Where you go next", locale)}</dt>
      <dd>
        {info.local
          ? t("An app on this computer ({host})", locale).replaceAll(
              "{host}",
              info.redirect_host,
            )
          : info.redirect_host}
      </dd>
    </dl>
    <ul>
      <li>
        {t(
          "It can see, add and change your projects and yarns, and move them to the trash.",
          locale,
        )}
      </li>
      <li>
        {t(
          "It cannot change your account or delete anything for good.",
          locale,
        )}
      </li>
      <li>
        {t(
          "You can disconnect it at any time under Account, Apps and devices.",
          locale,
        )}
      </li>
    </ul>
    <p class="caution">
      {t("Only allow this if you just started it yourself.", locale)}
    </p>
    {#if failure}<p class="notice-error" role="alert">{failure}</p>{/if}
    <div class="actions">
      <SharedButton
        variant="primary"
        icon="check"
        disabled={answering}
        onclick={() => void answer(true)}
      >
        {t("Allow", locale)}
      </SharedButton>
      <SharedButton
        icon="cancel"
        disabled={answering}
        onclick={() => void answer(false)}
      >
        {t("Cancel", locale)}
      </SharedButton>
    </div>
  {:else if failure}
    <h1 id="connect-title">{t("This app cannot be connected", locale)}</h1>
    <p role="alert">{failure}</p>
    <a class="inline-link" href={resolve("/projects")}>
      {t("Open projects", locale)}
    </a>
  {:else}
    <h1 id="connect-title">{t("Connect an app", locale)}</h1>
    <p role="status">{t("Checking the request…", locale)}</p>
  {/if}
</section>

<style>
  .connect {
    width: min(100%, 34rem);
    margin-inline: auto;
    border: 1px solid var(--line);
    border-radius: var(--radius-lg);
    background: var(--surface);
    padding: clamp(1.25rem, 4vw, 2rem);
    color: var(--ink);
    line-height: 1.6;
  }

  h1 {
    margin: 0 0 0.5rem;
    font-family: var(--font-display);
    font-size: clamp(1.5rem, 5vw, 2rem);
    line-height: 1.2;
    overflow-wrap: anywhere;
  }

  dl {
    margin: 1rem 0;
  }

  dt {
    color: var(--ink-muted);
    font-size: 0.9rem;
  }

  dd {
    margin: 0 0 0.75rem;
    font-weight: 600;
    overflow-wrap: anywhere;
  }

  ul {
    margin: 0;
    padding-left: 1.25rem;
  }

  .caution {
    margin: 1rem 0;
    font-weight: 600;
  }

  .actions {
    display: flex;
    flex-wrap: wrap;
    gap: 0.75rem;
  }
</style>
