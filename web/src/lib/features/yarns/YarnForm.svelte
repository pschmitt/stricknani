<script lang="ts">
  import WashingInstructions from "#lib/components/WashingInstructions.svelte";
  import LabelIcon from "#lib/components/LabelIcon.svelte";
  import MarkdownEditor from "#lib/components/MarkdownEditor.svelte";
  import StickyNoteField from "#lib/components/StickyNoteField.svelte";
  import UrlField from "#lib/components/UrlField.svelte";
  import ErrorPanel from "#lib/components/ErrorPanel.svelte";
  import { goto } from "$app/navigation";
  import ConfirmPrompt from "../editor/ConfirmPrompt.svelte";
  import ConflictDialog from "../editor/ConflictDialog.svelte";
  import DraftRestoreBanner from "../editor/DraftRestoreBanner.svelte";
  import { draftKey } from "../editor/draft-persistence.ts";
  import { useDraftRestore } from "../editor/editor-session.svelte.ts";
  import {
    focusFirstValidationError as focusInvalidField,
    RouteSession,
  } from "../editor/route-session.ts";
  import { useLeaveGuard, useUnloadWarning } from "#lib/leave-guard.svelte.ts";
  import { resolve } from "$app/paths";
  import { page } from "$app/state";
  import { onMount, tick, untrack } from "svelte";
  import { ApiError } from "#lib/api.ts";
  import ActionLabel from "#lib/components/ActionLabel.svelte";
  import Button from "#lib/components/Button.svelte";
  import ConfirmDialog from "#lib/components/ConfirmDialog.svelte";
  import NewBanner from "#lib/components/NewBanner.svelte";
  import PageHeader from "#lib/components/PageHeader.svelte";
  import ForeignOwnerBanner from "#lib/components/ForeignOwnerBanner.svelte";
  import { foreignOwner } from "#lib/owner.ts";
  import {
    isAccessLost,
    isAccessLowered,
    mayEdit,
    mayManage,
  } from "#lib/access.ts";
  import StickyActionBar from "#lib/components/StickyActionBar.svelte";
  import { publishFeedback } from "#lib/feedback.ts";
  import {
    publishMovedToTrash,
    publishSavedWithRemovals,
  } from "../trash/trash-undo";
  import { msg, t } from "#lib/i18n.svelte.ts";
  import { session } from "#lib/session.svelte.ts";
  import { registerPwaUpdateGuard } from "#lib/pwa-update-coordinator.ts";
  import ImageChoices from "../imports/ImageChoices.svelte";
  import ImportCard from "../imports/ImportCard.svelte";
  import type { ImportPreview } from "../imports/import-api";
  import { importAvailability } from "../imports/import-availability";
  import {
    importWarningMessage,
    yarnImportEditor,
    type ImportImageChoice,
  } from "../imports/import-draft";
  import {
    deleteImportDraft,
    draftIdFromSearch,
  } from "../imports/import-drafts-api";
  import {
    autoStartFromSearch,
    importStartQuery,
    prefillUrlFromSearch,
  } from "../imports/shared-link";
  import YarnPhotoManager from "./YarnPhotoManager.svelte";
  import AddMediaControl from "#lib/components/AddMediaControl.svelte";
  import QueuedPhotoList from "../media/QueuedPhotoList.svelte";
  import { uploadSequentially } from "../media/upload-queue";
  import { putOrder, yarnPhotoOrderPath } from "../media/media-reorder";
  import {
    YARN_GROUP,
    emptyStaged,
    hasPendingMedia,
    planMediaSave,
    stagedRemovalCount,
    type StagedMedia,
  } from "../media/media-staging";
  import {
    blankYarnDraft,
    parseStoredYarnDraft,
    validateYarnDraft,
    yarnDraftFromDetail,
    yarnWriteFromDraft,
    type YarnDraft,
  } from "./yarn-editor-state";
  import {
    createYarn,
    deleteYarn,
    deleteYarnPhoto,
    getYarn,
    parseYarnDetail,
    updateYarn,
    uploadYarnPhoto,
    type YarnDetail,
    type YarnWrite,
  } from "./yarn-api";

  type Draft = YarnDraft;
  const blankDraft = blankYarnDraft;

  let {
    yarnId,
  }: {
    yarnId: number | null;
  } = $props();

  let loadState = $state<"loading" | "ready" | "not-found" | "error">(
    "loading",
  );
  let loadedYarn = $state<YarnDetail | null>(null);
  let draft = $state<Draft>(blankDraft());
  let savedSnapshot = $state(JSON.stringify(blankDraft()));
  let expectedUpdatedAt = $state("");
  let conflictYarn = $state<YarnDetail | null>(null);
  let fieldErrors = $state<Record<string, string>>({});
  let serverError = $state("");
  let statusMessage = $state("");
  let loadError = $state("");
  let deleteError = $state("");
  let saving = $state(false);
  let mediaBusy = $state(false);
  let deleting = $state(false);
  let deleteDialog = $state<ConfirmDialog | undefined>(undefined);
  let conflictDialog = $state<ReturnType<typeof ConflictDialog>>();
  let conflictDialogBusy = $state(false);
  let conflictDialogError = $state("");
  let yarnForm = $state<HTMLFormElement | undefined>(undefined);
  let reload = $state(0);
  const route = new RouteSession(() => ({
    resourceId: yarnId,
    userId,
  }));
  /** What an import added to a new yarn: pictures to choose from and where it came from. */
  let importImages = $state<ImportImageChoice[]>([]);
  let importDraftId = $state<number | null>(null);
  let importAi = $state(false);
  let importWarnings = $state<string[]>([]);
  let importBusy = $state(false);
  let queuedPhotos = $state<File[]>([]);
  let createdYarn = $state<YarnDetail | null>(null);
  let photoUploadProgress = $state(0);

  const locale = $derived(session.data?.locale ?? "en");
  const userId = $derived(session.data?.user?.id ?? null);
  const allowExternalImages = $derived(
    importAvailability(session.data?.capabilities).url,
  );
  const resumeDraftId = $derived(
    yarnId === null ? draftIdFromSearch(page.url.search) : null,
  );
  const sharedLink = $derived(
    yarnId === null ? (prefillUrlFromSearch(page.url.search) ?? "") : "",
  );
  const sharedAutoStart = $derived(
    yarnId === null && autoStartFromSearch(page.url.search),
  );
  /** Photo removals and the photo order, which wait for Save. */
  let staged = $state<StagedMedia>(emptyStaged());
  const isDirty = $derived(
    savedSnapshot !== JSON.stringify(draft) ||
      queuedPhotos.length > 0 ||
      hasPendingMedia(loadedYarn?.photos ?? [], staged, () => YARN_GROUP),
  );
  const canManagePhotos = $derived(
    loadedYarn !== null && !isDirty && !saving && !mediaBusy && !deleting,
  );
  /** Removing and reordering only change the form, so a dirty form may do both. */
  const canStagePhotos = $derived(
    loadedYarn !== null && !saving && !mediaBusy && !deleting,
  );
  const saveLabel = $derived(
    saving
      ? t("Saving…", locale)
      : yarnId === null
        ? t("Save yarn", locale)
        : t("Save changes", locale),
  );
  const saveDisabled = $derived(
    (yarnId !== null && !isDirty) ||
      saving ||
      mediaBusy ||
      deleting ||
      conflictYarn !== null,
  );

  function addQueuedPhotos(files: File[]): void {
    const accepted = files.filter((file) => file.type.startsWith("image/"));
    queuedPhotos = [...queuedPhotos, ...accepted];
  }

  function removeQueuedPhoto(file: File): void {
    queuedPhotos = queuedPhotos.filter((candidate) => candidate !== file);
  }

  onMount(() => {
    const unregister = registerPwaUpdateGuard(() => ({
      dirty: isDirty,
      busy:
        loadState === "loading" ||
        saving ||
        mediaBusy ||
        deleting ||
        importBusy,
    }));
    const onKeydown = (event: KeyboardEvent) => {
      if (
        event.defaultPrevented ||
        event.isComposing ||
        event.repeat ||
        !(event.ctrlKey || event.metaKey) ||
        event.altKey ||
        event.shiftKey ||
        event.key.toLowerCase() !== "s" ||
        !yarnForm ||
        loadState !== "ready" ||
        document.querySelector("dialog[open]")
      )
        return;
      event.preventDefault();
      if (!isDirty || saving || mediaBusy || deleting || conflictYarn !== null)
        return;
      yarnForm.requestSubmit();
    };
    window.addEventListener("keydown", onKeydown);
    return () => {
      unregister();
      window.removeEventListener("keydown", onKeydown);
    };
  });

  $effect(() => {
    const id = yarnId;
    const currentUserId = userId;
    reload;
    const generation = route.begin();
    saving = false;
    mediaBusy = false;
    deleting = false;
    staged = emptyStaged();
    deleteError = "";
    untrack(() => deleteDialog?.close());
    untrack(() => conflictDialog?.close());
    conflictDialogBusy = false;
    conflictDialogError = "";
    if (id === null) {
      loadedYarn = null;
      createdYarn = null;
      queuedPhotos = [];
      loadState = "ready";
      loadError = "";
      return () => {
        route.end(generation);
      };
    }
    if (currentUserId === null) {
      loadedYarn = null;
      loadState = "error";
      loadError = t("Sign in to view your yarn.", locale);
      return () => {
        route.end(generation);
      };
    }
    const controller = new AbortController();
    loadState = "loading";
    loadError = "";
    serverError = "";
    conflictYarn = null;
    void getYarn(id, controller.signal)
      .then((result) => {
        if (controller.signal.aborted) return;
        applyLoadedYarn(result);
        loadState = "ready";
      })
      .catch((error: unknown) => {
        if (controller.signal.aborted) return;
        if (error instanceof ApiError && error.status === 404) {
          loadState = "not-found";
          return;
        }
        loadState = "error";
        loadError =
          error instanceof Error
            ? error.message
            : t("The yarn could not be loaded.", locale);
      });
    return () => {
      controller.abort();
      route.end(generation);
    };
  });

  const draftRestore = useDraftRestore<Draft>({
    key: () => (userId === null ? null : draftKey("yarn", userId, yarnId)),
    ready: () => loadState === "ready",
    draft: () => draft,
    isDirty: () => savedSnapshot !== JSON.stringify(draft),
    base: () => loadedYarn?.updated_at ?? null,
    validate: parseStoredYarnDraft,
  });

  function restoreStoredDraft(): void {
    const restored = draftRestore.restore();
    if (!restored) return;
    draft = restored;
    fieldErrors = {};
  }

  let leavePrompt = $state<ReturnType<typeof ConfirmPrompt>>();
  useLeaveGuard({
    isDirty: () => isDirty,
    message: () => t("Leave without saving your yarn changes?", locale),
    ask: (message) => leavePrompt?.ask(message) ?? Promise.resolve(true),
    onLeave: () => draftRestore.clear(),
  });
  useUnloadWarning(() => isDirty);

  function applyLoadedYarn(yarn: YarnDetail) {
    const nextDraft = yarnDraftFromDetail(yarn);
    loadedYarn = yarn;
    staged = emptyStaged();
    draft = nextDraft;
    expectedUpdatedAt = yarn.updated_at;
    savedSnapshot = JSON.stringify(nextDraft);
    fieldErrors = {};
    conflictYarn = null;
  }

  /** Fill the form from a finished import. */
  function applyImport(result: {
    preview: ImportPreview;
    draftId: number | null;
  }): void {
    const editor = yarnImportEditor(result.preview, draft.link);
    draft = {
      ...blankDraft(),
      name: editor.name,
      brand: editor.brand,
      colorway: editor.colorway,
      fiber_content: editor.fiberContent,
      weight_category: editor.weightCategory,
      recommended_needles: editor.recommendedNeedles,
      weight_grams: editor.weightGrams,
      length_meters: editor.lengthMeters,
      description: editor.description,
      notes: editor.notes,
      washingInstructions: editor.washingInstructions,
      washingSymbols: editor.washingSymbols,
      link: editor.link,
    };
    importImages = editor.images;
    importDraftId = result.draftId;
    importAi = result.preview.is_ai_enhanced;
    importWarnings = result.preview.draft.warnings;
    fieldErrors = {};
  }

  const importNotices = $derived(
    importWarnings
      .map((code) => ({ code, message: importWarningMessage(code, locale) }))
      .filter(
        (entry): entry is { code: string; message: string } =>
          entry.message !== null,
      ),
  );

  function makeWrite(): YarnWrite | null {
    fieldErrors = {};
    serverError = "";
    statusMessage = "";
    const errors = validateYarnDraft(draft);
    if (errors.name === "required")
      fieldErrors.name = t("Enter a yarn name.", locale);
    else if (errors.name === "too_long")
      fieldErrors.name = t("Use 256 characters or fewer.", locale);
    if (errors.weight_grams)
      fieldErrors.weight_grams = t(
        "Enter a whole number of zero or more.",
        locale,
      );
    if (errors.length_meters)
      fieldErrors.length_meters = t(
        "Enter a whole number of zero or more.",
        locale,
      );
    if (errors.link)
      fieldErrors.link = t("Enter a complete http or https URL.", locale);
    if (Object.keys(fieldErrors).length > 0) return null;
    const imageUrls =
      yarnId === null && allowExternalImages
        ? importImages
            .filter((image) => image.selected)
            .map((image) => image.url.trim())
            .filter(Boolean)
        : [];
    return yarnWriteFromDraft(draft, {
      isAiEnhanced: loadedYarn?.is_ai_enhanced ?? importAi,
      imageUrls,
    });
  }

  async function submit(event: SubmitEvent) {
    event.preventDefault();
    const currentSession = session.data;
    if (
      !currentSession?.user ||
      saving ||
      mediaBusy ||
      deleting ||
      conflictYarn !== null
    )
      return;
    const id = yarnId;
    const generation = route.generation;
    const value = makeWrite();
    if (!value) {
      await focusFirstValidationError(id, currentSession.user.id, generation);
      if (!isCurrentRoute(id, currentSession.user.id, generation)) return;
      publishFeedback({
        ownerId: currentSession.user.id,
        kind: "error",
        message: t("Check the highlighted fields and try again.", locale),
      });
      return;
    }
    await save(value, expectedUpdatedAt);
  }

  async function save(value: YarnWrite, version: string) {
    const currentSession = session.data;
    if (!currentSession?.user || saving || mediaBusy || deleting) return;
    const id = yarnId;
    const ownerId = currentSession.user.id;
    const generation = route.generation;
    let focusServerErrors = false;
    const importedDraftId = id === null ? importDraftId : null;
    saving = true;
    serverError = "";
    statusMessage = "";
    try {
      const result =
        id === null
          ? (createdYarn ?? (await createYarn(value, currentSession)))
          : await updateYarn(id, value, version, currentSession);
      if (!isCurrentRoute(id, ownerId, generation)) return;
      if (id === null) createdYarn = result;
      // Photo removals and the photo order of the form go out after the yarn itself.
      let savedYarn = result;
      let leftoverMedia = emptyStaged();
      const trashedPhotos: number[] = [];
      let mediaFailed = false;
      const before = loadedYarn;
      if (
        id !== null &&
        before &&
        hasPendingMedia(before.photos, staged, () => YARN_GROUP)
      ) {
        const plan = planMediaSave(
          before.photos,
          [],
          staged,
          new Set(),
          () => YARN_GROUP,
        );
        const settle = async (
          work: () => Promise<unknown>,
          done?: () => void,
          failedWith?: () => void,
        ): Promise<void> => {
          try {
            await work();
            done?.();
          } catch (error) {
            // Already gone on the server: nothing left to do for this one.
            if (error instanceof ApiError && error.status === 404) done?.();
            else {
              mediaFailed = true;
              failedWith?.();
            }
          }
        };
        for (const photoId of plan.deleteImageIds) {
          await settle(
            () => deleteYarnPhoto(id, photoId, currentSession),
            () => trashedPhotos.push(photoId),
            () => leftoverMedia.removedImageIds.push(photoId),
          );
        }
        if (!mediaFailed) {
          for (const order of plan.orders)
            await settle(() =>
              putOrder(yarnPhotoOrderPath(id), order.ids, currentSession),
            );
        }
        if (!isCurrentRoute(id, ownerId, generation)) return;
        if (mediaFailed) leftoverMedia.order = staged.order;
        savedYarn = await getYarn(id);
        if (!isCurrentRoute(id, ownerId, generation)) return;
      }
      applyLoadedYarn(savedYarn);
      staged = leftoverMedia;
      if (mediaFailed) {
        serverError = t(
          "Saved, but some photos could not be removed. Save again to retry.",
          locale,
        );
        publishFeedback({ ownerId, kind: "error", message: serverError });
        return;
      }
      if (id === null && queuedPhotos.length) {
        const attempted = [...queuedPhotos];
        const uploadResult = await uploadSequentially(
          attempted,
          (file) => uploadYarnPhoto(result.id, file, currentSession),
          (progress) => {
            if (isCurrentRoute(id, ownerId, generation))
              photoUploadProgress = progress.current;
          },
          () => !isCurrentRoute(id, ownerId, generation),
        );
        if (!isCurrentRoute(id, ownerId, generation)) return;
        const failed = new Set(uploadResult.failures.map(({ file }) => file));
        queuedPhotos = attempted.filter((file) => failed.has(file));
        photoUploadProgress = 0;
        if (queuedPhotos.length) {
          serverError = t(
            "Some photos could not be uploaded. Save again to retry them.",
            locale,
          );
          publishFeedback({ ownerId, kind: "error", message: serverError });
          return;
        }
      }
      const successMessage =
        id === null
          ? t("Yarn created.", locale)
          : t("Yarn changes saved.", locale);
      if (trashedPhotos.length > 0) {
        const yarnPath = `${resolve("/yarns")}/${result.id}`;
        publishSavedWithRemovals({
          session: currentSession,
          ownerId,
          locale,
          items: trashedPhotos.map((photoId) => ({
            kind: "photo" as const,
            id: photoId,
          })),
          onRestored: () =>
            window.location.pathname === yarnPath
              ? window.location.reload()
              : goto(yarnPath),
        });
      } else {
        publishFeedback({
          ownerId,
          kind: "success",
          message: successMessage,
        });
      }
      // The import is done with: take it off the "Waiting for review" list.
      if (importedDraftId !== null) {
        try {
          await deleteImportDraft(importedDraftId, currentSession);
        } catch {
          // The draft expires on its own.
        }
      }
      if (!isCurrentRoute(id, ownerId, generation)) return;
      await goto(`${resolve("/yarns")}/${result.id}`);
    } catch (error) {
      if (!isCurrentRoute(id, ownerId, generation)) return;
      if (error instanceof ApiError && error.code === "conflict") {
        conflictYarn = null;
        if (error.current) {
          try {
            conflictYarn = parseYarnDetail(error.current);
          } catch {
            conflictYarn = null;
          }
        }
        serverError = t(
          "This yarn changed elsewhere. Your edits are still here.",
          locale,
        );
      } else if (isAccessLost(error)) {
        serverError = t(
          "You no longer have access to this yarn. Your changes are still here.",
          locale,
        );
      } else if (isAccessLowered(error)) {
        serverError = t(
          "You can no longer edit this yarn. Your changes are still here.",
          locale,
        );
      } else if (error instanceof ApiError && error.fields) {
        for (const [field, message] of Object.entries(error.fields)) {
          fieldErrors[field] =
            field === "name"
              ? t("Enter a yarn name.", locale)
              : field === "weight_grams" || field === "length_meters"
                ? t("Enter a whole number of zero or more.", locale)
                : message;
        }
        focusServerErrors = true;
        serverError = error.message;
      } else {
        serverError =
          error instanceof Error
            ? error.message
            : t("The yarn could not be saved.", locale);
      }
      if (serverError && userId === ownerId)
        publishFeedback({ ownerId, kind: "error", message: serverError });
    } finally {
      if (isCurrentRoute(id, ownerId, generation)) saving = false;
    }
    if (focusServerErrors && isCurrentRoute(id, ownerId, generation))
      await focusFirstValidationError(id, ownerId, generation);
  }

  function openDeleteDialog() {
    const currentSession = session.data;
    const currentYarn = loadedYarn;
    if (
      !currentSession?.user ||
      !currentYarn ||
      yarnId !== currentYarn.id ||
      isDirty ||
      saving ||
      mediaBusy ||
      deleting
    )
      return;
    deleteError = "";
    deleteDialog?.showModal();
  }

  async function removeYarn() {
    const currentSession = session.data;
    const currentYarn = loadedYarn;
    const id = yarnId;
    if (
      !currentSession?.user ||
      !currentYarn ||
      id === null ||
      currentYarn.id !== id ||
      isDirty ||
      saving ||
      mediaBusy ||
      deleting
    )
      return;
    const ownerId = currentSession.user.id;
    const generation = route.generation;
    deleting = true;
    deleteError = "";
    try {
      await deleteYarn(id, currentSession);
      if (!isCurrentRoute(id, ownerId, generation)) return;
      publishMovedToTrash({
        session: currentSession,
        ownerId,
        locale,
        kind: "yarn",
        id,
        onRestored: () => goto(resolve("/yarns/[id]", { id: String(id) })),
      });
      untrack(() => deleteDialog?.close());
      await goto(resolve("/yarns"));
    } catch (error) {
      if (!isCurrentRoute(id, ownerId, generation)) return;
      deleteError =
        error instanceof Error
          ? error.message
          : t("The yarn could not be deleted.", locale);
    } finally {
      if (isCurrentRoute(id, ownerId, generation)) deleting = false;
    }
  }

  function isCurrentRoute(
    id: number | null,
    ownerId: number,
    generation: number,
  ): boolean {
    return route.isCurrent(id, ownerId, generation);
  }

  function useLatestValues() {
    if (!conflictYarn || conflictDialogBusy) return;
    conflictDialogError = "";
    conflictDialog?.showModal();
  }

  async function confirmLoadLatestValues() {
    const currentSession = session.data;
    const id = yarnId;
    const conflict = conflictYarn;
    if (!currentSession?.user || id === null || !conflict || conflictDialogBusy)
      return;
    const ownerId = currentSession.user.id;
    const generation = route.generation;
    if (!isCurrentRoute(id, ownerId, generation) || conflictYarn !== conflict)
      return;
    conflictDialogBusy = true;
    conflictDialogError = "";
    try {
      const latest = await getYarn(id);
      if (!isCurrentRoute(id, ownerId, generation) || conflictYarn !== conflict)
        return;
      if (latest.id !== id)
        throw new Error(t("The yarn could not be loaded.", locale));
      applyLoadedYarn(latest);
      serverError = "";
      statusMessage = t("Latest saved version loaded.", locale);
      publishFeedback({ ownerId, kind: "success", message: statusMessage });
      untrack(() => conflictDialog?.close());
    } catch (error) {
      if (!isCurrentRoute(id, ownerId, generation) || conflictYarn !== conflict)
        return;
      conflictDialogError =
        error instanceof Error
          ? error.message
          : t("The yarn could not be loaded.", locale);
    } finally {
      if (isCurrentRoute(id, ownerId, generation)) conflictDialogBusy = false;
    }
  }

  async function reloadAfterMediaChange(id: number, ownerId: number) {
    const generation = route.generation;
    if (!isCurrentRoute(id, ownerId, generation)) return;
    if (isDirty) {
      throw new Error(
        t("Save your yarn changes before editing photos.", locale),
      );
    }
    const currentId = yarnId;
    if (currentId === null || currentId !== id) return;
    const fresh = await getYarn(id);
    if (!isCurrentRoute(id, ownerId, generation)) return;
    if (isDirty) {
      throw new Error(
        t(
          "Your edits changed while the photo was uploading. Save before continuing.",
          locale,
        ),
      );
    }
    applyLoadedYarn(fresh);
  }

  function setDraft(
    field: Exclude<keyof Draft, "washingSymbols">,
    value: string,
  ) {
    draft[field] = value;
    delete fieldErrors[field];
    statusMessage = "";
  }

  function focusFirstValidationError(
    id: number | null,
    ownerId: number,
    generation: number,
  ): Promise<void> {
    return focusInvalidField(
      () => yarnForm,
      () => isCurrentRoute(id, ownerId, generation),
    );
  }

  function fieldId(field: keyof Draft): string {
    return `yarn-${field}`;
  }
</script>

<svelte:head>
  <title
    >Stricknani · {yarnId === null
      ? t("New yarn", locale)
      : t("Edit yarn", locale)}</title
  >
</svelte:head>

{#if loadState === "loading"}
  <main class="form-loading" aria-busy="true" aria-live="polite">
    <p>{t("Loading yarn details…", locale)}</p>
  </main>
{:else if loadState === "not-found"}
  <div class="page-container page-container--standard">
    <ErrorPanel
      kind="yarn-missing"
      seed={String(yarnId)}
      backHref={resolve("/yarns")}
      backLabel={msg("Back to yarns")}
    />
  </div>
{:else if loadState === "error"}
  <section class="form-error" aria-labelledby="form-error-title">
    <h1 id="form-error-title">{loadError}</h1>
    <div class="form-actions">
      <Button
        class="quiet-button"
        variant="secondary"
        icon="reset"
        type="button"
        onclick={() => (reload += 1)}
      >
        {t("Try again", locale)}
      </Button>
      <a
        class="primary-action ui-button ui-button--primary ui-button--md"
        href={resolve("/yarns")}
      >
        {t("Back to yarns", locale)}
      </a>
    </div>
  </section>
{:else if loadedYarn && !mayEdit(loadedYarn.access)}
  <section class="form-error" aria-labelledby="form-readonly-title">
    <h1 id="form-readonly-title">
      {t("You can view this yarn but not edit it.", locale)}
    </h1>
    <div class="form-actions">
      <a
        class="primary-action ui-button ui-button--primary ui-button--md"
        href={`${resolve("/yarns")}/${loadedYarn.id}`}
      >
        {t("Back to the yarn", locale)}
      </a>
    </div>
  </section>
{:else}
  <main
    class="editor page-container page-container--standard"
    aria-labelledby="editor-title"
  >
    <PageHeader
      title={yarnId === null ? t("Add yarn", locale) : t("Edit yarn", locale)}
      titleId="editor-title"
    >
      {#snippet actions()}
        {#if isDirty}<span class="unsaved-pill" role="status">
            {t("Unsaved changes", locale)}
          </span>{/if}
      {/snippet}
    </PageHeader>

    {#if foreignOwner(loadedYarn?.owner, userId)}
      {@const foreign = foreignOwner(loadedYarn?.owner, userId)}
      {#if foreign}
        <ForeignOwnerBanner kind="yarn" owner={foreign} {locale} />
      {/if}
    {/if}

    {#if yarnId === null}
      <NewBanner
        kind="yarn"
        title={t("Add a yarn to your stash", locale)}
        subtitle={t(
          "Tell us what is in the ball and it is ready for your next project.",
          locale,
        )}
      />
      <ImportCard
        target="yarn"
        initialUrl={sharedLink}
        autoStart={sharedAutoStart}
        {resumeDraftId}
        replaceNeedsConfirm={isDirty}
        disabled={saving || createdYarn !== null}
        bind:busy={importBusy}
        onReady={applyImport}
      />
      {#each importNotices as notice (notice.code)}<p
          class="import-notice"
          role="status"
        >
          {notice.message}
          {#if notice.code === "looks_like_pattern_page" && draft.link}
            <a
              href={`${resolve("/projects/new")}${importStartQuery(draft.link)}`}
            >
              {t("New project", locale)}
            </a>
          {/if}
        </p>{/each}
    {/if}

    {#if conflictYarn}
      <section class="conflict-panel" aria-labelledby="conflict-title">
        <h2 id="conflict-title">{t("A newer version was saved", locale)}</h2>
        <p>
          {t(
            "Your draft is unchanged. Compare the latest details, then choose whether to load them or save your draft over that version.",
            locale,
          )}
        </p>
        <div class="latest-summary">
          <strong>{conflictYarn.name}</strong>
          <span>
            {[
              conflictYarn.brand,
              conflictYarn.colorway,
              conflictYarn.weight_category,
            ]
              .filter(Boolean)
              .join(" · ")}
          </span>
          <time datetime={conflictYarn.updated_at}>
            {t("Saved", locale)}
            {new Intl.DateTimeFormat(locale, {
              dateStyle: "medium",
              timeStyle: "short",
            }).format(new Date(conflictYarn.updated_at))}
          </time>
        </div>
        <div class="conflict-actions">
          <Button
            class="quiet-button"
            variant="secondary"
            icon="refresh"
            type="button"
            disabled={saving || mediaBusy || deleting || createdYarn !== null}
            onclick={useLatestValues}
          >
            {t("Load latest values", locale)}
          </Button>
          <Button
            class="primary-action"
            variant="primary"
            icon="save"
            type="button"
            disabled={saving || mediaBusy || deleting || createdYarn !== null}
            onclick={() => {
              const value = makeWrite();
              if (value && conflictYarn)
                void save(value, conflictYarn.updated_at);
            }}
          >
            {saving
              ? t("Saving…", locale)
              : t("Save my draft over latest", locale)}
          </Button>
        </div>
      </section>
    {/if}

    <form
      bind:this={yarnForm}
      class="yarn-form"
      novalidate
      onsubmit={(event) => void submit(event)}
    >
      {#if draftRestore.offer}
        <DraftRestoreBanner
          disabled={saving}
          onrestore={restoreStoredDraft}
          ondiscard={() => draftRestore.discard()}
        />
      {/if}
      <fieldset
        disabled={saving || mediaBusy || deleting || createdYarn !== null}
      >
        <legend>{t("Yarn information", locale)}</legend>
        <div class="field-grid">
          <label class="field wide" for={fieldId("name")}>
            <span>
              <LabelIcon name="yarns" />{t("Yarn name", locale)}
              <b aria-hidden="true">*</b>
            </span>
            <input
              id={fieldId("name")}
              value={draft.name}
              maxlength="256"
              required
              autocomplete="off"
              aria-invalid={Boolean(fieldErrors.name)}
              aria-describedby={fieldErrors.name
                ? `${fieldId("name")}-error`
                : undefined}
              oninput={(event) => setDraft("name", event.currentTarget.value)}
            />
            {#if fieldErrors.name}<small
                id={`${fieldId("name")}-error`}
                class="field-error"
              >
                {fieldErrors.name}
              </small>{/if}
          </label>
          <label class="field wide" for={fieldId("brand")}>
            <span><LabelIcon name="storefront" />{t("Brand", locale)}</span>
            <input
              id={fieldId("brand")}
              value={draft.brand}
              autocomplete="organization"
              oninput={(event) => setDraft("brand", event.currentTarget.value)}
            />
          </label>
          <label class="field" for={fieldId("colorway")}>
            <span><LabelIcon name="palette" />{t("Colorway", locale)}</span>
            <input
              id={fieldId("colorway")}
              value={draft.colorway}
              autocomplete="off"
              oninput={(event) =>
                setDraft("colorway", event.currentTarget.value)}
            />
          </label>
          <label class="field" for={fieldId("dye_lot")}>
            <span><LabelIcon name="palette" />{t("Dye lot", locale)}</span>
            <input
              id={fieldId("dye_lot")}
              value={draft.dye_lot}
              autocomplete="off"
              oninput={(event) =>
                setDraft("dye_lot", event.currentTarget.value)}
            />
          </label>
        </div>
      </fieldset>

      {#if loadedYarn}
        <section class="photo-section" aria-labelledby="yarn-photos-title">
          {#if createdYarn && queuedPhotos.length}
            <h2 id="yarn-photos-title">{t("Photos", locale)}</h2>
            <AddMediaControl
              id="new-yarn-photos"
              {locale}
              camera
              label={t("Add photos", locale)}
              inputLabel={t("Choose yarn photos", locale)}
              disabled={saving ||
                session.data?.capabilities.media_upload !== true}
              onFiles={addQueuedPhotos}
            />
            <QueuedPhotoList
              files={queuedPhotos}
              {locale}
              disabled={saving}
              onRemove={removeQueuedPhoto}
            />
            {#if photoUploadProgress > 0}
              <p class="media-hint" role="status">
                {t("Uploading photos…", locale)}
                {photoUploadProgress}/{queuedPhotos.length}
              </p>
            {/if}
          {:else}
            <YarnPhotoManager
              yarnId={loadedYarn.id}
              photos={loadedYarn.photos}
              {locale}
              canEdit={canManagePhotos}
              canStage={canStagePhotos}
              bind:staged
              onResourceUpdated={reloadAfterMediaChange}
              onMediaBusyChange={(busy, resourceId, ownerId) => {
                if (resourceId === yarnId && ownerId === userId)
                  mediaBusy = busy;
              }}
            />
          {/if}
        </section>
      {:else}
        <section class="photo-placeholder" aria-labelledby="yarn-photos-title">
          <h2 id="yarn-photos-title">{t("Photos", locale)}</h2>
          {#if importImages.length}
            <ImageChoices
              title={t("Photos to add", locale)}
              images={importImages}
              disabled={!allowExternalImages || saving}
              external={allowExternalImages}
              {locale}
            />
          {/if}
          {#if yarnId === null}
            <AddMediaControl
              id="new-yarn-photos"
              {locale}
              camera
              label={t("Add photos", locale)}
              inputLabel={t("Choose yarn photos", locale)}
              disabled={saving ||
                session.data?.capabilities.media_upload !== true}
              onFiles={addQueuedPhotos}
            />
            <QueuedPhotoList
              files={queuedPhotos}
              {locale}
              disabled={saving}
              onRemove={removeQueuedPhoto}
            />
            {#if photoUploadProgress > 0}
              <p class="media-hint" role="status">
                {t("Uploading photos…", locale)}
                {photoUploadProgress}/{queuedPhotos.length}
              </p>
            {/if}
          {:else if !importImages.length}
            <p>
              {t(
                "Save this yarn first. You can add photos as soon as it has been created.",
                locale,
              )}
            </p>
          {/if}
        </section>
      {/if}

      <fieldset
        disabled={saving || mediaBusy || deleting || createdYarn !== null}
      >
        <legend>{t("More yarn details", locale)}</legend>
        <div class="field-grid">
          <label class="field" for={fieldId("fiber_content")}>
            <span><LabelIcon name="leaf" />{t("Fiber content", locale)}</span>
            <input
              id={fieldId("fiber_content")}
              value={draft.fiber_content}
              placeholder={t("For example, 80% wool, 20% nylon", locale)}
              oninput={(event) =>
                setDraft("fiber_content", event.currentTarget.value)}
            />
          </label>
          <label class="field" for={fieldId("weight_category")}>
            <span><LabelIcon name="scales" />{t("Yarn weight", locale)}</span>
            <input
              id={fieldId("weight_category")}
              value={draft.weight_category}
              placeholder={t("For example, DK or fingering", locale)}
              oninput={(event) =>
                setDraft("weight_category", event.currentTarget.value)}
            />
          </label>
          <label class="field" for={fieldId("recommended_needles")}>
            <span>
              <LabelIcon name="needle" />{t("Recommended needles", locale)}
            </span>
            <input
              id={fieldId("recommended_needles")}
              value={draft.recommended_needles}
              oninput={(event) =>
                setDraft("recommended_needles", event.currentTarget.value)}
            />
          </label>
          <label class="field" for={fieldId("weight_grams")}>
            <span>
              <LabelIcon name="scales" />{t("Skein weight in grams", locale)}
            </span>
            <input
              id={fieldId("weight_grams")}
              type="number"
              min="0"
              step="1"
              inputmode="numeric"
              value={draft.weight_grams}
              aria-invalid={Boolean(fieldErrors.weight_grams)}
              aria-describedby={fieldErrors.weight_grams
                ? `${fieldId("weight_grams")}-error`
                : undefined}
              oninput={(event) =>
                setDraft("weight_grams", event.currentTarget.value)}
            />
            {#if fieldErrors.weight_grams}<small
                id={`${fieldId("weight_grams")}-error`}
                class="field-error"
              >
                {fieldErrors.weight_grams}
              </small>{/if}
          </label>
          <label class="field" for={fieldId("length_meters")}>
            <span>
              <LabelIcon name="gauge" />{t("Skein length in meters", locale)}
            </span>
            <input
              id={fieldId("length_meters")}
              type="number"
              min="0"
              step="1"
              inputmode="numeric"
              value={draft.length_meters}
              aria-invalid={Boolean(fieldErrors.length_meters)}
              aria-describedby={fieldErrors.length_meters
                ? `${fieldId("length_meters")}-error`
                : undefined}
              oninput={(event) =>
                setDraft("length_meters", event.currentTarget.value)}
            />
            {#if fieldErrors.length_meters}<small
                id={`${fieldId("length_meters")}-error`}
                class="field-error"
              >
                {fieldErrors.length_meters}
              </small>{/if}
          </label>
        </div>
        <WashingInstructions
          {locale}
          value={draft.washingInstructions}
          symbols={draft.washingSymbols}
          onSymbols={(value) => (draft.washingSymbols = value)}
          onInput={(value) => setDraft("washingInstructions", value)}
        />
      </fieldset>

      <fieldset
        disabled={saving || mediaBusy || deleting || createdYarn !== null}
      >
        <legend>{t("Description and notes", locale)}</legend>
        <div class="field-grid">
          <div class="field wide">
            <span id={`${fieldId("description")}-label`}>
              <LabelIcon name="text-align" />{t("Description", locale)}
            </span>
            <MarkdownEditor
              id={fieldId("description")}
              labelledBy={`${fieldId("description")}-label`}
              {locale}
              rows={4}
              maxlength={20000}
              value={draft.description}
              onInput={(value) => setDraft("description", value)}
            />
          </div>
          <div class="field wide">
            <StickyNoteField
              id={fieldId("notes")}
              label={t("Notes", locale)}
              icon="note"
              rows={4}
              maxlength={20000}
              value={draft.notes}
              onInput={(value) => setDraft("notes", value)}
            />
          </div>
          <div class="field wide">
            <label for={fieldId("link")}>
              <LabelIcon name="link" />{t("Yarn source URL", locale)}
            </label>
            <UrlField
              id={fieldId("link")}
              value={draft.link}
              {locale}
              placeholder="https://"
              invalid={Boolean(fieldErrors.link)}
              describedby={fieldErrors.link
                ? `${fieldId("link")}-error`
                : undefined}
              oninput={(value) => setDraft("link", value)}
            />
            {#if fieldErrors.link}<small
                id={`${fieldId("link")}-error`}
                class="field-error"
              >
                {fieldErrors.link}
              </small>{/if}
          </div>
        </div>
      </fieldset>

      {#if loadedYarn && !canManagePhotos && !mediaBusy && isDirty}
        <p class="media-hint">
          {t(
            "Save your changes to add or edit photos. You can already remove and reorder them.",
            locale,
          )}
        </p>
      {/if}

      <StickyActionBar>
        {#snippet save()}
          <Button
            class="primary-action"
            variant="primary"
            icon={yarnId === null ? "create" : "save"}
            type="submit"
            disabled={saveDisabled}
          >
            {saveLabel}
          </Button>
        {/snippet}
        {#snippet cancel()}
          <a
            class="quiet-button ui-button ui-button--secondary ui-button--md"
            href={yarnId === null
              ? resolve("/yarns")
              : `${resolve("/yarns")}/${yarnId}`}
          >
            <ActionLabel icon="cancel">{t("Cancel", locale)}</ActionLabel>
          </a>
        {/snippet}
        {#snippet status()}
          {#if serverError}
            <span aria-hidden="true" class="action-status action-status--error">
              {serverError}
            </span>
          {:else if statusMessage}
            <span aria-hidden="true" class="action-status">
              {statusMessage}
            </span>
          {:else if isDirty}
            <span class="draft-note">
              {stagedRemovalCount(staged) > 0
                ? t(
                    "Unsaved changes. Removed items go to the trash when you save.",
                    locale,
                  )
                : t("Your edits stay here if saving fails.", locale)}
            </span>
          {:else if yarnId !== null}
            <span class="draft-note" data-testid="saved-state">
              {t("All changes saved", locale)}
            </span>
          {/if}
        {/snippet}
      </StickyActionBar>
    </form>
    {#if loadedYarn && mayManage(loadedYarn.access)}
      <section class="danger-zone" aria-labelledby="yarn-danger-zone-title">
        <div>
          <h2 id="yarn-danger-zone-title">{t("Delete yarn", locale)}</h2>
          <p>
            {t(
              "It moves to the trash and can be restored from there for 90 days.",
              locale,
            )}
          </p>
        </div>
        <Button
          class="danger-button"
          variant="danger-ghost"
          icon="action-delete"
          type="button"
          disabled={isDirty || saving || mediaBusy || deleting}
          onclick={openDeleteDialog}
        >
          {t("Delete yarn", locale)}
        </Button>
      </section>
    {/if}
  </main>
  <ConflictDialog
    bind:this={conflictDialog}
    titleId="load-latest-yarn-title"
    busy={conflictDialogBusy}
    error={conflictDialogError}
    canConfirm={conflictYarn !== null}
    oncancel={() => (conflictDialogError = "")}
    onconfirm={() => void confirmLoadLatestValues()}
  />
  {#if loadedYarn}
    {@const yarnToDelete = loadedYarn}
    <ConfirmDialog
      bind:this={deleteDialog}
      titleId="delete-yarn-title"
      title={t("Delete yarn?", locale)}
      busy={deleting}
    >
      {#snippet children()}
        <p>
          {t("Delete", locale)} <strong>{yarnToDelete.name}</strong>? {t(
            "It moves to the trash and can be restored from there for 90 days.",
            locale,
          )}
        </p>
        {#if deleteError}<p class="error-text" role="alert">
            {deleteError}
          </p>{/if}
      {/snippet}
      {#snippet actions()}
        <Button
          class="quiet-button"
          variant="secondary"
          icon="cancel"
          type="button"
          disabled={deleting}
          onclick={() => {
            deleteError = "";
            untrack(() => deleteDialog?.close());
          }}
        >
          {t("Keep yarn", locale)}
        </Button>
        <Button
          class="danger-button"
          variant="danger"
          icon="action-delete"
          type="button"
          disabled={isDirty || saving || mediaBusy || deleting}
          onclick={() => void removeYarn()}
        >
          {deleting ? t("Deleting…", locale) : t("Delete yarn", locale)}
        </Button>
      {/snippet}
    </ConfirmDialog>
  {/if}
{/if}
<ConfirmPrompt bind:this={leavePrompt} titleId="leave-yarn-title" />

<style>
  .editor,
  .form-error {
    display: grid;
    gap: 1.15rem;
  }

  .photo-placeholder p,
  .media-hint,
  .draft-note {
    margin: 0;
    color: var(--ink-muted);
  }

  .unsaved-pill {
    min-height: 44px;
    align-content: center;
    border-radius: 999px;
    padding: 0.4rem 0.75rem;
    color: var(--accent-strong);
    background: var(--accent-wash);
    font-size: 0.86rem;
    font-weight: 620;
    white-space: nowrap;
  }

  .yarn-form {
    display: grid;
    gap: 1rem;
  }

  fieldset,
  .photo-section,
  .photo-placeholder,
  .conflict-panel {
    min-width: 0;
    border: 1px solid var(--line);
    border-radius: var(--radius-sm);
    padding: clamp(1rem, 3vw, 1.35rem);
    background: var(--surface);
  }

  fieldset:disabled {
    opacity: 0.85;
  }

  legend {
    padding: 0 0.45rem;
    color: var(--ink);
    font-size: 1.16rem;
    font-weight: 650;
  }

  .field-grid {
    display: grid;
    grid-template-columns: repeat(2, minmax(0, 1fr));
    gap: 0.85rem;
  }

  .field {
    display: grid;
    min-width: 0;
    gap: 0.35rem;
    font-size: var(--ui-label-font-size);
    font-weight: var(--ui-label-font-weight);
  }

  .field b {
    color: var(--danger);
  }

  .field input {
    width: 100%;
    min-width: 0;
  }

  .wide {
    grid-column: 1 / -1;
  }

  .field-error {
    color: var(--danger);
    font-size: 0.84rem;
    font-weight: 500;
  }

  .photo-placeholder h2 {
    margin-top: 0;
  }

  .form-actions,
  .conflict-actions {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    gap: 0.6rem;
  }

  .danger-zone {
    display: flex;
    min-width: 0;
    align-items: center;
    justify-content: space-between;
    flex-wrap: wrap;
    gap: 0.75rem;
    border: 1px solid color-mix(in srgb, var(--danger) 45%, var(--line));
    border-radius: var(--radius-sm);
    padding: 1rem;
    background: var(--surface);
  }

  .danger-zone h2,
  .danger-zone p {
    margin: 0;
  }

  .danger-zone p {
    margin-top: 0.35rem;
    color: var(--ink-muted);
  }

  .error-text {
    color: var(--danger);
  }

  .draft-note {
    color: var(--ink-muted);
    font-size: 0.88rem;
  }

  .action-status {
    font-size: 0.88rem;
  }

  .action-status--error {
    color: var(--danger);
  }

  .conflict-panel {
    border: 1px solid var(--line);
    border-radius: var(--radius-sm);
    padding: 0.9rem 1rem;
    background: var(--surface);
  }

  .conflict-panel h2 {
    margin: 0 0 0.5rem;
    font-size: 1.15rem;
  }

  .conflict-panel > p {
    max-width: 60ch;
    margin-top: 0;
    color: var(--ink-muted);
  }

  .latest-summary {
    display: grid;
    gap: 0.2rem;
    border-left: 3px solid var(--accent);
    padding: 0.65rem 0.8rem;
    margin-bottom: 0.8rem;
    background: var(--surface-raised);
  }

  .latest-summary span,
  .latest-summary time {
    color: var(--ink-muted);
    font-size: 0.9rem;
  }

  .form-loading {
    min-height: 14rem;
    align-content: center;
    color: var(--ink-muted);
    text-align: center;
  }

  .form-error {
    color: var(--danger);
  }

  @media (max-width: 640px) {
    .field-grid {
      grid-template-columns: minmax(0, 1fr);
    }

    .wide {
      grid-column: auto;
    }

    .conflict-actions {
      display: grid;
      grid-template-columns: 1fr 1fr;
    }

    .conflict-actions > :global(.ui-button) {
      width: 100%;
    }

    .danger-zone {
      align-items: stretch;
    }

    .danger-zone > :global(.ui-button) {
      width: 100%;
    }
  }

  @media (max-width: 420px) {
    .conflict-actions {
      grid-template-columns: minmax(0, 1fr);
    }
  }
  .import-notice {
    margin: 0;
    padding: 0.75rem 0.9rem;
    border-left: 3px solid var(--accent);
    border-radius: var(--radius-xs);
    background: var(--surface-raised);
  }

  .import-notice a {
    color: var(--accent-strong);
    font-weight: 650;
  }

  /* Text fields keep 16px type (no iOS zoom) and a 44px target even when a
     parent sets a smaller font size. */
  input:not([type="checkbox"]):not([type="file"]) {
    min-height: var(--control-height, 44px);
    font-size: var(--input-font-size, 1rem);
  }

  /* A disabled Save keeps readable text: muted ink on a quiet surface, not a
     faded accent. */
  .editor :global(.sticky-action-bar .ui-button--primary:disabled) {
    border-color: var(--line);
    color: var(--ink-muted);
    background: var(--surface-raised);
    opacity: 1;
  }

  /* Phone: the save bar is one compact row (status, Save, Cancel) so the form
     keeps its height above the bottom navigation. */
  @media (max-width: 760px) {
    .editor :global(.sticky-action-bar) {
      flex-wrap: nowrap;
      gap: 0.5rem 0.75rem;
      padding-block: 0.5rem;
    }

    .editor :global(.sticky-action-bar__status) {
      display: -webkit-box;
      flex: 1 1 0;
      overflow: hidden;
      font-size: 0.82rem;
      line-height: 1.25;
      -webkit-box-orient: vertical;
      -webkit-line-clamp: 2;
      line-clamp: 2;
    }

    .editor :global(.sticky-action-bar__actions) {
      flex: 0 0 auto;
      flex-wrap: nowrap;
      gap: 0.5rem;
    }

    .editor :global(.sticky-action-bar__actions .ui-button) {
      padding-inline: 0.85rem;
    }
  }

  /* Phone: sections are plain blocks on the page, not cards inside the page
     card, so fields start at the page margin like the lists do. */
  @media (max-width: 760px) {
    fieldset,
    .photo-section,
    .photo-placeholder {
      border: 0;
      border-top: 1px solid var(--line);
      border-radius: 0;
      padding: 1rem 0 0;
      background: transparent;
    }

    legend {
      padding: 0;
    }
  }
</style>
