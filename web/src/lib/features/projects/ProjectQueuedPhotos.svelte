<script lang="ts">
  import AddMediaControl from "#lib/components/AddMediaControl.svelte";
  import QueuedPhotoList from "../media/QueuedPhotoList.svelte";
  import { t } from "#lib/i18n.svelte.ts";
  import type { Locale } from "#lib/i18n.svelte.ts";

  let {
    locale,
    saving,
    mediaUploadEnabled,
    titlePhotos,
    stepPhotos,
    steps,
    onQueueTitle,
    onRemoveTitle,
    onRemoveStep,
  }: {
    locale: Locale;
    saving: boolean;
    mediaUploadEnabled: boolean;
    titlePhotos: File[];
    stepPhotos: Record<number, File[]>;
    steps: { key: number }[];
    onQueueTitle: (files: File[]) => void;
    onRemoveTitle: (file: File) => void;
    onRemoveStep: (key: number, file: File) => void;
  } = $props();
</script>

<section class="form-card" aria-labelledby="queued-project-photos-title">
  <h2 id="queued-project-photos-title">
    {t("Project photos and files", locale)}
  </h2>
  <AddMediaControl
    id="new-project-photos"
    {locale}
    camera
    label={t("Add photos", locale)}
    inputLabel={t("Choose project photos", locale)}
    disabled={saving || !mediaUploadEnabled}
    hint={t("Media storage is unavailable. Try again later.", locale)}
    onFiles={onQueueTitle}
  />
  <QueuedPhotoList
    files={titlePhotos}
    {locale}
    disabled={saving}
    onRemove={onRemoveTitle}
  />
  {#each steps as queuedStep, index (queuedStep.key)}
    {#if (stepPhotos[queuedStep.key] ?? []).length}
      <div class="queued-step-photos">
        <h3>
          {t("Step photos", locale)} · {t("Step", locale)}
          {index + 1}
        </h3>
        <QueuedPhotoList
          files={stepPhotos[queuedStep.key] ?? []}
          {locale}
          disabled={saving}
          onRemove={(file) => onRemoveStep(queuedStep.key, file)}
        />
      </div>
    {/if}
  {/each}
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
  h3 {
    margin-top: 0;
  }

  .queued-step-photos h3 {
    margin: 1rem 0 0.45rem;
    font-size: 1rem;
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
