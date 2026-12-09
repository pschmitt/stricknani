<script lang="ts">
  import AssetChoices from "../imports/AssetChoices.svelte";
  import ImageChoices from "../imports/ImageChoices.svelte";
  import type { ImportEditorState } from "../imports/import-editor";
  import { t } from "#lib/i18n.svelte.ts";
  import type { Locale } from "#lib/i18n.svelte.ts";

  let {
    locale,
    importState,
    saving,
    externalImages,
  }: {
    locale: Locale;
    importState: ImportEditorState;
    saving: boolean;
    externalImages: boolean;
  } = $props();
</script>

<section class="form-card import-media" aria-labelledby="import-media-heading">
  <h2 id="import-media-heading">
    {t("Project photos and files", locale)}
  </h2>
  <p class="section-hint">
    {t(
      "Choose the pictures and files to keep. They are saved with the project.",
      locale,
    )}
  </p>
  {#if importState.imageUrls.length}<ImageChoices
      title={t("Suggested project images", locale)}
      images={importState.imageUrls}
      disabled={!externalImages || saving}
      external={externalImages}
      {locale}
    />{/if}
  {#if importState.assets.length}<AssetChoices
      assets={importState.assets}
      disabled={!externalImages || saving}
      external={externalImages}
      {locale}
    />{/if}
</section>

<style>
  .form-card {
    min-width: 0;
    border: 1px solid var(--line);
    border-radius: var(--radius-sm);
    padding: clamp(1rem, 3vw, 1.4rem);
    background: var(--surface);
  }

  .form-card h2 {
    margin-bottom: 0.8rem;
    font-size: 1.16rem;
  }

  h2,
  p {
    margin-top: 0;
  }

  .section-hint {
    color: var(--ink-muted);
  }

  .section-hint {
    margin: -0.35rem 0 0.8rem;
    font-size: 0.86rem;
  }

  /* Phone: sections are plain blocks on the page, not cards inside the page
     card, so fields start at the page margin like the lists do. */
  @media (max-width: 760px) {
    .form-card {
      border: 0;
      border-top: 1px solid var(--line);
      border-radius: 0;
      padding: 1rem 0 0;
      background: transparent;
    }
  }
</style>
