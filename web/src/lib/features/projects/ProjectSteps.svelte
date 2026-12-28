<script lang="ts">
  import { fromAction } from "svelte/attachments";
  import AddMediaControl from "#lib/components/AddMediaControl.svelte";
  import Button from "#lib/components/Button.svelte";
  import { fileDrop } from "#lib/components/file-drop.ts";
  import LabelIcon from "#lib/components/LabelIcon.svelte";
  import MarkdownEditor from "#lib/components/MarkdownEditor.svelte";
  import { t } from "#lib/i18n.svelte.ts";
  import type { Locale } from "#lib/i18n.svelte.ts";
  import ImageChoices from "../imports/ImageChoices.svelte";
  import type { ImportEditorState } from "../imports/import-editor";
  import ReorderableMedia from "../media/ReorderableMedia.svelte";
  import type { ProjectDetail, ProjectImage } from "./project-api";
  import type { ProjectStepDraft } from "./project-editor-state";

  let {
    locale,
    steps = $bindable(),
    stepsError,
    project,
    isCreating,
    saving,
    importState,
    externalImages,
    mediaUploadAvailable,
    mediaUploadEnabled,
    mediaDeleteAvailable,
    stagingAvailable,
    imagesOfStep,
    addStep,
    moveStep,
    addImages,
    removeImage,
    reorderImages,
    openPhotoEditor,
    queueStepPhotos,
    onImageRejected,
  }: {
    locale: Locale;
    steps: ProjectStepDraft[];
    stepsError: string | undefined;
    project: ProjectDetail | null;
    isCreating: boolean;
    saving: boolean;
    importState: ImportEditorState | null;
    externalImages: boolean;
    mediaUploadAvailable: boolean;
    /** The server accepts media uploads at all (queued photos while creating). */
    mediaUploadEnabled: boolean;
    mediaDeleteAvailable: boolean;
    stagingAvailable: boolean;
    imagesOfStep: (stepId: number | undefined) => ProjectImage[];
    addStep: () => void;
    moveStep: (index: number, offset: -1 | 1) => void;
    addImages: (files: File[], stepId?: number) => Promise<void>;
    removeImage: (imageId: number) => void;
    reorderImages: (
      stepId: number | null,
      from: number,
      to: number,
    ) => Promise<boolean>;
    openPhotoEditor: (image: ProjectImage) => void;
    queueStepPhotos: (key: number, files: File[]) => void;
    onImageRejected: () => void;
  } = $props();
</script>

<section class="form-card" aria-labelledby="steps-heading">
  <div class="section-title-row">
    <div>
      <h2 id="steps-heading">{t("Pattern steps", locale)}</h2>
      <p class="section-hint">
        {t("Steps stay in the order shown here.", locale)}
      </p>
    </div>
    <Button
      id="add-project-step"
      type="button"
      class="secondary-button"
      variant="secondary"
      icon="add"
      onclick={addStep}
    >
      {t("Add step", locale)}
    </Button>
  </div>
  {#if stepsError}<p id="project-steps-error" class="field-error" role="alert">
      {stepsError}
    </p>{/if}
  {#if steps.length}
    <ol class="step-editor-list">
      {#each steps as step, index (step.key)}
        {const stepPhotos = $derived(imagesOfStep(step.id))}
        {const stepLabel = $derived(
          `${t("Step", locale)} ${index + 1}: ${step.title}`,
        )}
        <li class="step-editor-card">
          <div class="step-editor-heading">
            <h3>{t("Step", locale)} {index + 1}</h3>
            <div class="step-actions">
              <Button
                type="button"
                class="icon-button"
                variant="ghost"
                size="sm"
                icon="move-up"
                aria-label={`${t("Move up", locale)} ${t("Step", locale)} ${index + 1}`}
                disabled={index === 0}
                onclick={() => moveStep(index, -1)}
              />
              <Button
                type="button"
                class="icon-button"
                variant="ghost"
                size="sm"
                icon="move-down"
                aria-label={`${t("Move down", locale)} ${t("Step", locale)} ${index + 1}`}
                disabled={index === steps.length - 1}
                onclick={() => moveStep(index, 1)}
              />
              <Button
                type="button"
                class="remove-button"
                variant="ghost"
                icon="action-delete"
                aria-label={`${t("Remove", locale)} ${t("Step", locale)} ${index + 1}`}
                onclick={() =>
                  (steps = steps.filter((item) => item.key !== step.key))}
              >
                {t("Remove", locale)}
              </Button>
            </div>
          </div>
          <div class="field">
            <label for={`step-title-${step.key}`}>
              <LabelIcon name="list-numbers" />{t("Step title", locale)}
            </label>
            <input
              id={`step-title-${step.key}`}
              bind:value={step.title}
              maxlength="256"
              required
              aria-invalid={stepsError &&
              (!step.title.trim() || step.title.trim().length > 256)
                ? "true"
                : undefined}
              aria-describedby={stepsError &&
              (!step.title.trim() || step.title.trim().length > 256)
                ? "project-steps-error"
                : undefined}
            />
          </div>
          <div class="field">
            <label
              for={`step-description-${step.key}`}
              id={`step-description-${step.key}-label`}
            >
              <LabelIcon name="text-align" />{t("Step instructions", locale)}
            </label>
            <MarkdownEditor
              id={`step-description-${step.key}`}
              labelledBy={`step-description-${step.key}-label`}
              {locale}
              bind:value={step.description}
              rows={4}
            />
          </div>
          {#if project && !isCreating}
            <div
              class="step-photos"
              {@attach fromAction(fileDrop, () => ({
                enabled: mediaUploadAvailable && step.id !== undefined,
                accept: "image/*",
                multiple: true,
                label: t("Drop to add photos", locale),
                onFiles: (files) => void addImages(files, step.id),
                onRejected: () => onImageRejected(),
              }))}
            >
              <h4>{t("Step photos", locale)}</h4>
              <AddMediaControl
                id={`step-photo-file-${step.key}`}
                {locale}
                camera
                label={t("Add photos", locale)}
                inputLabel={`${t("Choose step photos", locale)} ${index + 1}`}
                disabled={!mediaUploadAvailable || step.id === undefined}
                hint={t("Save your changes first to add photos.", locale)}
                onFiles={(files) => void addImages(files, step.id)}
              />
              {#if stepPhotos.length}
                <ReorderableMedia
                  items={stepPhotos}
                  {locale}
                  label={stepLabel}
                  fallbackAlt={t("Step photo", locale)}
                  disabled={!stagingAvailable}
                  onMove={(from, to) =>
                    reorderImages(step.id ?? null, from, to)}
                  onDelete={(image) => removeImage(image.id)}
                  deleteDisabled={!mediaDeleteAvailable}
                  onEdit={openPhotoEditor}
                  editDisabled={!mediaUploadAvailable}
                />
              {/if}
            </div>
          {:else if isCreating}
            <div class="step-photos">
              <h4>{t("Step photos", locale)}</h4>
              <AddMediaControl
                id={`new-step-photo-file-${step.key}`}
                {locale}
                camera
                label={t("Add photos", locale)}
                inputLabel={`${t("Choose step photos", locale)} ${index + 1}`}
                disabled={saving || !mediaUploadEnabled}
                hint={t(
                  "Media storage is unavailable. Try again later.",
                  locale,
                )}
                onFiles={(files) => queueStepPhotos(step.key, files)}
              />
            </div>
          {/if}
          {#if importState?.stepImages[step.key]?.length}
            <ImageChoices
              title={t("Suggested step images", locale)}
              images={importState.stepImages[step.key]}
              disabled={!externalImages || saving}
              external={externalImages}
              {locale}
            />
          {/if}
        </li>
      {/each}
    </ol>
  {:else}
    <p class="field-hint">
      {t("No steps have been added yet.", locale)}
    </p>
  {/if}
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

  .section-hint,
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

  .section-hint {
    margin: -0.35rem 0 0.8rem;
    font-size: 0.86rem;
  }

  .section-title-row,
  .step-editor-heading {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 1rem;
  }

  .section-title-row {
    flex-wrap: wrap;
  }

  .section-title-row > div {
    min-width: 0;
  }

  .field {
    display: grid;
    min-width: 0;
    gap: 0.35rem;
  }

  label {
    font-size: var(--ui-label-font-size);
    font-weight: var(--ui-label-font-weight);
  }

  input {
    width: 100%;
  }

  input:focus-visible {
    outline: 3px solid var(--focus);
    outline-offset: 2px;
  }

  input:disabled {
    opacity: 0.62;
    cursor: not-allowed;
  }

  .step-editor-list {
    display: grid;
    gap: 0.8rem;
    margin: 0.8rem 0 0;
    padding-left: 1.4rem;
  }

  .step-editor-card {
    display: grid;
    gap: 0.8rem;
    border: 1px solid var(--line);
    border-radius: var(--radius-xs);
    padding: 0.8rem;
    background: var(--surface-raised);
  }

  .step-editor-heading h3 {
    margin: 0;
    font-size: 1rem;
  }

  .step-actions {
    display: flex;
    flex-wrap: wrap;
    gap: 0.35rem;
  }

  .step-photos {
    display: grid;
    gap: 0.6rem;
  }

  .step-photos h4 {
    margin: 0;
    font-size: 0.95rem;
  }

  @media (max-width: 560px) {
    .step-editor-heading {
      align-items: flex-start;
      flex-direction: column;
    }
  }

  /* Text fields keep 16px type (no iOS zoom) and a 44px target. */
  input:not([type="checkbox"]):not([type="file"]) {
    min-height: var(--control-height, 44px);
    font-size: var(--input-font-size, 1rem);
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

    .step-editor-list {
      padding-left: 0;
      list-style: none;
    }
  }
</style>
