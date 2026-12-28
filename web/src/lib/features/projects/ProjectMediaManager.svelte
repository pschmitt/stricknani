<script lang="ts">
  import { fromAction } from "svelte/attachments";
  import AddMediaControl from "#lib/components/AddMediaControl.svelte";
  import Button from "#lib/components/Button.svelte";
  import { fileDrop } from "#lib/components/file-drop.ts";
  import { t } from "#lib/i18n.svelte.ts";
  import type { Locale } from "#lib/i18n.svelte.ts";
  import ReorderableMedia from "../media/ReorderableMedia.svelte";
  import RemovedMediaList, {
    type RemovedEntry,
  } from "../media/RemovedMediaList.svelte";
  import type { UploadProgress } from "../media/upload-queue";
  import type {
    ProjectAttachment,
    ProjectDetail,
    ProjectImage,
  } from "./project-api";

  let {
    locale,
    project,
    saving,
    mediaAvailable,
    mediaUploadAvailable,
    mediaDeleteAvailable,
    stagingAvailable,
    mediaError = $bindable(),
    uploadProgress,
    uploadKind,
    titleImages,
    otherImages,
    viewAttachments,
    removedEntries,
    addImages,
    addAttachments,
    removeImage,
    removeAttachment,
    reorderImages,
    openPhotoEditor,
    restoreRemoved,
  }: {
    locale: Locale;
    project: ProjectDetail;
    saving: boolean;
    mediaAvailable: boolean;
    mediaUploadAvailable: boolean;
    mediaDeleteAvailable: boolean;
    stagingAvailable: boolean;
    mediaError: string;
    uploadProgress: UploadProgress | null;
    uploadKind: "photo" | "file";
    titleImages: ProjectImage[];
    otherImages: ProjectImage[];
    viewAttachments: ProjectAttachment[];
    removedEntries: RemovedEntry[];
    addImages: (files: File[], stepId?: number) => Promise<void>;
    addAttachments: (files: File[]) => Promise<void>;
    removeImage: (imageId: number) => void;
    removeAttachment: (attachmentId: number) => void;
    reorderImages: (
      stepId: number | null,
      from: number,
      to: number,
    ) => Promise<boolean>;
    openPhotoEditor: (image: ProjectImage) => void;
    restoreRemoved: (key: string) => void;
  } = $props();
</script>

<section class="form-card media-manager" aria-labelledby="media-heading">
  <h2 id="media-heading">{t("Project photos and files", locale)}</h2>
  {#if !mediaAvailable}
    <p class="field-hint">
      {t(
        "Save your changes to add or edit photos and files. You can already remove and reorder them.",
        locale,
      )}
    </p>
  {/if}
  {#if mediaAvailable && (!mediaUploadAvailable || !mediaDeleteAvailable)}
    <p class="field-hint">
      {t("Media storage is unavailable. Try again later.", locale)}
    </p>
  {/if}
  {#if mediaError}<p class="field-error" role="alert">
      {mediaError}
    </p>{/if}
  {#if uploadProgress}
    <div class="upload-state" role="status" aria-live="polite">
      <progress
        aria-label={t("Uploading photo", locale)}
        max={uploadProgress.total}
        value={uploadProgress.done}
      ></progress>
      <span>
        {uploadKind === "photo"
          ? t("Uploading photo", locale)
          : t("Uploading file", locale)}
        {uploadProgress.current}/{uploadProgress.total}…
      </span>
    </div>
  {/if}
  <div
    class="media-drop"
    {@attach fromAction(fileDrop, () => ({
      enabled: mediaUploadAvailable,
      accept: "image/*",
      multiple: true,
      label: t("Drop to add photos", locale),
      onFiles: (files) => void addImages(files),
      onRejected: () =>
        (mediaError = t("Choose a supported image file.", locale)),
    }))}
  >
    <h3>{t("Photos", locale)}</h3>
    {#if !titleImages.length && !otherImages.length}
      <AddMediaControl
        id="project-image-file"
        {locale}
        empty
        camera
        variant="primary"
        label={t("Add photos", locale)}
        inputLabel={t("Choose project photos", locale)}
        dropHint={t("or drop images here", locale)}
        disabled={!mediaUploadAvailable}
        hint={t("Save your changes first to add photos.", locale)}
        onFiles={(files) => void addImages(files)}
      />
    {:else}
      <AddMediaControl
        id="project-image-file"
        {locale}
        camera
        label={t("Add photos", locale)}
        inputLabel={t("Choose project photos", locale)}
        disabled={!mediaUploadAvailable}
        hint={t("Save your changes first to add photos.", locale)}
        onFiles={(files) => void addImages(files)}
      />
      {#if titleImages.length}
        <ReorderableMedia
          items={titleImages}
          {locale}
          label={t("Project cover", locale)}
          fallbackAlt={t("Project photo", locale)}
          firstIsCover
          disabled={!stagingAvailable}
          onMove={(from, to) => reorderImages(null, from, to)}
          onDelete={(image) => removeImage(image.id)}
          deleteDisabled={!mediaDeleteAvailable}
          onEdit={openPhotoEditor}
          editDisabled={!mediaUploadAvailable}
        >
          {#snippet badge(image)}
            {#if image.is_stitch_sample}{t("Stitch sample", locale)}{/if}
          {/snippet}
        </ReorderableMedia>
      {/if}
      {#if otherImages.length}
        <h3>{t("Project photo", locale)}</h3>
        <ReorderableMedia
          items={otherImages}
          {locale}
          label={t("Project photo", locale)}
          fallbackAlt={t("Project photo", locale)}
          reorderable={false}
          onMove={async () => false}
          onDelete={(image) => removeImage(image.id)}
          deleteDisabled={!mediaDeleteAvailable}
          onEdit={openPhotoEditor}
          editDisabled={!mediaUploadAvailable}
        >
          {#snippet badge(image)}
            {#if image.is_stitch_sample}{t("Stitch sample", locale)}{/if}
          {/snippet}
        </ReorderableMedia>
      {/if}
    {/if}
    {#if project.steps.length}
      <p class="field-hint">
        {t("Photos of a step are added in that step further down.", locale)}
      </p>
    {/if}
  </div>
  <div
    class="media-drop"
    {@attach fromAction(fileDrop, () => ({
      enabled: mediaUploadAvailable,
      multiple: true,
      label: t("Drop to attach a file", locale),
      onFiles: (files) => void addAttachments(files),
    }))}
  >
    {#if viewAttachments.length}
      <h3>{t("Attachments", locale)}</h3>
      <ul class="attachment-list">
        {#each viewAttachments as attachment (attachment.id)}
          <li>
            <a href={attachment.url}>
              {attachment.original_filename ?? attachment.filename}
            </a>
            <span>
              {(attachment.size_bytes / 1024).toLocaleString(locale, {
                maximumFractionDigits: 1,
              })} KB
            </span>
            <Button
              type="button"
              class="remove-button"
              variant="ghost"
              icon="action-delete"
              disabled={!mediaDeleteAvailable}
              onclick={() => removeAttachment(attachment.id)}
            >
              {t("Remove attachment", locale)}
            </Button>
          </li>
        {/each}
      </ul>
    {/if}
    <AddMediaControl
      id="project-attachment-file"
      {locale}
      accept=""
      empty={!viewAttachments.length}
      label={t("Add attachment", locale)}
      inputLabel={t("Choose attachments", locale)}
      dropHint={t("or drop files here", locale)}
      disabled={!mediaUploadAvailable}
      hint={t("Save your changes first to add attachments.", locale)}
      onFiles={(files) => void addAttachments(files)}
    />
  </div>
  <RemovedMediaList
    entries={removedEntries}
    {locale}
    disabled={saving}
    onRestore={restoreRemoved}
  />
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
  h3,
  p {
    margin-top: 0;
  }

  .field-hint {
    color: var(--ink-muted);
  }

  .field-error {
    margin: 0;
    color: var(--danger);
    font-size: 0.86rem;
  }

  .field-hint {
    margin: 0;
    font-size: 0.86rem;
  }

  .media-manager {
    display: grid;
    gap: 0.8rem;
  }

  .media-manager h3 {
    margin: 1rem 0 0.45rem;
    font-size: 1rem;
  }

  .attachment-list {
    display: grid;
    gap: 0.5rem;
    margin: 0.8rem 0 0;
    padding: 0;
    list-style: none;
  }

  .attachment-list li {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 0.75rem;
    min-width: 0;
    border: 1px solid var(--line);
    border-radius: var(--radius-xs);
    padding: 0.6rem;
    background: var(--surface-raised);
  }

  .attachment-list li > a {
    min-width: 0;
    overflow-wrap: anywhere;
  }

  .attachment-list span {
    color: var(--ink-muted);
  }

  .upload-state {
    display: flex;
    align-items: center;
    gap: 0.6rem;
    color: var(--ink-muted);
    font-size: 0.9rem;
  }

  @media (max-width: 560px) {
    .attachment-list li {
      align-items: flex-start;
      flex-direction: column;
    }
  }

  a:focus-visible {
    outline: 3px solid var(--focus);
    outline-offset: 2px;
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
