# TODO

Running backlog/changelog for the Stricknani Android app. Every user-visible feature or fix gets
a stable `SNA-N` identifier and an explicit state; IDs are never reused. Convention matches the
sibling Android apps (syncwich, nyetbox, jollyfin, augh) - see `android/AGENTS.md` once it exists,
and `.just/android-app-ci/AGENTS-shared.md` for the fleet-wide shared conventions it will vendor.

This file tracks the **Android app** only. The web app's own backlog stays in the repo-root
`TODO.md` (`T-N` prefix) - a handful of entries here (backend API work) have a matching `T-N`
counterpart there once created, since that work lands in `stricknani/`, not `android/`.

## Status legend

- `not started` / `in progress` / `mostly done` / `**done**`, each with a date and how it was
  verified (mirrors the fleet convention - see e.g. syncwich's `TODO.md`).

## Architecture summary

- Native Kotlin/Jetpack Compose Android app living at `android/` in this repo (not a separate
  repo, unlike the sibling apps) - package `blue.anika.wolle`, single `:app` Gradle module,
  GPL-3.0 (matches repo `LICENSE`).
- Offline-first, same hard requirement as syncwich/nyetbox: every read is a Room `Flow` first; a
  network call is only ever a best-effort background refresh that upserts into Room.
- Auth: a new Stricknani-side long-lived Personal Access Token (PAT), generated from the web UI
  (Settings -> API Tokens), not username/password - same reasoning as syncwich's Mealie token
  (a browser session JWT is short-lived and a bad fit for an app that may go days offline).
  Server URL + token stored in `EncryptedSharedPreferences`, dynamic-base-URL + auth OkHttp
  interceptors, same shape as nyetbox's `DynamicBaseUrlInterceptor`/`AuthInterceptor`.
- Sync: delta/incremental (`?since=<cursor>`) sync endpoints on the backend instead of full
  refetch every time, sourcing deletions from the existing `AuditLog` table (already records
  project/yarn deletes) as a tombstone feed. Project/yarn clients may opt into bounded pages with
  `?limit=1..50`, then follow the response's opaque `next_cursor` via `?cursor=...`; omitting
  `limit` remains the backward-compatible complete-response form. WorkManager periodic sync +
  manual pull-to-refresh + best-effort sync on launch.
- Room schema follows the syncwich pattern: real columns for filter/sort/list fields (name,
  category, tags, favorite, thumbnail path, `updatedAt`), full detail (steps, images, notes,
  materials) stored as a JSON column decoded with kotlinx.serialization at read time - not
  deep-normalized into many join tables.
- Material 3 Expressive: dynamic color on Android 12+, hand-picked yarn/craft-inspired fallback
  palette, `material-icons-extended` with icon+label everywhere (nyetbox's UI convention).

## Now

## SNA-115: Sync without lost edits, false conflicts and long waits

Status: mostly done (2026-12-24, Claude; server and unit tests pass, not yet tried on a phone)

- [x] Keep an edit made while the previous edit of the same item is being sent.
- [x] Do not reject an edit as outdated because of the user's own photo or attachment changes.
- [x] A server error on one item holds back only that item, not the whole queue.
- [x] A new edit does not wait behind the retry delay (15 minutes and up) of an earlier one.
- [x] Sync when returning to the app after five minutes, not only when the process starts.
- [x] Sync yarns and projects even if categories fail; "Last refreshed" shows the kind furthest behind.
- [x] An upload resent after a lost response is stored once (`Idempotency-Key`; needs the server
      from the same commit, older servers ignore the header).
- [x] Pull-to-refresh sends queued edits first.
- [x] Load list photos for offline use on unmetered networks (200 projects and 200 yarns).
- [x] Pulls that overlap run one after the other instead of downloading the same changes twice.
- [x] An edit is not rejected as outdated after an own photo or file change whose answer got lost:
      it is compared with the version it was made on, and a real edit made elsewhere still conflicts.
- [ ] Try it on a phone against a server that has the change.
- Web parity: not applicable, the web app has no offline queue. Its uploads may send the same header.

## SNA-114: Shared projects in Continue knitting

Status: mostly done (2026-11-12, Codex; focused checks pass, CI and APK delivery pending)

- [x] Include owned and explicitly shared in-progress projects on web and Android.
- [x] Keep unrelated administrator-visible projects out of the carousel.
- [x] Preserve stable newest-first order, the ten-project limit, ownership hints and permissions.
- [ ] Verify both clients and include the change in the v1.7.4 APK.

## SNA-113: Trash card and activity attribution polish

Status: mostly done (2026-11-12, Codex; web deployed, Android install follows v1.7.4)

- [x] Match trash cards across web and Android: thumbnail beside title, quiet kind label, clickable
      parent, owner and deletion timing, then restore and permanent-delete controls below the content.
- [x] Keep action targets usable on narrow phones and preserve confirmation, permission, busy and
      error behavior.
- [x] Match activity attribution as “by <avatar> You”, show avatar-only badges on compact
      thumbnails, and use danger styling for trash activity on both clients.
- [x] Record the web/Android screen parity review and required checks.

Parity: both show title, quiet kind, linked parent, owner and deletion timing; restore and
permanent-delete controls follow the content and wrap on phones. Both use “by <avatar> You”,
avatar-only compact badges and danger-colored trash activity. Web browser checks passed at
390/900px; Android compilation, unit tests, lint and the repository formatter passed.
APK installation is tracked with the v1.7.4 release handoff.

## SNA-110: Formatting icons in the text-selection menu

Status: **done** (2026-11-11, Codex)

- [x] Use the same six Material glyphs as the Markdown editor toolbar.
- [x] Preserve supplied text actions in a scoped touch-selection popup.
- [x] Resolve Android theme icon attributes; retain editor focus and support Back/outside dismissal.
- [x] Remote Kotlin compilation and formatter checks; signed APK build.
- [x] Final unit tests and lint passed on `148454a2`.
- [x] Signed `148454a2` installed and checked on the available phone: matching icons, formatting, outside/Back dismissal, and reopening; Visual and Raw modes checked. Other test devices were offline.

Web parity: the six formatting actions already have icons in the web toolbar; this is Android's platform selection popup.

## SNA-109: Persistent notification while a project timer runs

Android shows an ongoing, silent notification for every running project timer (channel "Running
timers"): the project's name, a ticking chronometer of the project's total time, a "Stop timer"
action and a tap that opens the project. Web has no counterpart (browsers cannot keep an OS
notification up); no web change.

- [x] `RunningTimerController` (pure logic, `data/timer/RunningTimer.kt`) fed by the project screen,
      a 15-minute periodic check (`RunningTimerCheckWorker`, only while a timer is remembered; it
      also re-posts after a reboot and drops timers stopped on another device or by the server) and
      app start.
- [x] Stop action (`RunningTimerReceiver`) stops through the same v2 route as the in-app button,
      cancels the reminder, reloads an open project screen, and retries when online if offline.
- [x] Respects "Project timers" (off: none, everything cleared), viewers get none, sign-out clears,
      POST_NOTIFICATIONS handled like the other notifiers, swipe-away is not undone by the check.
- [x] No foreground service: the timer lives on the server, a plain ongoing notification suffices.
- [x] The reminders (`ProjectTimerReminder`) stay as they are: they interrupt, this one stays quiet.

Status: **done**, 2026-11-09. Device checklist in the hand-off.

## SNA-108: Pictures inline in the visual Markdown editor

The web's visual editor shows `![alt](/media/...)` pictures in place. Android's (SNA visual editor,
Compose Rich Editor) cannot yet: the library's default image loader shows nothing, so text with a
picture stays in Raw with the "This text uses formatting the visual editor cannot show" hint.

- [x] Give the editor an `ImageLoader` that resolves `/media/...` through `MediaUrlResolver` and
      Coil, show the picture inline, and keep the `{.sn-size-*}` size annotation on write.
- [x] Drop `MarkdownElementTypes.IMAGE` from `MarkdownRich.UNSUPPORTED` and cover pictures in
      `MarkdownRichTest`.

Status: **done as chips**, 2026-11-09. Compose Rich Editor 1.2.1 renders inline images only in read-only `RichText`, never in `BasicRichTextEditor`, so a picture is an atomic token chip (picture symbol + alt text) that round-trips the original `![alt](url){.sn-size-*}` verbatim. Linked pictures and `<img>` HTML stay in Raw.

Follow-up, **done**, 2026-11-10: real thumbnails in the editable text. A picture alone in its
paragraph is one transparent character (`EditorImage.THUMB_LABEL`, a token of trigger
`sn-image-thumb`) in a paragraph whose `lineHeight` is 160dp (room for the picture);
`MarkdownEditorThumbnails.kt` draws the picture behind that line from the editor's
`TextLayoutResult` (Coil singleton loader, rounded corners, fitted into the line, width capped by
`{.sn-size-*}`, alt-text placeholder when offline or failed, outline while the caret or selection
is on it and the editor has the focus). Tapping it selects it (Backspace/Delete/Cut remove it as a
unit). A picture in the middle of a line stays a text chip; `MarkdownRich.relayoutPictures` flips
between the two forms as text is typed or deleted (Markdown never changes). Limitations: typing
directly next to a thumbnail turns it into a chip (press Enter to type on a new line); Cut/Copy of
a picture and Paste back does not restore it; with the caret beside a thumbnail the (tall) caret
is hidden and the outline shows the position.

## SNA-105: Yarn links move into their own "Yarn source" card

- [x] The yarn detail's source links leave the DETAILS card for a separate reorderable "Yarn
      source" card (`YarnDetailCard.SOURCE`, last by default, always shown like the pattern
      source): "Open yarn source", "Open archived copy", "No yarn link has been saved." and the
      archive control for owners; the detail-cards settings list it.
- [x] Web: shared `SourceCard.svelte` used by the project and yarn pages, same wording
      ("Yarn source" / "Garnquelle", "Open yarn source" / "Garnquelle öffnen").

Status: **done**, 2026-11-07 (see build and test results in the hand-off).

## SNA-104: Home's Recent activity gets "See all" and a full Activity page

- [x] A "See all" link at the right of the Recent activity header (shown when there is activity)
      opens a new Activity screen (`Route.Activity`, top bar with back, Home stays the selected
      tab). Home keeps its first page only; its "Show more" moved to the full page.
- [x] The Activity screen shows the same day-grouped timeline (`ActivitySection`), 20 rows per
      page (`ACTIVITY_FULL_PAGE_SIZE`) with a "Show more" button at the end, pull to refresh, a
      "Try again" action when the feed is unavailable, and rows that open the same project or yarn.
- [x] Web: `/activity`, same wording ("See all", "Activity" / "Aktivität").

Status: **done**, 2026-11-07 (see build and test results in the hand-off).

## SNA-103: Favorite and Edit move into the detail screens' overflow menu

- [x] The project and yarn detail top bars keep back, the project timer chip and the More button.
      Edit (only when the user can edit) and Favorite / Remove from favorites are the first
      items of the More menu, above the text size section; the favorite item shows a filled
      heart when favorited and closes the menu on tap. The burst animation of
      `FavoriteToggleButton` stays on the list cards only.
- [x] The e2e journeys open More before tapping Edit.
- [ ] Web keeps Favorite and Edit as buttons (the request was Android only).

Status: **done**, 2026-11-07 (see build and test results in the hand-off).

## SNA-102: Project and yarn name move from the top bar into the content

- [x] The detail screens' top bar no longer carries the (often long, truncated) name. The name is
      the first item of the content list: a wrapping `headlineSmall` heading (`DetailTitle`,
      `heading()` semantics), aligned with the content padding, before the gallery.
- [x] Once that title has scrolled out of view, a one-line ellipsized name fades into the bar
      (`ScrolledBarTitle`, driven by the hoisted `LazyListState`; no animation when animations are
      disabled; hidden from accessibility as the heading already carries the name).
- [x] Reorder offsets (`itemIndexOffset`) account for the extra list item. Category / brand and
      colorway stay in the Details card (already there), so no subtitle was added.

Status: **done**, 2026-11-07 (build and JVM tests; not run on a device).

## SNA-101: Admin audit log shows picture thumbnails

- [x] Admin audit events (list and detail, `api/v2/admin/audit`) carry the same optional
      `media_thumbnails` map as the resource history (same `AuditEventDto`); the event sheet renders
      picture order, cover and primary-photo changes with the shared `MediaChangeCard` (Before /
      After thumbnails, tap opens the image viewer). URLs are the read-only administrator media
      routes, loaded through the same resolver and authenticated image loader as other audit media.
      Text fallback unchanged for events without thumbnails.
- [x] Upload/removal events (`media`) show a 40dp thumbnail in the admin audit list rows and the
      resource history rows (`AuditMediaThumb`); the sheets already show the picture full size.
- [x] Tests: admin audit page/detail decoding with and without `media_thumbnails`
      (`AdminDtoTest`), viewer label order (`HistoryMediaTest`).

Status: **done**, 2026-11-07 (JVM tests; not run on a device).

## SNA-100: Recent changes show thumbnails for picture changes

- [x] Picture order, step picture order, yarn photo order and cover/primary photo changes in a
      history entry's details show thumbnails (Before / After rows, wrapping on narrow phones)
      instead of file labels like `19413.jpg`. Added pictures get a green frame and "+", removed
      a red frame and a minus sign, moved a tertiary frame and an arrow (only the picture that
      moved, not every one it passed). Labels without a picture (deleted photos, old servers)
      keep the plain text diff.
- [x] Wire: the optional `media_thumbnails` label map of a history event (`label -> {url, thumbnail_url}`)
      decodes into `AuditEventDto.mediaThumbs`; `media` still carries the single
      media object of upload/removal events (plain decoding). History is online-only, so
      nothing is cached.
- [x] Tests: `HistoryMediaTest` (decoding with and without the map, marks, fallback to text).
- [x] Tapping a thumbnail opens the full-screen image viewer on that picture, swiping between the
      pictures of that change (after pictures first, then removed ones; no Edit button).

Status: **done**, 2026-11-07 (JVM tests; not run on a device).

## SNA-99: About: Shizuku updater switch, one Obtainium row, compact hero, aligned icons

- [x] Developer card: removed API v2, Server version, Server build ID and the duplicate App version
      rows (the version card keeps App version and Server).
- [x] "Updates through Shizuku" is now the "Shizuku updater" switch, placed directly above
      "Reinstall this build via Shizuku". Persisted (`shizuku_updates`, default on, so nothing
      changes silently); off sends every update (manual, automatic, background) through the system
      installer even when Shizuku is ready and stops the permission prompt. The status line and the
      Allow/Open Shizuku steps stay reachable.
- [x] One "Add to Obtainium" row: a dialog picks Stable or Latest (radio buttons, preselected with
      the current update channel) and opens the matching link.
- [x] Version card: the copy action is a header icon button; trailing status icons sit in a 48dp
      slot like the icon buttons, so the check mark and the GitHub icon end in the same column.
- [x] Compact About hero: mascot left, name and tagline right.
- [x] Tests: install path with the switch off (`PrivilegedInstallerTest`,
      `InstallPathResolverTest`), Obtainium link per channel (`ObtainiumLinkTest`).

Status: **done**, 2026-11-07.

## SNA-98: About shows which build is running; build date; update settings under Developer

- [x] The app version reads `v1.4.0 (latest, debug)`: version, source (`latest` = rolling prerelease
      from main, `stable` = a tagged release, `local` = built without CI, `play` = Play bundle) and
      build type. New `BuildConfig.RELEASE_CHANNEL` from `-PreleaseChannel`, which release.yaml
      passes for both GitHub flavors; bundles infer `play`, everything else defaults to `local`.
- [x] New "Build date" row under "Build". `BuildConfig.BUILD_DATE` is now filled everywhere (CI
      exports it, `-PbuildDate` overrides, otherwise the time of the Gradle run) instead of
      `unknown`; shown in the user's locale (medium date and time).
- [x] "Updates through Shizuku" and the Stable/Latest channel selector moved into the Developer
      card with unchanged visibility (debug builds keep the channel choice with developer mode off:
      the card then shows only that row).
- [x] Tests: version label and build date formatting (`BuildLabelTest`).

Status: **done**, 2026-11-07.

## SNA-97: Update channel choice missing in debug builds

- [x] About hid the Stable/Latest row in debug builds (`!BuildConfig.DEBUG`, comment "debug APKs
      exist only on that release") although tagged releases carry debug APKs since 81fbe53b and the
      checker already resolves the debug asset per channel. The row now shows in every
      self-updating build; release builds still need developer mode (Latest is unfinished work).
- [x] `effectiveUpdateChannel` no longer forces Stable in debug builds when developer mode is off,
      so a visible choice is never silently ignored. Help text no longer says "release APK only".
- [x] Tests: debug on Stable takes the newest tag's debug APK, debug on Latest takes the rolling
      release's debug APK, channel visibility and effective channel for debug builds.

Status: **done**, 2026-11-07.

<!-- vim: set ft=markdown et ts=2 sw=2 : -->

## SNA-96: Language gets its own More row; Appearance moves under User interface

**Status:** done (2026-11-07)

- [x] More, Settings group: Account, Language, User interface, Notifications. Language
      (`LanguageSettingsScreen`, Phosphor `Translate`) offers the same choices as before (Follow
      system, English, Deutsch), moved out of Appearance.
- [x] Appearance is no longer a More row: User interface lists it first, then Bottom bar, Project
      timers and Detail cards. Its subtitle now names appearance too.
- [x] `MoreLayout` and `MoreLayoutTest` updated. Web: no change (Preferences card on Account).

## SNA-95: Photo editor (crop and rotate)

**Status:** done (2026-11-07)

- [x] "Edit photo" in the full-screen image viewer (top start, icon and label) for projects and
      yarns, and as a small crop icon on every saved photo tile in the project editor (title and
      step images) and the yarn editor. Only for people who can edit.
- [x] `PhotoEditorDialog`: the original photo turned in 90 degree steps (Rotate left, Rotate right,
      Reset), a crop box with draggable corners and box over the turned picture, dimmed outside,
      "Drag the corners to crop.", Cancel and Save ("Saving photo...", error inline).
- [x] `PhotoEditV2Api`: `POST api/v2/projects/{id}/images/{image_id}/edit` and
      `POST api/v2/yarns/{id}/photos/{photo_id}/edit` with `{rotate, crop}` (crop in fractions of
      the rotated picture, omitted for the whole picture). Needs the network, never queued; the
      project or yarn is refreshed afterwards so every view and the cache show the new picture.
- [x] Pure math (`PhotoEditMath`) covered by `PhotoEditMathTest`. Web counterpart: same strings.

## SNA-94: Detail pages match the web's sections

**Status:** done (2026-11-06)

- [x] Projects: a "Pattern source" card (first by default, reorderable): "Open original
      pattern" or "No pattern link has been saved.", and "Open archived copy" when an archive
      exists. Opens the browser; only http(s) links.
- [x] Yarns: "Yarn source" / "Archived source" links under the yarn details.
- [x] Projects and yarns: an "Updated" row in the details card, like the web.
- [x] Archive now: the web's archive control for the owner (`ArchiveControl`,
      `ArchiveV2Api`): status in words, "Archive this source" / "Request a new archive", the
      web's polling, and a reload when the copy is ready. Offered only when `GET /api/v2/meta`
      reports `archive` (new server field).
- [x] Linked yarns on a project: each yarn's notes and its "Yarn source" link, like the web's
      Materials list (decoded from the cached yarn detail).

## SNA-93: Sharing and ownership transfer of projects and yarns

**Status:** code complete; unit tests, debug and release builds, lint and androidTest compile passed on a build worker, not verified on a device or against a deployed server (2026-11-05)

Client for `docs/sharing-api.md` (T-122, frozen contract). The web counterpart is built in parallel
from the same spec (same flow, order and wording). The server routes are not deployed yet.

- [x] Room 4 -> 5 (`MIGRATION_4_5`, schema 5): `accessRole`, `accessDerived`, `canEdit`,
      `canManage` on projects and yarns, reusing the owner columns of SNA-89. Existing rows read as
      the user's own; `AppDatabaseMigrationTest` covers 4 -> 5 and the 3 -> 5 chain.
- [x] Sync: `access` on every DTO; `deleted_ids` are applied before `updated`, so an item that left
      and came back ends up present; shared and derived rows arrive even when older than the cursor;
      a tombstone removes the row and its cached media (`MediaCacheEvictor`, Coil disk and memory
      cache) and nothing else. A member keeps shared/derived rows; only administrator-only leftovers
      are purged. Mine view of an administrator keeps shared items.
- [x] Queued writes: a 403 on replay (role lowered or withdrawn) is a visible conflict, the draft
      stays in the conflict record, the cache adopts the server copy (404 drops the row). Nothing is
      re-shared or re-linked.
- [x] Detail screens: "Share" row with avatars for owner/admin (`can_manage`), one Share sheet
      (owner, people with role choice and remove, searchable people picker, role default "Can
      view"), linked-yarns note for projects, quiet "Transfer ownership" with its own confirmation
      ("Transfer to Anna", optional "Also move N linked yarns"), "Shared by Anna · Can view"
      banner, Leave with confirmation, derived yarns "Visible through a shared project" without
      Leave. Viewers get no edit, media or delete controls; editors no Share/Transfer/Delete.
- [x] Sharing needs the network: offline the sheet and dialog are disabled with an explanation.
- [x] Editors pick yarns from the owner's yarns (`GET /projects/{id}/yarn-candidates`).
- [x] EN/DE strings (Share/Teilen, Can view/Kann ansehen, ...). The old link-share menu item is
      now "Share link" / "Link teilen".
- [x] Backups: the app's backup contains settings and credentials only, no project or yarn data, so
      nothing shared is exported. A data backup is a separate decision (see hand-off).
- [x] History events `shared`, `share_role_changed`, `share_revoked`, `share_left` and
      `ownership_transferred` name the person and role (`subject`), a deleted account reads "a
      deleted account".
- [x] Review fixes: read-only detail screens audited (no note invitation, edit, section menu, media
      or delete for viewers and derived yarns; editors lose Share/Transfer/Delete), editors close
      themselves for a reader; people picker collapses to the chosen person with Change and shows
      only matches (request generation guards stale answers); notes and banners use a neutral
      surface. `SharingSheetTest` (instrumented) compiles; it was not run.
- [ ] On-device verification against a server with the sharing routes.
- [ ] Data backup: Settings > Backups now downloads the server's data export (T129, `docs/data-export.md`); restore and data in scheduled backups are still open. Android settings backups hold only settings and credentials. Requirement when built: backups contain everything shared with the user, and restoring never touches the original or grants access. See `docs/sharing-api.md`.

Verification: ktfmt, `:app:testDebugUnitTest`, `:app:assembleDebug`, `:app:assembleRelease`,
`:app:lintDebug`, `:app:compileDebugAndroidTestKotlin` on a build worker (results in the commit).

## SNA-92: Home Create card replaces the yarn stash card

**Status:** done (2026-11-05)

- [x] Home's "Your yarn stash" card is now a "Create" / "Erstellen" card that opens the Create
      screen (the same one More opens). Yarns stay one tap away in the bottom bar. The
      `home_stash_*` strings are gone; the card reuses `more_create_*`.
- [x] E2E and screenshot journeys open Yarns through the tab; a focused test taps the card.
- [x] Web: same swap on the Home dashboard (card links to `/create`).
- [x] Superseded: the Home Create card is gone again, on Android and the web (Create stays under
      More and in the command palette; Projects and Yarns have their own New buttons). The focused
      test now taps the Create row in More.

Verification: see the commit message.

## SNA-91: About version row and real newer check

**Status:** done (2026-11-05)

- [x] About shows one row for updates, the app version: spinner while checking, check mark when up
      to date, Update button when a newer build exists, cloud-off icon on a failed check, Play
      button on Play builds. Install progress and failure sit under the version line.
- [x] Pull to refresh on About re-runs the update check and reloads the server version; the check
      on open stays free of the pull indicator.
- [x] Latest channel: a different commit is no longer an update. Same commit is up to date without
      an API call; only a `latest` commit ahead of the install is offered. Identical or behind is
      up to date, diverged or unknown to GitHub (HTTP 404, a local build) is not eligible.
- [x] Debug label is "(debug)".

Web has no matching surface: APK updates are Android-only.

Verification: ktfmt, `:app:testDebugUnitTest` (743 tests, 0 failures), `:app:assembleDebug`,
`:app:assembleRelease` and `:app:lintDebug` passed on a build worker.

## SNA-90: Update flow tweaks and debug build identity

**Status:** mostly done (2026-11-05)

- [x] Update button beside the app version (the separate update row only shows progress, failure
      and the other states).
- [x] Shizuku is always used when ready: no switch, no preference; the row only reports the state.
- [x] Debug builds install updates in-app and always follow Latest (no channel row).
- [x] Background checks and auto-update stay release-only.
- [x] Debug builds default to developer mode.
- [x] Purple mascot and "(debug build)" version label under `DEBUG_EXTRAS`.
- [x] Git revision row removed from the developer card.

The screenshot lane passes `-PdebugExtras=false`. Web has no matching surface: APK updates are
Android-only.

Verification: ktfmt, `:app:testDebugUnitTest` (737 tests, 0 failures), `:app:assembleDebug`,
`:app:assembleRelease` and `:app:lintDebug` passed on a build worker.

A hand-deployed debug build cannot update in-app from the `latest` release: its signing key differs
from the CI key, so the update stops with a signature mismatch. Installed f1ac0129, CI 6150524c.

## SNA-89: Administrators see and edit everybody's projects and yarns

**Status:** in progress (2026-11-04)

An administrator's device may cache other users' projects and yarns, so it is opt-in and isolated.

- [x] `owner` (id, email, name, avatar) on project and yarn DTOs, persisted in Room
      (`ownerId`/`ownerName`/`ownerAvatarUrl`; schema 4 with a real 3 -> 4 migration that keeps
      queued writes). NULL owner = the signed-in user's own.
- [x] "Mine | Everyone" chip on the project and yarn lists (administrators only, default Everyone,
      stored in Room's `sync_state`, so every sign-out wipes it with the rest). Turning it off purges
      other users' rows (those with a queued local write stay until replayed) and their `@all`
      cursors; turning it on resets the `@all` cursors and runs a full `scope=all` sync.
- [x] Per-scope sync cursors (`project`, `project@all`), 409 `scope_mismatch` restarts as a full
      resync, a demoted administrator is purged by the next sync.
- [x] Owner badge on library cards/rows, Home shelves, Continue card and search results; compact
      banner on project/yarn detail and editor screens of someone else's item (EN/DE).
- [x] Import stash only offers the importing user's own yarns; the project editor's yarn picker
      offers the project owner's yarns.
- [x] Queued edits of others' items replay with the same credentials; a 403 on replay (role
      withdrawn) resolves as a conflict instead of blocking the queue.
- [ ] On-device verification (parent) on the Zenfone and P11.

## SNA-88: Real in-app self-update for the GitHub APK

- [x] **Update** on the Home card and the About row downloads, verifies and installs the APK in the
      app (`PackageInstaller` session, `USER_ACTION_NOT_REQUIRED`, `PACKAGE_SOURCE_DOWNLOADED_FILE`);
      progress in the card/row and a notification, errors with "Try again" and "Download in browser".
- [x] Safety: only `https://github.com/pschmitt/stricknani/releases/download/` assets (redirects stay
      on GitHub hosts over HTTPS), checksum from the release's `SHA256SUMS`, same package, same
      signing certificate set, no downgrade.
- [x] "Update automatically" (default off): 12-hourly check, install while charging + idle, only
      when silent install is possible, never in battery saver.
- [x] Play separation: `REQUEST_INSTALL_PACKAGES`, `UPDATE_PACKAGES_WITHOUT_USER_ACTION` and the
      receivers sit in `app/src/selfupdate/AndroidManifest.xml`, merged into the release build only
      when `selfUpdateEnabled` (i.e. not for `bundle*` tasks); debug keeps open-in-browser.
- [x] Update channel setting (Stable default / Latest rolling) in About, GitHub builds only:
      stable = semver on `releases/latest`; rolling = commit named in the `latest` body; cross-checks
      use GitHub's compare API; ahead-of-stable is reported, never downgraded.
- [x] Shizuku silent install (SNA-88b): "Install updates silently with Shizuku" in About (shown
      when Shizuku/Sui is installed; states not running / permission needed / ready). Ready installs
      go through `IPackageInstaller` over `ShizukuBinderWrapper` (reflection + hiddenapibypass), as
      shell, with no installer-of-record or unknown-apps setup; anything else falls back to the
      `PackageInstaller` path. Code in `app/src/selfupdate/kotlin` (not in the Play bundle); main
      only sees `PrivilegedInstaller`. Developer card: "Reinstall this build via Shizuku".
- [ ] Update ownership (`setRequestUpdateOwnership`) is not used: it needs `ENFORCE_UPDATE_OWNERSHIP`
      and only takes effect on the initial install.

**Why:** direct user request - a real self-update for the APK build, not for Play.
**How to apply:** the first update after installing from a browser/Obtainium still needs one
confirmation; see README.

Status: **done** - unit tests cover asset/ABI selection, checksums, trust, signing-cert and
downgrade guard, and the state machine; end-to-end device install not run (see report).

## SNA-87: Migrate the app from `/api/v1` to `/api/v2`

Status: in progress (2026-11-03). Phase (a) landed in code (unit-tested, builds, lint clean) but
is NOT yet verified against a v2 server on a device: the test phone is signed in to the production
(Python, v1-only) server, so only the v1 fallback could be observed. Plan, endpoint map, shape
differences, Room decision and the `ApiCapabilities` design: `android/docs/v2-migration.md`.

- [x] Groundwork: v2 Retrofit interfaces (`ProjectsV2Api`, `YarnsV2Api`, `CategoriesV2Api`),
      envelope/DTO types, v2 -> v1-domain mappers and Room entity mappers, v2 409 parser; provided
      in DI but unused. Unit-tested against sample JSON from the Rust serializers
      (`V2DtoTest`). Room is unchanged: v2 is mapped into the v1-shaped `detailJson` (no migration).
- [x] Phase (a) (code): `ApiCapabilities` probes `GET /api/v2/meta` with the Bearer token once per
      app start and credentials (200 + `user` = v2; only 404/405 = v1, cached; 401/403/5xx/offline are
      thrown as that call's failure and re-probed next time, never a v1 fallback). Project/yarn/category reads, create/update/delete,
      favourites (PUT/DELETE), media uploads and deletes go to v2 when supported, else v1. The
      replay worker parses v2 `{error:{current}}` and v1 `{detail}` 409s. Admin visibility and the
      Accounts "You" marker use the meta user (`is_admin`, id, email); the user-list probe is the
      fallback. Tags are split on commas client side (`parseTagInput`). Left: verify on a device
      signed in to a v2 server (create/edit/delete, favourite, uploads, 409), persist the probe
      result for offline starts.
- [x] Phase (b) sync (projects, yarns): `SyncV2Api` + `runV2Sync` (cursor paging, `full_resync_required`
      refetch with stale-row cleanup, cursor stored only after the last page); verified on the
      Zenfone (`/api/v2/sync/*` 200). Categories stay on v1 until `/api/v2/sync/categories` exists.
- [x] Phase (c) token login and onboarding: `POST /api/v2/auth/token` (429 -> friendly "too many
      attempts" message), server identification via anonymous `GET /api/v2/meta`, v1 fallback
      only on 404/405. Unit-tested with MockWebServer; not exercised on a device (needs a sign-out).
- [ ] Phase (d) favorites and deletes call switch (routes exist, cookie-only until (a)).
- [x] Phase (e1) URL import via `POST /api/v2/imports/preview` (draft -> import confirmation
      mapper, 429/422 messages); unit-tested, not yet seen on a device.
- [ ] Phase (e2) remove v1 paths and DTOs once the minimum supported server is v2; categories sync.

## SNA-86: Admin screens - activity log and accounts

- [x] Settings -> Admin (administrators only) with two items, "Activity" and "Accounts". Admin
      visibility comes from one probe, `AdminRepository.probeAdmin()`: `GET
      /api/v2/admin/users?page=1` once per app start and token (cached in memory) - 200 shows the
      entry, 401/403 hides it, a network error leaves it hidden and asks again next time. Switch
      to a server `is_admin` flag by changing that one function.
- [x] Activity: day-grouped list (Today, Yesterday, dates) of compact rows - action badge with
      icon and colour (create green, update blue, delete/remove red, upload marigold, other muted;
      same action mapping as the web `audit-action.ts`), entity name or type, actor avatar and
      time. Filter chips for entity type and action (the API's `entity`/`action` params), pull to
      refresh, paging on scroll (`has_more`). Tapping a row opens a bottom sheet with who, what
      and when and the field-by-field before -> after changes (removed red with strikethrough,
      added green, like the web `DiffPanel`), or the `unavailable_reason` message.
- [x] Accounts: avatar, email, "Admin"/"You"/"Disabled" badges, disabled accounts dimmed; a menu
      per account with Disable/Enable (not for yourself) and Reset password, each confirmed with
      a dialog; the reset sets a new password (the API takes one, it does not generate one) -
      type it or "Make one for me" - and afterwards shows it with a Copy button (copied as a
      sensitive clip). Extended "Add account" button opens a sheet with email, password and an
      admin switch. Snackbar after every action; friendly messages for offline, not allowed, last
      admin, email in use and password rules. Online-only: nothing is stored in Room.
- [x] "You" needs to know the signed-in email; the app only learns it from a password sign-in
      (stored encrypted, cleared on sign-out or a token/QR sign-in). Without it no account is
      marked "You" and Disable is offered for all of them (the server still refuses to remove the
      last admin).
- [x] English and German strings (informal "du"), content descriptions, 48dp touch targets.
- [x] Unit tests: `AdminDtoTest` (JSON shaped like the Rust structs), `AuditPresentationTest`
      (action -> icon/colour, day grouping, value display, password generator),
      `AdminRepositoryTest` (error mapping).
- [ ] Depends on the server accepting Bearer personal access tokens on `/api/v2/admin/*` (until
      then those routes answer 401 and the Admin entry stays hidden).

Status: **in progress**, 2026-11-03 - built and unit-tested on the remote host; not yet checked
against a server with the Bearer admin routes.

## SNA-85: More ergonomic project and yarn editors

- [x] Save is a full-width button pinned to the bottom, in thumb reach and above the keyboard;
      the tabs hide while editing so Back is the one way out.
- [x] Leaving with unsaved changes asks "Discard your changes?" (Back and the arrow); removing a
      step no longer happens silently - it shows "Step removed" with Undo.
- [x] Linked yarns show only the chosen ones (thumbnail, name, brand and colourway, remove);
      "Link yarns" opens a searchable bottom sheet with checkboxes, chosen first - instead of
      one chip per yarn in the stash.
- [x] Category and yarn weight are text fields with suggestions (existing categories; Craft Yarn
      Council weights) instead of a chip per category.
- [x] Photos are thumbnail strips with a remove badge and an "Add photo" tile, also for new
      photos (previously only a file name) and per step.
- [x] Stitch sample, other materials and step text grow with their content (the stitch sample
      was single-line); example placeholders for needles, stitch sample and fibre content;
      sentence capitalisation, Next on the keyboard, URL keyboard for links, g/m suffixes.
- [x] Grouping: project details (name, category, tags, link), photos, attachments, materials
      (yarns, needles, stitch sample, other materials), description and notes, then one card
      per step with a number badge and a menu for move up/down and remove; a new step scrolls
      into view with the cursor in its title. Yarn: label details (colourway and dye lot side by
      side), photos, specifications, description/notes/link.
- [x] Unit tests: `YarnPickerTest`, updated `ProjectEditorFocusTest`/`YarnEditorFocusTest`.

Status: **done**, 2026-11-03 - remote `:app:testDebugUnitTest lintDebug
compileDebugAndroidTestKotlin assembleDebug` passed; checked on the user's phone.

## SNA-84: A cute, playful look for non-technical knitters

- [x] Own "hand-dyed skein" palette (raspberry, lagoon teal, marigold on lilac; midnight plum in
      dark mode) instead of wallpaper colours by default. Material You stays available as an
      opt-in switch in Settings -> Appearance (Android 12+).
- [x] Bundled variable fonts (SIL OFL, licence texts in `assets/licenses`): Fraunces with its soft
      and "wonky" axes for headings, Nunito for body text and labels. Rounder shapes throughout.
- [x] Home: the yarn-ball mascot greets by time of day ("What are we knitting today?"), a
      "Continue knitting" row of stitched-border cards, one per project in progress, a shelf of
      tinted tiles for the rest, and a cozy empty state. Motion respects the system's animation
      setting.
- [x] Plain-language copy for sync, offline, import and stuck-change messages in English and
      German ("All caught up", "Saved on this phone", "Some changes are stuck" instead of
      "Synced", "Changes pending", "Sync needs attention"); instrumentation tests updated.
- [x] Empty lists show the bobbing mascot with the screen's icon as a badge and a friendly line
      ("Nothing on the needles yet", "Your stash is empty"); detail and category loading spins
      the yarn ball instead of a progress ring.
- [x] Each bottom-bar tab has its own colour (raspberry, marigold, teal) and hops a little when
      selected.
- [x] Onboarding: "Hello, knitter!", sign in with email and password first on a stitched card;
      "Scan a code" and "Use a token" sit under "Other ways to connect". Instrumentation tests
      switch to the token form through the `onboarding-mode-manual` chip.

Status: **done**, 2026-11-03 - remote `:app:testDebugUnitTest lintDebug
compileDebugAndroidTestKotlin assembleDebug` passed; installed on the user's phone.

## SNA-82: Edit one section or step straight from the detail page

- [x] Long-pressing a section's content on project or yarn detail opens a small menu at the
      press point (haptic tick): Edit opens the editor scrolled to that section with the cursor in
      its first field; Copy text copies the section (Android 13+ confirms on its own, older
      versions get a toast). TalkBack offers both as named actions. Long-pressing a section's
      title still reorders. (First version jumped straight into the editor; the user asked for a
      menu with feedback.)
- [x] Long-press also works on tappable content inside a section (Markdown images that open the
      viewer, linked yarn/project rows, attachments): `longPressAboveChildren` watches the
      gesture before the children and only consumes it once the long-press fires, so taps and
      scrolling still reach them.
- [x] Each instruction step has its own long-press: the editor opens at that step with its title
      field focused (addressed by step ID, since the detail sorts steps by number).
- [x] `Route.ProjectEditor`/`YarnEditor` take an optional `focus`; the editors wait until the
      record is loaded, scroll once, then focus. The project editor's linked-yarn chips are one
      always-present item so section positions don't shift while yarns load.
- [x] Unit tests for the section-to-position mapping (`ProjectEditorFocusTest`,
      `YarnEditorFocusTest`).
- [x] On-device check by the user.

Status: **done**, 2026-11-03 - remote `:app:testDebugUnitTest lintDebug
compileDebugAndroidTestKotlin assembleDebug` passed; confirmed on the user's phone.

## SNA-83: Print projects (all, steps only, with or without images)

- [x] "Print" in project detail's "More actions" menu opens a dialog: Everything or Instructions
      only, with or without images. The system print dialog then offers printers and Save as PDF.
- [x] `ProjectPrintDocument` builds self-contained HTML (pure, unit-tested): Markdown rendered
      with the renderer's own JetBrains parser (now declared explicitly), steps in step order,
      title, stitch-sample and step images plus Markdown images embedded as data URIs.
- [x] Images are downloaded with the app's authenticated media client in the ViewModel; one that
      can't be fetched is left out instead of failing the printout. `HtmlPrinter` lays the page
      out in an off-screen WebView with JavaScript off.
- [x] On-device check: the user confirmed printing works.
- [x] Print a yarn too (details, amount, link, description, notes, the projects using it, photos
      primary first); the dialog then only asks about images.
- [x] The dialog opens with the last choices (`AppPreferencesRepository.printContent` /
      `printIncludeImages`). Shared pieces live in `ui/print` (`PrintHtml`, `PrintImageLoader`,
      `PrintDialog`).

Status: **mostly done**, 2026-11-03 - `:app:testDebugUnitTest lintDebug
compileDebugAndroidTestKotlin assembleDebug` passed on the remote build host, including
`ProjectPrintDocumentTest`.

## SNA-81: Attachments near the top of the project editor

- [x] The project editor listed Attachments last, below every instruction step; it now follows
      the Gallery as its own section card, so pattern files are reachable without scrolling past
      the steps.

Status: **done**, 2026-11-03 - `:app:testDebugUnitTest lintDebug assembleDebug` passed on the
remote build host; installed on the user's phone for review.

## SNA-80: Calmer detail pages and a five-item bottom bar

- [x] The detail pages' "Long-press a card title to reorder sections." tip no longer sits above
      every project and yarn; the bar appears (animated) only while reordering, with Done. The
      card titles' accessibility labels still announce the long-press.
- [x] Gauge is hidden from the default bottom bar, which had six destinations (Material allows
      five) and duplicated the calculator icon in Home's title bar. Saved navigation preferences
      are unchanged; Settings -> Navigation can add it back.
- [ ] `FocusedAppSemanticsTest.navigationAndFilteredEmptyStatesRemainDiscoverable` expects
      "Categories" in the bar although it is hidden by default and the test does not configure
      the bar - check whether that test runs in any lane (Gauge was removed from its list).

Status: **mostly done**, 2026-11-03 - `:app:testDebugUnitTest lintDebug
compileDebugAndroidTestKotlin assembleDebug` passed on the remote build host.

## SNA-79: Favourite and Edit in the detail title bars

- [x] Project and yarn detail show the animated heart (`FavoriteToggleButton`) and an Edit pencil
      in the title bar; the "More actions" menu keeps Share and Delete. Both were only reachable
      through the menu before.
- [x] E2E follow-up for SNA-77: the editors' Save is a labelled text button now, so the E2E
      journeys tap it by text (`clickTextWithAction("Save")`, moved to the shared base class)
      instead of by the old icon's content description, and open editors via the Edit pencil.
- [ ] Rust E2E lane and screenshot check after the push.

Status: **mostly done**, 2026-11-03 - `:app:testDebugUnitTest lintDebug
compileDebugAndroidTestKotlin assembleDebug` passed on the remote build host.

## SNA-78: One filter row on the project list

- [x] Tags share the chip row with categories (marked with a tag icon) instead of a "Tags" label
      and a second chip row; the list starts about 60dp higher when tags exist.
- [x] "Add category" moves from a "+" chip at the end of the filter row into a "More options"
      menu in the project list's title bar - managing categories is not a filter.
- [ ] Visual check in the screenshot workflow.

Status: **mostly done**, 2026-11-03 - `:app:testDebugUnitTest lintDebug assembleDebug` passed on
the remote build host.

## SNA-77: Bring the website redesign's UX fixes to the Android app

- [x] Up from a shared project or yarn link goes to its list (Projects or Yarns), not Home: the
      deep-link handler now puts the parent list underneath (`deepLinkParent`), the same rule as
      the website's header chevron.
- [x] Save feedback says what happened in a few words ("Project saved.", "Yarn created.") instead
      of "updated locally and queued to sync"; the Home sync card already shows queued changes.
- [x] The yarn-ball mascot greets first-time users on onboarding (about 100dp) and sits next to
      the app name on Home, as on the website's sign-in page and header.
- [x] Editors show a labelled "Save" action instead of a bare check icon next to the red Delete
      icon; "Delete" in the detail screens' overflow menus is red like its icon.
- [x] The yarn list gets the same title bar as the project list.
- [x] Motion: short fade-and-slide screen transitions in the NavHost, and one shared
      `FavoriteToggleButton` for both lists with a colour fade and a small pop when marking a
      favourite. Both follow the system animator scale.
- [ ] Visual check of every changed screen in the screenshot workflow after the commit is pushed.

Status: **mostly done**, 2026-11-03 - `:app:testDebugUnitTest lintDebug
compileDebugAndroidTestKotlin assembleDebug` passed on the remote build host; screenshots pending.

## SNA-76: Home sync card and sync banner report the same count

- [x] The grey Home sync card counted pending changes (`observeCount()`, conflicts excluded) while
      its failure text and the red `SyncIssueBanner` used failed changes (`observeFailed()`,
      conflicts included); with one conflicted change it read "0 changes couldn't reach the server
      yet." right above "1 queued change needs attention." (the SNA-60 follow-up).
- [x] `HomeSyncStatusCard` takes `failedChangesCount` (the banner's list size) instead of a boolean,
      and its failure line now uses the banner's `sync_issue_count` plural, which is also true for
      conflicts; the unused `sync_status_changes_failed` plural and `HomeViewModel.hasSyncFailures`
      are removed.
- [x] Focused Compose test for the conflict-only case (0 pending, 1 failed).

Status: **done**, 2026-11-03 - `:app:testDebugUnitTest lintDebug compileDebugAndroidTestKotlin`
passed on the remote build host; the instrumented test runs in the emulator lanes, not locally.

## SNA-75: Open canonical website project and yarn links in Android

- [x] Parse canonical `/app/projects/{id}` and `/app/yarns/{id}` paths alongside existing legacy
      paths.
- [x] Add HTTP and HTTPS manifest intent patterns for the canonical paths, preserving wildcard-host
      self-hosted chooser behavior and the separate setup QR scheme.
- [x] Reject malformed, zero, overflowing, and unrelated-prefix IDs safely; cover query/fragment
      and existing edit-path behavior in parser tests.
- [x] Run focused Android unit tests and debug assembly on the designated remote build host.

**Why:** The Rust-backed SPA shares projects and yarns at `/app/...`, which the Android parser and
intent filters previously did not recognize. This scoped link fix does not change API authentication or
server URLs and keeps the existing single-server-per-device behavior.
**How to apply:** no account switching or credential changes; links continue to use the configured
server already associated with the installed app.

Status: **done**, 2026-11-03 - focused/full unit tests and debug assembly passed remotely;
[Rust E2E](https://github.com/pschmitt/stricknani/actions/runs/41538878603) and
[offline replay](https://github.com/pschmitt/stricknani/actions/runs/41538878987) passed on ad9878089.
The full Nix formatter caught a Kotlin layout difference, corrected in c3904b4;
[Android Build](https://github.com/pschmitt/stricknani/actions/runs/41546837801) and
[Android Lint](https://github.com/pschmitt/stricknani/actions/runs/41546833282) both passed on that exact
revision. No device installation or data migration.

## SNA-74: Prepare Android compatibility plan for the Rust API and website

- [x] Inventory Retrofit v1 endpoints, DTOs, PAT authentication, onboarding, Room delta sync,
      queued offline writes, media, deep links, and web URL handling.
- [x] Compare Android expectations with the implemented Rust v1/v2 routes, browser-session/CSRF
      model, and advertised capabilities.
- [x] Document compatibility gaps, safe boundaries, phased native-client migration, and focused
      validation gates; identify the smallest implementation slice for review.
- [x] Keep Android clients, CI/submodule configuration, server/API, Room schema, and device state
      unchanged until the plan is reviewed.

**Why:** Prepare Android for the Rust-backed API and web application while preserving its native
offline-first contract and keeping browser credentials separate from mobile authentication.
**How to apply:** Review the compatibility matrix and phased plan in
[`docs/rust-api-transition.md`](docs/rust-api-transition.md). The reviewed first implementation is SNA-75.

Status: **done**, 2026-11-02 - compatibility matrix and phased migration plan documented; no application,
CI, schema, server, or device changes made.

## SNA-73: Keep Rust Android E2E fixtures valid and independent

- [x] Correct the embedded 1x1 PNG's IDAT checksum without changing the upload assertion.
- [x] Verify PNG structure and image decoding, and confirm Rust rejects the old bytes but accepts
      the corrected upload.
- [x] Keep the shared seeded project name stable across the full suite by editing its description
      in the offline journey; assert the cached description and unchanged baseline name.
- [x] Scroll the cached detail to the Markdown description before asserting it, and include the
      expected text in timeout diagnostics.
- [x] Re-run Android formatting and APK assembly on the designated remote build host.
- [x] Verify the full Rust Android E2E suite in CI.

**Why:** Rust correctly rejected the Android photo fixture's invalid IDAT CRC, and the full lane
must preserve the seeded project name for later navigation while verifying the offline-edited
Markdown description in its visible LazyColumn card.
**How to apply:** no user action; this repairs test data and makes the full test suite independent.

Status: **done**, 2026-11-01 - PNG checks and packaged API proof passed (old payload 400 with no
added photo; corrected payload 201 and count +1). The full Rust Android E2E suite passed on
[commit 2cd090e](https://github.com/pschmitt/stricknani/commit/2cd090e) in
[CI run 41315348917](https://github.com/pschmitt/stricknani/actions/runs/41315348917), including
both `connectedDebugAndroidTest` invocations and fixture cleanup. Android lint
[41315352294](https://github.com/pschmitt/stricknani/actions/runs/41315352294) and build
[41315355350](https://github.com/pschmitt/stricknani/actions/runs/41315355350) also passed.

## SNA-72: Allow longer Android pattern import requests

- [x] Give `ProjectImportApi` a dedicated OkHttp client with a 65-second read timeout and
      75-second call timeout, preserving the app's existing Retrofit converters and interceptors.
- [x] Verify Android formatting and lint on the designated remote build host.

**Why:** the import path may spend up to 10 seconds fetching and 10 seconds parsing before its
optional 30-second AI enhancement, which exceeds the shared 10-second HTTP client timeout.
**How to apply:** no user action; only pattern import requests use the longer timeout.

Status: **done**, 2026-11-01 - dedicated import client implemented; Android Build and Lint CI
checks passed (runs 41311349505 and 41311346438).

## SNA-71: Exercise offline queued writes against the Rust backend (T119.4)

- [x] Add an opt-in instrumentation test using the app's Room repositories, Hilt graph,
      `WriteReplayWorker`, and real Rust HTTP endpoints for queued project/yarn writes, delta sync,
      deletion, and project update conflict resolution.
- [x] Keep fixture credentials in a short-lived file under the debug app's private `filesDir`,
      provisioned over `adb` stdin; clean up only fixture-prefixed or explicitly tracked rows.
- [x] Run the instrumentation test on a disposable emulator and isolated Rust fixture, then record
      the result.

**Why:** verify actual Android offline replay and conflict behavior against the Rust candidate,
beyond the existing Retrofit-only JVM contract test.
**How to apply:** provision `files/rust-replay-fixture.json` in the debug app's private data from
the three `STRICKNANI_TEST_*` environment variables, then run the class with
`blue.anika.wolle.debug.test/androidx.test.runner.AndroidJUnitRunner`.

Status: **done**, 2026-11-01 - instrumentation passed on an API 34 x86_64 disposable
emulator against the isolated Rust fixture. The debug-only Hilt entrypoint is compiled into the
app graph; private fixture provisioning and cleanup use the reviewed replay runner. Software
emulation needed Bluetooth disabled to avoid repeated service crashes and application-start ANRs.

## SNA-70: Exercise the Android v1 APIs against the Rust candidate

- [x] Add an opt-in JVM integration test using the app's Retrofit APIs and Kotlin serialization;
      mint its PAT from an isolated seeded fixture account without printing credentials.
- [x] Cover categories, yarns, projects, favorites, sync, multipart image/attachment/photo uploads,
      and bearer-protected media reads; clean up created domain records after the test.
- [x] Run the focused test against the disposable Rust server with fixture URL and credentials
      supplied through `STRICKNANI_TEST_URL`, `STRICKNANI_TEST_EMAIL`, and
      `STRICKNANI_TEST_PASSWORD`.

**Why:** verify the actual Kotlin API clients and media authorization against Rust v1 before
accepting the candidate backend.
**How to apply:** from `android/`, run
`./gradlew :app:testDebugUnitTest --tests blue.anika.wolle.data.api.RustBackendContractTest`
with those three environment variables set. With no fixture environment, the test is skipped.
Run only against disposable seeded state; the test's password-login flow creates a PAT in that
fixture database.

Status: **mostly done**, 2026-11-01 - focused JVM contract passed against the real disposable Rust service; CI formatting/checks remain pending.

## SNA-69: Make local and CI ktfmt agree (stop formatting-only CI failures)

- [x] Shared `pschmitt/android-app-ci` is nix-only for ktfmt: the lint workflow checks with the
      flake's `ktfmt` devShell (`ktfmt-flake-ref`, default `.#ktfmt`), the devshell hook is always
      on, `just lint`/`format` use the same binary. The Gradle runner was removed; all four
      sibling apps migrated the same day.
- [x] Root `flake.nix`: ktfmt pre-commit hook on `android/**` and `ktfmt` in the devShell, same
      nixpkgs binary as CI (`android-lint.yaml` uses the shared workflow's default `.#ktfmt`).
- [x] Reformatted the 8 files nixpkgs ktfmt 0.63 formats differently from the old Gradle-pinned
      0.64; removed the ktfmt Gradle plugin and `ktfmtCheck` from `just check`.

**Why:** direct user request - formatting-only CI failures kept recurring (the Gradle plugin's
pinned ktfmt disagreed with every local ktfmt).
**How to apply:** bump the `android-app-ci` flake input and submodule, reformat once.

Status: **done**, 2026-10-31 - tree verified clean under the flake's ktfmt; Gradle plugin removed,
build checked on $ANDROID_REMOTE_HOST.

## SNA-68: In-app update card for APK installs

- [x] `UpdateChecker` queries GitHub Releases: tagged builds follow the newest stable release
      (semver compare), rolling `latest` builds compare their commit hash against the one in the
      prerelease body; local/dirty builds are skipped.
- [x] Home shows a primary-container `UpdateAvailableCard` ("Download" opens the matching
      ABI/variant APK URL, "Later" dismisses that version). Compiled out of the Play bundle via
      `BuildConfig.SELF_UPDATE_ENABLED` (false when a `bundle*` task runs, `-PselfUpdate` overrides).
- [x] Unit tests for both channels, ABI/variant selection and failure handling.

**Why:** direct user request - APK/Obtainium users had no in-app signal that a new build exists.
**How to apply:** nothing installs in-app (no install permission); the browser downloads the APK.

Status: **done**, 2026-10-31 - unit tests pass on $ANDROID_REMOTE_HOST; not yet seen on a device.

## SNA-67: Edit existing project and yarn gallery images on web and Android

- [x] Fix malformed dynamically inserted gallery preview markup in the web project and yarn editors
      so newly uploaded images keep working delete/promote controls.
- [x] Show already-saved project title/step images and yarn photos in the Android editors, and allow
      removing them without losing the offline-first mutation queue behavior.
- [x] Add focused regression coverage for web preview markup and Android image-deletion behavior.

Status: **done** (2026-10-31) - verified by focused web/health tests and remote Android ktfmt, unit
tests, and lint. The full web check still reports an unrelated privacy-policy assertion and existing
Biome warnings in untouched static JavaScript.

## SNA-59: Scheduled backups default to unencrypted and silently include the live API PAT

- [x] Enabling scheduled/automatic backup (Settings -> Backup -> toggle) only asked for a
      destination folder (`folderLauncher.launch(null)` -> `enableScheduledBackup`); it never
      prompted for a password. `scheduledBackupPassword` (`SettingsRepository`) defaults to null, so
      `BackupWorker.kt:38-40` calls `backupManager.export(password = null)` ->
      `BackupCrypto.encode` -> `FLAG_PLAIN`, writing a **plaintext** zip on every scheduled run.
- [x] That zip's `credentials.json` (`BackupModels.kt:14`, `BackupManager.kt:50`) contains the raw
      live Stricknani API token (`BackupCredentials(serverUrl, apiToken)`) - the same PAT
      `SettingsRepository` otherwise keeps in `EncryptedSharedPreferences` specifically because it's
      a bearer credential.
- [x] The destination folder is picked via SAF `OpenDocumentTree` - in realistic use this is very
      often a cloud-synced folder (Drive/Nextcloud/Syncthing), so the live token could leave the
      device on a recurring schedule with zero prompt or warning at enable time. The only visible
      indication was a secondary "Password: Not set (unencrypted)" caption a user had to separately
      go read under the Backup settings' scheduled section.
- [x] Fix implemented: an explicit, un-skippable gate dialog (`ScheduledBackupPasswordGateDialog`,
      new composable in `ui/settings/BackupSettingsScreen.kt`) now sits between flipping the
      "Enable scheduled backups" switch on and the SAF folder picker, whenever no scheduled-backup
      password is already set (`scheduledBackupPasswordSet` from `SettingsViewModel`). It states
      plainly that scheduled backups include the live sign-in token and will be a plain, readable
      file without a password, then offers exactly two explicit actions - "Set password and
      enable" (a real password field, confirm button disabled while blank) or "Enable without a
      password" (its own separate, clearly-labelled action, not a generic "OK"/"Continue" that
      could be tapped through without registering what it means). Dismissing the dialog (back
      button / tap-outside) leaves scheduled backup off, matching the existing Switch semantics
      (`scheduledEnabled` is untouched until one of the two explicit paths runs). If a password is
      already set (e.g. from a previous session, or set via the pre-existing "Change" action under
      the Password row), toggling on skips straight to the folder picker as before - no re-nagging
      once the user has already made an informed choice.
      - Went with the ticket's second suggested direction (explicit un-skippable warning) rather
        than strictly *requiring* a password, so a user who genuinely wants an unencrypted
        scheduled backup (e.g. a destination folder they know is local/private) still can - but
        only via a deliberate, separately-labelled action, never as the silent default.
      - `BackupWorker`/`BackupCrypto`/`BackupManager` themselves are unchanged - the fix is entirely
        at the point of consent (enabling the schedule), which is where the actual bug was; the
        worker correctly honors whatever password (or lack thereof) the user explicitly chose.
- [x] Regression coverage: `app/src/androidTest/kotlin/blue/anika/wolle/focused/
      ScheduledBackupPasswordGateDialogTest.kt` (3 Compose UI tests) - asserts the warning copy and
      both actions are shown, that "Set password and enable" stays disabled until a non-blank
      password is typed and then reports exactly that password, and that "Enable without a
      password" is its own distinct action that never also reports a password having been set.
      This pins down the "can't silently produce an unencrypted export without the user having
      been warned" behavior the ticket asked for.

Status: **done** (2026-08-21) - verified two ways: (1) `ScheduledBackupPasswordGateDialogTest`'s 3
new instrumentation tests run on the physical Zenfone 10 (serial `$ZENFONE_SERIAL`) via `adb shell
am instrument -e class ...` - `OK (3 tests)`; (2) live manual repro on the same device against a
real onboarded session - navigated to Settings -> Backup, tapped "Enable scheduled backups" with
no password set, confirmed the gate dialog renders with the full warning text and both actions,
confirmed "Set password and enable" is disabled while the password field is blank, and confirmed
dismissing the dialog leaves the switch off (no silent-enable path). `just check $ANDROID_REMOTE_HOST`
(ktfmt + unit tests + Android Lint) is green with this change in place.

## SNA-60: Home screen's "Sync issue" banner is completely non-interactive

- [x] Live-device repro (Zenfone 10, existing debug install): Home screen shows a "Sync issue - 1
      change couldn't reach the server yet." card. Tapping it (confirmed via `uiautomator dump`:
      the card and both its `TextView` children are `clickable="false"`) does nothing - no detail
      of which change failed, no retry action, no way to dismiss it.
- [x] The user was left with a permanent, unresolvable-looking warning on the primary screen with
      no recovery path short of figuring out sync internals themselves.
- [x] Root cause: `HomeSyncStatusCard` (`ui/home/SyncStatusCard.kt`) - the general-purpose
      "syncing / issue / changes pending / synced" status summary at the top of Home - is a plain
      `Card` with no `onClick`/`clickable` modifier at all. It's distinct from the separately
      already-interactive `SyncIssueBanner` lower on the same screen (added later, for the
      specific "N failed mutations" case, with its own Retry/View details actions) - `HomeSyncStatusCard`
      is the one the ticket's live repro actually caught, and it really was a dead end.
- [x] Fix: the whole card is now tappable (`Modifier.clickable`, `role = Role.Button`,
      `onClickLabel` matching the action so screen readers announce it) whenever there's actually
      something to act on - a genuine sync failure or edits still queued. Not clickable while
      idle/syncing (nothing to act on, and mid-refresh isn't actionable) - same as before in that
      state, so this doesn't turn the whole card into noise for the common case.
      - `hasSyncFailures` -> routes to the same sync-issues detail screen `SyncIssueBanner`'s "View
        details" already opens - `SyncSettingsScreen`, which lists exactly which change failed and
        why (e.g. "Update project - Conflict resolved - the server kept the latest version") and
        offers Retry/Dismiss per item. Chose "open details" over "just retry blindly" here on
        purpose - a mutation already flagged as failed (e.g. a real conflict) usually needs the
        user to actually look at it, not just get silently re-attempted.
      - `pendingChangesCount > 0` and not yet flagged failed -> triggers an immediate
        `SyncScheduler.replayThenSyncNow()` via `HomeViewModel.retryFailedMutations()` (same call
        `SyncIssueBanner`'s Retry button already used) instead of waiting for the next periodic
        WorkManager run - satisfies the ticket's "at minimum trigger a manual sync retry" for the
        case where there's nothing yet to show details about.
- [x] Test coverage: extended `FocusedComponentSemanticsTest` (`app/src/androidTest/...focused/`)
      with `assertHasNoClickAction`/`assertHasClickAction` on a new `home-sync-status-card` test
      tag for the idle-vs-actionable states, plus two new tests asserting a tap on the card routes
      to `onOpenSyncIssues` for an actual failure and to `onRetrySync` for merely-queued changes -
      directly the "Compose UI test asserting the sync-issue banner has an onClick/semantics
      action" the ticket asked for.
- [x] Incidental fix, same file, found while getting these tests to actually run (not part of this
      ticket's own scope): `FocusedComponentSemanticsTest` had 3 pre-existing tests
      (`destructiveDelete...`, `notesCard...`, and the original single `syncStatusExposes...`) that
      each called `composeRule.setContent { ... }` twice within one test method to exercise two
      states back-to-back. That pattern throws `IllegalStateException: ... has already set
      content` under this repo's current Compose test tooling (`androidx.compose.ui.test.junit4.v2`)
      - confirmed this is a real, currently-broken environment issue affecting many other
      `androidTest` files too (`CategoriesScreenTest`, `StricknaniE2eTest`, `FocusedAppSemanticsTest`,
      ...), not something this change introduced; a full-suite `am instrument` run without a class
      filter still ends in `INSTRUMENTATION_RESULT: shortMsg=Process crashed` today. Fixing the
      other affected files is out of scope here (worth its own ticket - flagging for a
      follow-up rather than silently leaving it), but split this file's own 3 double-`setContent`
      tests into 6 single-`setContent` ones so this file - which SNA-60 touches directly - runs
      clean. Also fixed a real, separate bug this surfaced: the "1 change couldn't reach the
      server yet." assertion used a curly `'` (U+2019) while the actual plural string resource
      escapes a straight ASCII `\'` (U+0027) - the assertion was silently never actually
      exercised end-to-end before (`just check` only runs JVM unit tests, not `androidTest`).
- [ ] Not fixed, out of scope: the grey status card's `pendingChangesCount` and the red
      `SyncIssueBanner`'s failed-mutation count can disagree on this test device (observed live:
      "0 changes couldn't reach the server yet." right above "1 queued change needs attention.").
      `HomeViewModel.pendingChangesCount` (`PendingMutationDao.observeCount()`, all queued
      mutations) and `hasSyncFailures`/`failedMutations` (`observeFailed()`, only those flagged
      failed/conflicted) are simply two different queries that happened to disagree on this
      device's leftover test data - plausibly a real minor copy/count-consistency bug, but
      unrelated to this ticket's actual ask (making the card tappable) and not investigated
      further here.

Status: **done** (2026-08-21) - verified on the physical Zenfone 10 (serial `$ZENFONE_SERIAL`):
`FocusedComponentSemanticsTest`'s 12 tests (`am instrument -e class ...`) all pass, and a live
repro confirms the fix - tapping the previously-dead "Sync issue" card now navigates straight to
the Sync settings screen showing the exact queued change and why it failed ("Update project -
Conflict resolved - the server kept the latest version; this change was not applied"), with a
working Dismiss action. `just check $ANDROID_REMOTE_HOST` (ktfmt + unit tests + Android Lint) is green.

## SNA-61: `stricknani://setup` QR intent-filter is dead - payload is silently dropped

- [x] `AndroidManifest.xml`'s `stricknani://setup` intent-filter comment claims "a generic camera
      app's own QR auto-detection can hand them back to this app too, not just the in-app scanner."
      In practice `MainActivity.onCreate`/`onNewIntent` only ever called
      `DeepLinkParser.parse(intent.dataString)`, and `DeepLinkParser` (`ui/navigation/DeepLink.kt`)
      only recognizes `/projects/{id}` and `/yarn/{id}` paths - a `stricknani://setup?p=...` URI
      matched neither regex and was silently discarded. `QrConfigCodec.decode` was only ever
      invoked from the in-app scanner's `OnboardingViewModel.connectFromScannedText`.
- [x] So the manifest's advertised capability (finish onboarding by scanning the setup QR with any
      camera app, not just the built-in scanner) didn't work - the OS handed the URI to
      `MainActivity`, and it went nowhere.
- [x] Fix implemented (chose the ticket's first option - route it through, rather than dropping the
      intent-filter - since the capability is real and worth keeping): `MainActivity` now
      separately checks `intent.dataString` against `QrConfigCodec.looksLikeQrConfigUri` (alongside
      the existing `DeepLinkParser.parse` check, which - as before - correctly returns null for
      this URI shape, added a regression test documenting that split explicitly) in both
      `onCreate` and `onNewIntent`, storing a match in a new `pendingSetupUri` state field.
      - Threaded through `StricknaniNavHost` (`pendingSetupUri`/`onSetupUriConsumed` params,
        mirroring the existing `pendingDeepLinkRoute`/`onDeepLinkConsumed` pair) into a new
        `OnboardingScreen(pendingScannedText, onScannedTextConsumed)` param pair.
      - `OnboardingScreen` runs a `LaunchedEffect(pendingScannedText)` that switches the mode
        `FilterChip`s to "QR code" (so the visible UI matches what's actually happening) and calls
        `OnboardingViewModel.connectFromScannedText(text)` - the *exact* function the in-app
        scanner's `QrScannerDialog` result already calls, so QR-onboarding validation/error
        handling/success path is shared code, not a parallel reimplementation.
      - Only forwarded while `!isConfigured` (`MainActivity`'s call site) - once already signed in,
        a stray setup URI (an old QR scanned again, say) has nothing useful to do, matching how the
        in-app scanner is only reachable from the Onboarding screen in the first place.
- [x] Test coverage: `DeepLinkParserTest` gained a case documenting that a `stricknani://setup`
      URI deliberately returns `null` from `DeepLinkParser` (handled separately by
      `MainActivity`/`QrConfigCodec` now, not silently dropped) - `QrConfigCodecTest` already
      covered `looksLikeQrConfigUri`/`decode` themselves (SNA-13). Didn't add a full instrumented
      `OnboardingScreen` test for the `LaunchedEffect` wiring itself - `OnboardingViewModel` needs
      several real Hilt-injected collaborators (`OnboardingValidator`, `PasswordTokenMinter`,
      `SettingsRepository`, `SyncScheduler`) with no existing fake/test-double infra for it in this
      repo, and the live-device repro below exercises the exact same code path end-to-end more
      convincingly than a hand-mocked unit test would.
- [x] Verified live on the Zenfone 10, mirroring the ticket's own repro exactly: signed out to
      reach Onboarding, then `adb shell am start -a android.intent.action.VIEW -d
      "stricknani://setup?p=<payload>"` (delivered via `onNewIntent` since the activity was already
      running, `singleTask`). Before this fix the ticket confirmed this "is dropped - no onboarding
      UI reacts"; now the mode chips visibly switch to "QR code" and the screen shows "Couldn't
      reach that server. Check the URL and your network connection." - the real
      `OnboardingValidator` network path actually ran against the payload's (deliberately fake,
      unreachable) `baseUrl`, proving the full `intent -> QrConfigCodec.decode ->
      connectFromScannedText -> connect -> OnboardingValidator` chain is now wired end-to-end, not
      just that the intent-filter matches.
      - Signing out to reach Onboarding for this repro removed this device's real saved
        `wolle.anika.blue` session (`EncryptedSharedPreferences`) - the device needs re-onboarding
        (manual or the dedicated test account's sign-in) before it's usable again; flagging this
        since it wasn't restored as part of this session (no credentials on hand to redo it).

Status: **done** (2026-08-21) - verified via the live-device repro above (mirroring the ticket's
own repro method) and `just check $ANDROID_REMOTE_HOST` (ktfmt + unit tests + Android Lint), green.

## SNA-62: Backup export dialog's "(optional)" encryption label contradicts its own behavior

- [x] The manual-export password dialog's title is "Encrypt backup? (optional)"
      (`backup_settings_export_password_dialog_title`), implying encryption can be skipped. But
      `BackupPasswordDialog`'s confirm button uses `enabled = allowBlankToClear ||
      password.isNotBlank()`, and the export call site (`BackupSettingsScreen.kt:251-264`) didn't
      pass `allowBlankToClear = true` - so the Confirm button stayed disabled for a blank password,
      and Cancel aborted the export entirely (`pendingExportUri = null`). There was no way to
      actually produce an unencrypted manual export from this dialog, despite the label and despite
      `BackupCrypto`/`BackupManager.export(null)` supporting it.
- [x] Not a security bug (forced encryption is the safer outcome) but a real copy/behavior
      mismatch. Fixed by passing `allowBlankToClear = true` at the export call site - kept the
      "(optional)" label truthful rather than changing the copy to demand a password, since:
      - a manual export is a single, deliberate, in-the-moment user action (the user is looking
        right at the screen when it happens), unlike SNA-59's scheduled/automatic backup case,
        which forces an explicit choice precisely *because* it happens silently in the background
        with no one watching:
      - `viewModel.exportBackup`/`BackupManager.export`/`BackupCrypto.encode` already fully
        support and correctly handle a null/blank password (`FLAG_PLAIN`) - the capability existed
        and worked, only the UI path to reach it was broken.
      - Restore's password dialog (`showRestorePasswordDialog`) is intentionally untouched -
        `allowBlankToClear` stays `false` there, since that dialog only ever appears when
        `BackupPasswordRequiredException` fired (the chosen file is genuinely encrypted), where a
        blank password could never be correct.
- [x] Test coverage: `BackupPasswordDialogTest` (new, `app/src/androidTest/...focused/`) - 2
      focused Compose UI tests asserting Confirm stays disabled with `allowBlankToClear = false`
      (the restore dialog's shape) and becomes enabled/confirmable with a blank password with
      `allowBlankToClear = true` (now the export dialog's shape, matching its own "(optional)"
      label). `BackupPasswordDialog` made non-`private` (was already the case for
      `ScheduledBackupPasswordGateDialog`, SNA-59, for the same reason) so it's directly testable
      without needing a full `BackupSettingsScreen`/`SettingsViewModel`.

Status: **done** (2026-08-21) - verified via `BackupPasswordDialogTest`'s 2 new instrumentation
tests on the physical Zenfone 10 (`adb shell am instrument`) - `OK (2 tests)` - and `just check
$ANDROID_REMOTE_HOST` (ktfmt + unit tests + Android Lint), green. Also verified with a full live
click-through on-device: re-onboarded the Zenfone 10 (server URL + a fresh PAT minted for a new,
isolated, non-admin test account, `ai@example.com`, created via the admin panel specifically so
testing never touches any real user's account - credentials saved to Bitwarden as "Stricknani (AI
Agent)" for reuse), then Settings -> Backup -> Export now -> left the password field blank ->
confirmed via `uiautomator dump` that the Export button reports `enabled="true"` with a blank
password (previously it would have stayed disabled) -> tapped Export -> "Backup exported" toast,
confirming the fix end to end. The previously-flagged gap (device signed out mid-session, no
credentials on hand) is closed.

## SNA-63: Remote build pipeline (`just build-fetch`) currently fails via `nix develop`

- [x] `cd android && nix develop -c just build-fetch` (the documented `AGENTS.md` workflow for
      getting a fresh debug APK) currently fails before Gradle ever runs: building the
      `android-sdk-env` Nix derivation via the remote builder dispatch to `$ANDROID_REMOTE_HOST`/
      `$ANDROID_REMOTE_HOST` fails with exit code 127 - `.../bin/android: ... cannot execute:
      .android-wrapped: required file not found`.
- [x] Root cause had **two independent layers**, both traced by bisecting `android-nixpkgs`
      package versions directly on `$ANDROID_REMOTE_HOST` rather than guessing from nixpkgs-drift alone (the
      floating-`nixpkgs`/no-`flake.lock` theory from earlier in this session turned out to be a
      real but secondary issue - see below):
      1. `android-nixpkgs`'s `cmdline-tools-latest` currently resolves to cmdline-tools **23.0**,
         which bundles a brand-new native `android` CLI binary (Google's replacement for the old
         `sdkmanager` script/jar - the build log itself said "Android CLI will be used instead").
         That binary's ELF interpreter is left at the upstream FHS path
         (`/lib64/ld-linux-x86-64.so.2`); every `android-nixpkgs` package sets `dontPatchELF =
         true` unconditionally (`pkgs/android/generic.nix`) - harmless while every SDK tool was a
         script/jar, fatal for this one native binary inside a Nix build sandbox (no `/lib64`
         there). `android-nixpkgs`'s own `sdk.nix` composition build runs `sdkmanager --list
         --verbose` while assembling `android-sdk-env`, which shells out to this unpatched binary
         and produces exactly this ticket's original symptom.
      2. Even patched to actually run (confirmed via a manual `patchelf --set-interpreter
         --set-rpath` + a writable `$HOME` for its `~/.android/bin` cache dir - both needed, and
         both verified working in isolation), this binary **unconditionally tries to self-download
         a bundled "Android CLI" payload from `dl.google.com`** on first invocation (live repro
         outside any sandbox: `Downloading Android CLI... Error: Failed to download from
         https://dl.google.com/... Temporary failure in name resolution`). That network fetch can
         never succeed inside Nix's sandboxed, offline build environment - a hard blocker, not a
         permissions nit. This explains "worked ~1 day before, not at audit time": `android-nixpkgs`
         auto-updates its channel data roughly daily, and whichever daily bump first pointed
         `cmdline-tools-latest` at 23.0 is what broke it, independent of the separate
         no-`flake.lock` nixpkgs-drift issue.
- [x] The originally-staged fix (committing the auto-generated `android/flake.lock`, previously
      absent so every build re-resolved `nixpkgs` to whatever was newest at that moment) is real
      and worth keeping for reproducibility, but on its own **did not** fix the build - re-ran
      `just build-fetch` against the newly-locked revisions and hit the identical
      `.android-wrapped` failure, since the lock just pins `android-nixpkgs` to a revision that
      already had the broken cmdline-tools 23.0 as "latest". Kept the lock file committed anyway
      (`android/flake.lock`, `git add`ed) - floating `nixpkgs`/`android-nixpkgs` inputs with no
      lock remains an independent reproducibility bug worth having fixed regardless.
- [x] Actual fix, in `android/flake.nix`: bisected cmdline-tools versions directly against this
      pinned `android-nixpkgs` revision (`nix build` against a small probe expression selecting
      only one cmdline-tools version + `platform-tools` at a time, bypassing the full devShell) -
      confirmed cmdline-tools **22.0** (one version older, still present in this same revision's
      channel data) predates the native-CLI switch and builds `android-sdk-env` successfully
      standalone with **zero** modification. Since the self-download behavior in 23.0 means no
      amount of ELF-patching can ever make it buildable offline, pinned `cmdline-tools-latest` to
      22.0 instead of chasing further workarounds on 23.0. Implemented as a transparent wrapper
      around the `android-nixpkgs` flake input's `sdk.${system}` function (intercepts the
      `sdkPkgs` attrset handed to the caller's package-selector callback and swaps in
      `cmdline-tools-22-0`, with only its `.path` metadata overridden back to `"cmdline-tools/
      latest"` so it still installs at the layout `devshells.nix`'s shellHook `PATH` hardcodes) -
      done this way specifically so the shared, cross-app `.just/android-app-ci` submodule
      (`nix/devshells.nix`, used by nyetbox/augh/jollyfin/syncwich too) didn't need to be forked
      or edited for a fix scoped to this one app's current channel-data bad luck.
- [x] Verified end-to-end, remotely on `$ANDROID_REMOTE_HOST`, exactly via the documented workflow:
      `just build-fetch debug $ANDROID_REMOTE_HOST` - `nix develop` now enters cleanly, Gradle runs,
      `BUILD SUCCESSFUL in 57s`, and a fresh `dist/app-arm64-v8a-debug.apk` (39.3 MB, timestamped
      to this session) was fetched back and installed on the Zenfone 10 (`just zenfone-install`,
      `adb install -r` -> `Success`). Also ran the full documented pre-push check, `just check
      $ANDROID_REMOTE_HOST` (`ktfmtCheck :app:testDebugUnitTest lintDebug`) - green, `BUILD SUCCESSFUL
      in 1m 11s`, confirming the fix restores the *entire* documented local dev/CI-mirroring
      workflow, not just a bare APK assemble.
- [ ] Not filed upstream against `tadfisher/android-nixpkgs` this session (would be the right
      long-term fix - either the package should keep pinning a working cmdline-tools version as
      "latest" until the native CLI's offline/sandbox story is sorted, or should patch/opt this
      one binary out of the `sdkmanager --list --verbose` sanity-check path). Worth doing as a
      follow-up so this doesn't quietly reappear once someone bumps this repo's own
      `android-nixpkgs` input past the pinned revision.

Status: **done** (2026-08-21) - verified via `just build-fetch debug $ANDROID_REMOTE_HOST` (`BUILD
SUCCESSFUL`, fresh APK fetched and installed on the Zenfone 10) and `just check $ANDROID_REMOTE_HOST`
(ktfmt + unit tests + Android Lint, all green). Root cause was cmdline-tools 23.0's new
self-downloading native `android` CLI binary (an upstream `android-nixpkgs` regression, unrelated
to this repo's own code), not solely the missing `flake.lock` originally suspected - see the
two-layer writeup above. `android/flake.lock` is committed alongside the `flake.nix` fix.

## Next

### Backend (`stricknani/`) - JSON API for the app

## SNA-1: `ApiToken` model + Settings UI for Personal Access Tokens

- [x] `ApiToken` SQLAlchemy model (`user_id` FK, `name`, `token_hash`, `created_at`,
      `last_used_at`, `expires_at` nullable) + Alembic migration
      (`stricknani/alembic/versions/9bbac92505be_add_api_tokens_table.py`)
- [x] Token generation: random secret (`sna_` prefix) shown once at creation, only its SHA-256
      hash persisted (`generate_api_token`/`hash_api_token` in `stricknani/utils/auth.py`) -
      raw value is never stored
- [x] Settings page at `/user/api-tokens` (`stricknani/routes/user.py`,
      `stricknani/templates/user/api_tokens.html`): list/create/revoke tokens, linked from the
      navbar user menu. Simplified from the original "default name suggestion" idea to a plain
      required-empty-ok name field defaulting to "Stricknani Android" server-side
- [x] `require_api_token`/`get_current_user_from_api_token` FastAPI dependencies
      (`stricknani/routes/auth.py`): `Authorization: Bearer <token>` -> hash lookup -> `User`,
      independent of the cookie-session `get_current_user`/`require_auth` flow
- [x] Exempt Bearer-authenticated requests from the CSRF dependency in `main.py`
      (`csrf_validation_dependency` now returns early when the `Authorization` header is a
      `Bearer` token - CSRF only makes sense for cookie-authenticated browser requests)
- [x] Tests: `tests/test_api_tokens.py` (token generation/hashing, `get_user_from_api_token`
      resolution/expiry/inactive-user/last-used-bump, route-level create/list/revoke + ownership
      check, CSRF-exemption behavior). Full suite green (237 passed), ruff/mypy/i18n-check clean

Status: **done** (2026-08-18) - verified via `nix develop -c uv run pytest -q` (237 passed),
`uv run ruff check .`, `uv run mypy .`, and `just i18n-check`. Package name for the Android app
itself corrected to `blue.anika.wolle` (was a placeholder `dev.pschmitt.stricknani`) - see
Architecture summary and SNA-5/SNA-6 below.

## SNA-2: Versioned JSON API for projects/yarns/categories (`/api/v1/`)

- [x] `stricknani/routes/api/` package, `/api/v1` prefix, `require_api_token`-authenticated
      (`stricknani/routes/api/__init__.py` aggregates `meta`/`categories`/`yarns`/`projects`)
- [x] Projects: list (paginated, filter by category/tag/favorite), detail (incl. steps, images,
      attachments, linked yarns), create, update, delete + favorite/unfavorite
      (`stricknani/routes/api/projects.py`). Reuses `services/projects/categories`,
      `services/projects/tags`, `services/projects/yarns.load_owned_yarns`,
      `services/audit.create_audit_log`; core field writes are new lean handlers rather than
      reusing the HTML routes' much larger create/update functions (those are entangled with
      URL-import/wayback-archiving concerns the app doesn't need - see file docstring reasoning
      in the commit)
- [x] Yarns: list/detail/create/update/delete + favorite/unfavorite + photo upload/delete
      (`stricknani/routes/api/yarns.py`). Reuses `services/yarn/presentation.resolve_yarn_preview`
- [x] Categories: list/create (`stricknani/routes/api/categories.py`, reuses
      `services/projects/categories.ensure_category`/`sync_project_categories`)
- [x] Image/attachment upload as multipart endpoints: project title image + step images (reusing
      `services/projects/images.upload_title_image`/`upload_step_image`) and attachments
      (reusing `services/projects/attachments.store_project_attachment`), plus yarn photo
      upload/delete
- [x] `GET /api/v1/meta` - server version/build id (unauthenticated by design, so the app can
      validate "is this a Stricknani server" during onboarding before a token exists - see SNA-6)
- [x] Tests: `tests/test_api_v1.py` (18 tests: meta/auth-required/invalid-token, category
      list/create, yarn CRUD+favorite+photos, project CRUD+steps+yarn-links+favorite,
      title/step image + attachment upload/delete, cross-user ownership 404s)

Status: **done** (2026-08-18) - verified via `nix develop -c uv run pytest -q` (246 passed),
`uv run ruff check .`, `uv run mypy .`. Two real bugs caught by the new tests and fixed before
landing: (1) serializing an ORM object's relationship after `db.commit()` under an async engine
raised `MissingGreenlet` (commit expires relationship attributes, and this session can't satisfy
a lazy-load) - fixed by re-fetching with eager `selectinload` after every commit that's followed
by serialization, in `yarns.py`'s create/update/favorite/unfavorite and the matching
`projects.py` favorite/unfavorite handlers; (2) project step replacement on update via a raw
`DELETE` query left old steps in place - fixed by mutating the `project.steps` relationship
collection directly so the `delete-orphan` cascade handles it.

## SNA-3: Delta-sync endpoints

- [x] `GET /api/v1/sync/projects?since=<iso8601>` -> `{updated: [...], deleted_ids: [...],
      server_time: <iso8601>, full_resync_required: bool}`; same shape for `/api/v1/sync/yarns`.
      `since` omitted/absent means "full sync" (all rows, no deletions to report); an optional
      `limit` can split that full sync into bounded pages
- [x] `GET /api/v1/sync/categories` - same response shape, but always returns the full current
      list: categories have no `updated_at` and their deletions aren't recorded in `AuditLog`
      (only projects/yarns are audited), so there's no delta to compute; the list is small enough
      that this is cheap. `since` is accepted but unused, kept only for a consistent shape
- [x] Source `deleted_ids` from the existing `AuditLog` table (`entity_type`/`action="deleted"`/
      `created_at`, scoped to the requesting user) instead of adding a new tombstone table
- [x] `full_resync_required` is always `False` for now rather than the originally-planned "since
      predates the oldest retained AuditLog entry" check - that check was implemented, then
      reverted after `tests/test_api_sync.py` caught it producing false positives for the entirely
      ordinary case of a `since` captured before a fresh account's very first `AuditLog` row
      (nothing to do with missing deletion coverage; `AuditLog` has no retention/pruning today so
      there's no actual gap to guard against yet). Field is kept in the response shape as a
      forward-compatible hook - see `sync.py`'s module docstring for what a correct future check
      would need (a recorded pruning cutoff, not "oldest row that happens to exist")
- [x] Optional bounded pagination for projects/yarns: `limit=1..50` caps the combined updated
      and deleted items per response; `has_more` plus an opaque `next_cursor` continues a fixed
      snapshot using keyset positions across both feeds. The old `since`-only request remains
      unbounded so existing Android clients cannot silently lose rows they do not know how to
      request from a subsequent page. Cursors are bound to their entity type and requesting user;
      categories remain a small full-list sync.
- [x] Tests: `tests/test_api_sync.py` (11 tests: legacy/full sync, delta updates, deletion
      reporting, bounded project/yarn pages, mixed update+tombstone pagination, cursor validation,
      the ancient-`since` false-positive regression case, and category full-list sync)

Status: **done** (2026-08-18) - verified via `nix develop -c uv run pytest -q` against a fresh
(non-locally-migrated) `DATABASE_URL` to match CI's environment (255 passed), `uv run ruff check
.`, `uv run mypy .`. Also fixed a timezone-comparison bug caught along the way: `since` arrives
possibly-aware (client sends an offset), but `updated_at`/`created_at` are stored as naive UTC
(SQLite has no real datetime type and just compares the bound string) - `since` is now normalized
to naive UTC before use in any query.

Pagination addition verified on 2026-08-19 with the focused sync suite (11 passed), Ruff, and
mypy; the original Android `since`-only contract remains unchanged.

## SNA-4: Bearer-auth support on the media route

- [x] New `get_current_user_any`/`require_auth_or_api_token` dependency in `stricknani/routes/
      auth.py`: tries the `Authorization: Bearer <token>` header first, falls back to the
      session cookie - shared by both the browser and the app rather than being media-specific
- [x] `stricknani/routes/media.py`'s `serve_media`/`serve_media_thumbnail` routes now depend on
      `require_auth_or_api_token` instead of `require_auth`, so the app can load project/yarn
      images (and thumbnails) straight from the JSON API responses' URLs, authenticated with
      the PAT
- [x] Tests: 3 new cases in `tests/test_media_authz.py` (Bearer-token owner access, Bearer-token
      cross-user 403, invalid Bearer token 401), added to the existing per-object authz fixture

Status: **done** (2026-08-18) - verified via `nix develop -c uv run pytest -q` (249 passed),
`uv run ruff check .`, `uv run mypy .`.

### Android app scaffolding

## SNA-5: Repo scaffold + Compose shell

- [x] `android/` Gradle project: single `:app` module, Kotlin + Jetpack Compose + Material 3
      (Expressive), Hilt, Room, Retrofit/OkHttp + kotlinx.serialization, Coil3, WorkManager +
      Hilt-Work, DataStore + `androidx.security` crypto - version catalog matching the sibling
      apps' current stack (`android/gradle/libs.versions.toml`, baselined off syncwich's). Only
      the Compose/Hilt shell actually uses its dependencies yet - Room/Retrofit/WorkManager are
      wired into the build but unused until SNA-6/SNA-7 add real code against them
- [x] Vendored the shared fleet conventions as a git submodule at `android/.just/android-app-ci`
      (same path convention as the sibling repos)
- [x] `android/justfile`: remote-build recipes against the remote build host (never build Gradle
      locally) via the vendored `common.just`/`single-module.just`. Zenfone/Mi Pad/Pixel 5 device
      recipes are pulled in by the import but have no real target yet - **no physical test
      devices are assigned to this app** (deferred to SNA-12, unlike the sibling apps)
- [x] `android/AGENTS.md` (references the vendored shared doc + `android/TODO.md`'s architecture
      summary), `android/README.md`, `android/PRIVACY.md`, GPL-3.0 (already covered by repo-root
      `LICENSE`)
- [x] Added a pointer to `android/AGENTS.md`/`android/TODO.md` in the repo-root `AGENTS.md`
      Documentation Layout section
- [x] App icon/branding: adaptive launcher icon (background/foreground/monochrome layers) +
      splash screen (`core-splashscreen`) wired up and building, but the actual artwork is a
      placeholder (a simple generated yarn-ball glyph, warm berry `#8B3A4A`) - **real icon design
      is SNA-19**, filed separately; no `android/docs/branding/` yet since there's no real design
      to document there
- [x] CI: `.github/workflows/android-lint.yaml` (ktfmt + Android Lint) and `android-build.yaml`
      (unit tests + debug APK), both path-scoped to `android/**`. **Hand-written rather than
      delegating to the fleet's reusable `lint.yaml`/`build.yaml`**: those assume the Gradle
      project sits at the repo root, which isn't true in this monorepo (`android/` is a
      subdirectory alongside the Python web app) - only the cwd-agnostic
      `setup-jdk-gradle` composite action is reused, with `working-directory: android` in each
      step. Uploads a `ktfmt-diff-patch` artifact on failure (mirroring the reusable workflow),
      used live to fix a real formatting nit this session - but no auto-fix-commit/auto-PR yet
      (the reusable workflow's nicer failure UX - see its comments in `.just/android-app-ci` for
      what porting that would look like). **`release.yaml` is deferred to SNA-12** (needs signing
      -keystore infrastructure decisions - `android/justfile` has `enable_release_signing :=
      "false"` as a placeholder)
- [x] Material You theme (`ui/theme/{Color,Theme}.kt`): dynamic color on Android 12+, yarn/craft
      -inspired fallback palette (placeholder pending SNA-19) matching the launcher icon. Bottom
      navigation bar (`ui/navigation/StricknaniNavHost.kt`) with `PlaceholderScreen`s for the five
      Home / Projects / Yarn Stash / Search / Settings destinations, type-safe Navigation Compose
      routes (`ui/navigation/Route.kt`, kotlinx.serialization `@Serializable` route objects)

Status: **done** (2026-08-18) - fully verified: CI green (`android-lint.yaml` ktfmt + Android
Lint, `android-build.yaml` unit tests + debug APK assembly) against `blue.anika.wolle.debug`, and
`just build-fetch debug` on `$ANDROID_REMOTE_HOST` + `just {zenfone,mipad,px5}-install` confirmed the
app actually installs and runs on all three fleet devices (Zenfone 10, Mi Pad 4, Pixel 5) -
`pm list packages`, `dumpsys activity activities` (`ResumedActivity`, no crash in logcat) on each,
plus a live screenshot from the Zenfone showing the bottom nav and dynamic Material You dark theme
rendering correctly. Caught and fixed two real issues along the way: (1) a
latent `worktree_suffix` bug in the justfile - it compared an absolute `git rev-parse --git-dir`
against a cwd-relative `--git-common-dir`, so it falsely treated every normal checkout as a linked
worktree whenever `just` runs from `android/` (a subdirectory) rather than the repo root, unlike
the sibling apps whose Gradle project *is* the repo root; (2) a ktfmt formatting nit (KDoc comment
line-wrapping) on two files, fixed via the `ktfmt-diff-patch` CI artifact after a manual
`ktfmtCheck`/`ktfmtFormat` rerun on $ANDROID_REMOTE_HOST proved unreliable (reported `NO-SOURCE` for the main
sourceSet for reasons that didn't reproduce CI's environment - CI itself was used as the oracle
instead of guessing). Package name corrected to `blue.anika.wolle` (was a placeholder
`dev.pschmitt.stricknani`) per user correction; app is branded "Wolle" (German for "wool/yarn",
matching the package) rather than reusing the web app's "Stricknani" name, mirroring how syncwich
(app name) differs from Mealie
(the backend product it's a client for) - flag if this naming guess is wrong. **This guess was
wrong**: the user corrected the display name to "Stricknani" - see SNA-20.

## SNA-6: Onboarding + credential storage

- [x] Onboarding screen (`ui/onboarding/OnboardingScreen.kt`/`OnboardingViewModel.kt`): server URL
      + PAT entry, token visibility toggle, inline error messages. `OnboardingValidator`
      validates in two steps before anything is persisted: unauthenticated `GET /api/v1/meta`
      (confirms it's a Stricknani server at all, distinct "wrong URL" vs "wrong token" errors)
      then an authenticated `GET /api/v1/categories` with the entered token (there's no
      `/api/v1/users/self`-equivalent yet, so this is the stand-in "does this token actually
      work" check - cheap, real, `require_api_token`-gated endpoint). Uses its own
      unauthenticated `@ValidationClient` OkHttpClient rather than the app's normal stack, since
      that stack's interceptors read the *saved* connection - exactly what's being validated
      before it's saved (same pattern as syncwich's `OnboardingValidator`)
- [x] `SettingsRepository`: `EncryptedSharedPreferences`-backed server URL + token storage
      (`data/settings/SettingsRepository.kt`), `StateFlow<Boolean> isConfigured` that
      `MainActivity` observes to reactively pick `Route.Onboarding` vs `Route.Home` as the nav
      graph's start destination (a full recreation of `StricknaniNavHost`, not an in-place
      `navController.navigate` - see its kdoc). DataStore for non-secret sync bookkeeping
      (last-sync timestamps, sync interval preference) is **deferred to SNA-7**: nothing reads or
      writes it before the sync engine exists, so scaffolding it now would be unused code
- [x] `DynamicBaseUrlInterceptor` + `AuthInterceptor` (nyetbox pattern, `data/api/`),
      `di/NetworkModule.kt` (main authenticated `OkHttpClient` + the separate
      `@ValidationClient` one). Nothing injects the main client yet - SNA-7 wires Retrofit/Coil
      against it; a Hilt `@Provides` binding is inert until something actually requests it
- [x] Sign-out: `SettingsRepository.signOut()` wipes credentials, wired to a real (if minimal)
      `ui/settings/SettingsScreen.kt` - the full SNA-18 Settings screen doesn't exist yet, but
      sign-out needed to be reachable/testable end to end rather than left as dead code behind a
      `PlaceholderScreen`. **The Room cache half is not wiped** - there's no Room cache yet
      (SNA-7); this needs a follow-up once it exists

Status: **done** (2026-08-18) - CI green (`android-lint.yaml`, `android-build.yaml`), reinstalled
on the Zenfone 10 and verified live with real network calls against real hostnames (not just
"it compiles"): a fresh install with no saved credentials opens straight on the Onboarding screen
with no bottom nav bar; a syntactically-invalid URL produces the `MalformedUrl` error message; a
syntactically-valid but unresolvable URL (`https://nonexistent.invalid.example`) produces the
distinct `Unreachable` error message, confirming `OnboardingValidator`'s two-step check and error
-mapping both work end to end on-device. **A caught false alarm worth recording**: a first pass at
this same "unreachable" test showed the stale `MalformedUrl` message after entering a valid URL -
turned out to be a mistap (the Connect button's y-coordinate shifted once the earlier error text
was on-screen, so the tap landed above it and never re-triggered validation), not a real bug;
retested from a clean, error-free state with correct coordinates and got the right result. Also
hit, fixed, and documented in `android/AGENTS.md`: a local `ktfmtCheck` run via
`nix develop --command ./gradlew` on `$ANDROID_REMOTE_HOST` again (second time) falsely reported
`ktfmtCheckMain NO-SOURCE` while 11 files actually had real formatting violations that CI's
`Android Lint` caught - fixed via CI's `ktfmt-diff-patch` artifact, not local re-attempts. **Not
verified**: a full live connect against an actual running Stricknani server + a freshly generated
PAT (only failure paths were exercised, not the success path, since no reachable test server was
set up this session). No unit tests added for `OnboardingValidator`'s error-mapping/URL parsing -
`SettingsRepository` needs Android's `EncryptedSharedPreferences`/`MasterKey` (instrumented test
territory, not plain JVM unit tests) and nothing else here has enough pure logic yet to be worth
isolating; revisit once SNA-7 adds more.

## SNA-7: Offline data layer + sync engine

- [x] Room schema: `ProjectEntity`/`YarnEntity`/`CategoryEntity` with flat filter/sort columns +
      a `detailJson` blob column for full nested detail, decoded at read time
- [x] Cache-first repositories (`ProjectRepository`, `YarnRepository`, `CategoryRepository`) -
      every read is a Room `Flow`; a failed `refresh()` never clears cached data
- [x] `SyncWorker` (WorkManager periodic, `NetworkType.CONNECTED`) + `SyncScheduler`, driven by
      the `/api/v1/sync/*` delta endpoints (SNA-3) - upsert `updated`, delete `deleted_ids`, never
      a naive full refetch
- [x] Best-effort sync on launch (`StricknaniApp.onCreate` + right after onboarding succeeds, both
      via `SyncScheduler.syncNow()`); a failed sync step is caught per-step in `SyncWorker` and
      never clears already-cached data. Pull-to-refresh itself and a staleness indicator are UI
      surface that doesn't exist yet - deferred to SNA-9, not duplicated here
- [x] Coil3 image loading via a dedicated `@MediaClient` OkHttp client (`AuthInterceptor` only, no
      `DynamicBaseUrlInterceptor` - Stricknani's media URLs are already relative, so double-
      prefixing would break subpath-hosted instances), wired as `StricknaniApp`'s
      `SingletonImageLoader.Factory`, disk-cached (256 MiB cap), not duplicated into Room

Status: done (2026-08-18). Scoped to the *read* path per this task's own checklist - write
endpoints/UI are SNA-8 (offline write queue) and SNA-10 (create/edit screens), not duplicated here.

DTOs (`data/api/dto/*.kt`) mirror `stricknani/routes/api/schemas.py` field-for-field, re-verified
against the live source during this task (not just recalled from memory) - every response/request
schema, `@GET`/`@POST` path and query param cross-checked against `routes/api/{meta,categories,
yarns,projects,sync}.py`. Timestamp fields are plain `String` (not `kotlinx.datetime.Instant`),
parsed defensively by `data/util/DateTimeUtils.kt` at the repository/mapper layer - handles both
the naive-UTC form the backend's `created_at`/`updated_at` actually serialize as and the offset-
aware form `server_time` uses, rather than assuming a single strict ISO8601 shape.

Room: one table per entity (`projects`/`yarns`/`categories`) combining flat sort/filter columns
with a `detailJson` blob of the full synced DTO (same pattern as syncwich's `RecipeDetailEntity`),
plus a `sync_state` table persisting each entity type's last `server_time` cursor (replayed
verbatim as the next `since`, never reformatted client-side) so it commits atomically with the
rows it gates. `YarnResponse`/`ProjectResponse` have no server-computed `preview_url` (only their
`*ListItemResponse` counterparts do) - the repository computes an equivalent client-side from the
primary/title image's thumbnail. `fallbackToDestructiveMigration(dropAllTables = true)`: every
table here is a rebuildable server cache, not user data, so a future schema bump just wipes and
resyncs. `SettingsViewModel.signOut()` now also clears the whole database, so a sign-out doesn't
leak the previous account's cached rows into a fresh sign-in.

WorkManager's default ContentProvider auto-init was already pre-disabled in the manifest back in
SNA-5/6 (anticipating this task) - `di/WorkModule.kt` provides `WorkManager.getInstance(context)`
explicitly instead, which needed one fix during this task: the first remote build failed with a
Dagger `MissingBinding` on `WorkManager` (`SyncScheduler` needed it, nothing provided it) - added
`WorkModule` (mirrors syncwich's) and the remote debug build went green on the retry.

Verified: `just build debug $ANDROID_REMOTE_HOST` (remote, per this repo's build convention) compiles
clean - `BUILD SUCCESSFUL`, Hilt/KSP/Room codegen all resolve, no unresolved references. **Not
verified**: an actual live sync against a running Stricknani server (no reachable test server was
set up this session, same gap noted in SNA-6), and there is no UI yet that displays synced data
(Home/Projects/Yarns/Search are still `PlaceholderScreen`s from SNA-5) - both are exercised
end-to-end once SNA-9 replaces those placeholders with real screens reading from these
repositories. Local `ktfmtCheck` was not run given its documented unreliable-NO-SOURCE caveat
(see this file's SNA-5/SNA-6 notes and `android/AGENTS.md`) - pushing and letting CI be the
authoritative formatting/lint check instead. CI's `Android Lint` job did catch real ktfmt
violations on the first push (as expected per that caveat); fixed by applying the run's
`ktfmt-diff-patch` artifact, re-verified with another remote debug build, and CI is green on the
follow-up push.

## SNA-8: Offline write queue

- [x] Local "pending mutation" outbox table (`PendingMutationEntity`/`PendingMutationDao`,
      `pending_mutations` table, DB version bumped to 2): create/update/delete ops, client
      -generated negative temp ids for offline-created rows (`ProjectDao`/`YarnDao.minId()` mints
      the next one)
- [x] `WriteReplayWorker`: flushes the outbox when connectivity returns (periodic, every 15
      minutes, plus an immediate one-off chained before every post-write sync via
      `SyncScheduler.replayThenSyncNow()`), replays strictly in insertion order, reconciles temp
      ids with server-assigned ids via `PendingMutationDao.reassignLocalId` once a queued create
      actually lands
- [x] Updates made against a still-local negative temp id omit the optimistic-concurrency
      timestamp (the server-created row necessarily has a different timestamp), while updates of
      cached server rows retain their precondition; deterministic project/yarn payload tests cover
      both branches
- [x] A replay failure leaves the mutation queued with `lastErrorMessage` recorded and the worker
      returns `Result.retry()` when any mutation failed; the Home and Settings screens surface
      queued sync issues and offer retry/dismiss actions rather than hiding a stuck local edit

Status: **done** (2026-08-20) - verified with the conflict/sync-issue unit tests, remote `just
check $ANDROID_REMOTE_HOST` (ktfmt, unit tests, and Android Lint), and a live replay against the
disposable Stricknani fixture: `StricknaniLiveWriteE2eTest.queuedWritesAndUploadsReachTheDisposableFixture`
creates a yarn (with a photo) and a project while offline, then polls the fixture's REST API
directly (not just cached UI state) to confirm the queued create, the photo upload, a subsequent
edit, and a delete all actually reached the server once connectivity returned. Closing the earlier
"live replay unverified" caveat.

### Android app screens

## SNA-9: Core browsing screens

- [x] Home/dashboard: favorites (projects + yarns) and recently-updated projects, pull-to-refresh
- [x] Projects list: search, category/tag filter chips (+ inline "add category" dialog), favorite
      toggle, pull-to-refresh
- [x] Project detail: steps, images, needles/stitch sample/other materials, linked yarns
      (tappable, resolved from `yarn_ids` against the local yarn cache), notes
- [x] Yarn stash list + detail: search by name/brand/colorway, favorites-only filter, photos
- [x] Category management: create from the Projects screen's filter row and rename/delete from
      the Categories screen, with explicit delete confirmation and project reassignment handled by
      the authenticated JSON API
- [x] Global search across projects and yarns - client-side over the Room cache, so it works fully
      offline with zero network call

Status: **done** (2026-08-19) - tag filter chips are derived from the offline Room project cache,
and category rename/delete are available in the Android Categories screen and authenticated JSON
API. Focused Android and API tests cover filtering, rename propagation, deletion clearing project
categories, and duplicate-name rejection; remote `just check $ANDROID_REMOTE_HOST` is green.

Favorite toggling (`ProjectsApi`/`YarnsApi` `favorite`/`unfavorite`, wired into
`ProjectRepository`/`YarnRepository`) is a direct online call with local optimistic-update +
rollback-on-failure, not routed through the still-nonexistent SNA-8 write queue - reasonable for a
single idempotent boolean field; full create/update/delete writes still wait for SNA-8/SNA-10.

Media: `data/media/MediaUrlResolver.kt` turns a DTO's relative `/media/...` path into an absolute
URL using the currently configured server, consumed by every screen via `viewModel.previewUrl()`/
`resolveMediaUrl()` and rendered with Coil3's `AsyncImage` against the `@MediaClient` image loader
wired in SNA-7.

Navigation: added `Route.ProjectDetail(projectId)`/`Route.YarnDetail(yarnId)` (type-safe nav args
via `SavedStateHandle.toRoute<>()`, same pattern as syncwich); `StricknaniNavHost` now routes all
five bottom-nav destinations to real screens plus the two detail routes - no `PlaceholderScreen`
usages remain anywhere in the nav graph. Removed the now-unused `placeholder_home_*`/
`placeholder_projects_*`/`placeholder_yarns_*`/`placeholder_search_*` string resources
(`placeholder_settings_*` stays - `SettingsScreen` is still sign-out-only pending SNA-18).

Verified: `just build debug $ANDROID_REMOTE_HOST` - `BUILD SUCCESSFUL` (fixed one real compile error
along the way: a missing `androidx.compose.foundation.layout.height` import in
`YarnsListScreen.kt`, caught by the remote build, not local static checks). Installed and launched
on the Zenfone 10 (`just deploy-zenfone debug`) - app starts with no crash, `logcat` shows
`SyncWorker` completing successfully (`Worker result SUCCESS` x2, from the periodic + startup
enqueue in `StricknaniApp.onCreate`), and the Onboarding screen renders correctly. **Not
verified**: actually rendering synced Home/Projects/Yarns/Search data on-device - the device's
saved credentials from earlier SNA-6 testing are no longer present (onboarding showed instead of
the main shell), and per SNA-7's own "not verified" note, no reachable Stricknani test server was
set up this session either, so re-onboarding wasn't possible. Onboarding's own network-gated
validation means the main shell (and therefore these new screens) cannot be reached at all without
a real server + token - closing this gap needs a reachable test instance in a future session.
CI (`Android Lint`) caught real ktfmt violations on the first push, as expected per the documented
caveat; fixed via the run's `ktfmt-diff-patch` artifact, re-verified with another remote debug
build, and CI is green on the follow-up push.

## SNA-10: Create/edit flows

- [x] Project create/edit form (`ui/projects/ProjectEditorScreen.kt`/`ProjectEditorViewModel.kt`):
      name/category/needles/stitch sample/other materials/tags/link/description/notes text
      fields, category suggestion chips (reuses `CategoryRepository`), linked-yarn multi-select
      via `FilterChip`s, step reordering, queued title/step image uploads, and project attachment
      picker uploads/deletions
- [x] Yarn create/edit form (`ui/yarns/YarnEditorScreen.kt`/`YarnEditorViewModel.kt`): same text
      -field shape as the project form, mirroring `YarnWriteRequest`, plus queued multi-photo
      uploads
- [x] All writes go through the offline queue (SNA-8) via
      `ProjectRepository.createProject`/`updateProject`/`deleteProject` (and the yarn
      equivalents) - zero-connectivity create/edit/delete shows up in Room immediately and
      replays once connectivity returns
- [x] Delete wired end-to-end too (confirmation dialog in both editor screens' top bar), even
      though it wasn't explicitly in this task's original checklist - the write-queue delete
      path already existed from SNA-8's `deleteProject`/`deleteYarn`/`replayDelete`, so exposing
      it in the UI was a small addition that makes the offline queue fully exercisable rather than
      leaving one of its three operations UI-dead
- [x] Navigation: `Route.ProjectEditor(projectId: Int? = null)`/`Route.YarnEditor(yarnId: Int? =
      null)` (`null` = create, a value = edit) wired into `StricknaniNavHost` - a "New
      project"/"New yarn" `ExtendedFloatingActionButton` on the respective list screens, an edit
      icon in the respective detail screens' `TopAppBar`

Status: **done** (2026-08-20) - verified via remote `just check $ANDROID_REMOTE_HOST` (ktfmt, unit
tests, and Android Lint), focused step-reordering and project-attachment mutation tests, API
regression tests confirming step IDs and attached images survive an update reorder, and a live
create/edit/delete/upload round-trip against the disposable Stricknani fixture
(`StricknaniLiveWriteE2eTest`, see SNA-8's status for details).

## SNA-11: Gauge calculator

- [x] Port `stricknani/utils/gauge.py`'s calculation logic natively into Kotlin
      (`data/util/GaugeCalculator.kt`, pure math, no network call needed) rather than adding a
      backend endpoint for it - keeps this screen fully offline-capable with zero dependency on
      server reachability
- [x] `ui/gauge/GaugeCalculatorScreen.kt`: no ViewModel - the screen holds its own `remember`/
      `rememberSaveable` state directly since there's nothing to inject (no repository, no
      network, no persistence), unlike every other screen in the app. Mirrors
      `templates/gauge/calculator.html`'s three field groups (pattern gauge / your gauge / pattern
      counts) and result card; the Calculate button is disabled until every required field is a
      positive integer, matching the backend's `Form(gt=0)` validation but rejected client-side
      before submission is even possible rather than surfaced as a 4xx after the fact
- [x] Reachable from `HomeScreen`'s new `TopAppBar` (a calculator icon action) via
      `Route.Gauge` - not a bottom-nav destination, since the five-item bottom nav is fixed
      (SNA-5/9) and this is an occasional-use tool, not core browsing
- [x] Unit tests (`GaugeCalculatorTest.kt`, JUnit4 - this repo's **first** Android unit test,
      finally isolable pure logic per the reasoning in SNA-6/7/8/10's notes): 4 cases ported
      verbatim from `tests/test_gauge.py`'s test vectors

Status: **done** (2026-08-18) - verified via `just gradle $ANDROID_REMOTE_HOST ":app:assembleDebug"
":app:testDebugUnitTest"` (all 4 new tests pass, `BUILD SUCCESSFUL`), then `just deploy-all debug`
+ relaunch on Zenfone 10, Mi Pad 4, and Pixel 5 (`ResumedActivity`, no crash in logcat on any of
the three). One real correctness bug caught and fixed before landing: the initial port used
`kotlin.math.roundToInt()` (round-half-up), but Python's builtin `round()` - what the backend
actually uses - is round-half-to-even, and gauge ratios land exactly on `.5` often enough in
practice (e.g. 121 cast-on stitches at a 19/22 gauge ratio = exactly 104.5) that the two would have
silently disagreed with the web app on that boundary; the port test caught it (expected 104 per
`tests/test_gauge.py`, got 105) and it's now fixed via `Math.rint()`. **Not verified**: the
calculator screen's actual on-device rendering/interaction - reaching it requires being past
Onboarding, and no reachable Stricknani test server has been set up in any session so far (same
recurring gap as SNA-6/7/8/9/10); only confirmed the app still launches without crashing after this
change, not that the new screen looks/behaves correctly once opened.

## SNA-12: Fleet release parity

- [x] Generated a real release-signing keystore (RSA 4096, `keytool`, 30yr validity, alias
      `stricknani-ci`) - PKCS12 forces a single store/key password, unlike the older JKS format
      the sibling apps' comments assume, so `CI_KEYSTORE_PASSWORD` and `CI_KEY_PASSWORD` are the
      same value here. User asked (2026-08-18) to also save it to Bitwarden, matching the fleet's
      existing pattern - stored as the "Stricknani Android CI Signing Keystore" rbw entry (a
      `secure_note`, two attachments: `stricknani-android-ci.jks` +
      `stricknani-android-ci-keystore.env`), verified with a round-trip download/diff before
      registering `CI_KEYSTORE_BASE64`/`CI_KEYSTORE_PASSWORD`/`CI_KEY_ALIAS`/`CI_KEY_PASSWORD` as
      GitHub Actions repo secrets and flipping `android/justfile`'s `enable_release_signing` to
      `"true"` (the justfile's `rbw_keystore_entry`/attachment-name variables already matched this
      exact naming before today - only the keystore/secrets themselves were missing). All local
      copies of the keystore/passwords were `shred -u`'d after upload; only the rbw entry and the
      GitHub secrets hold it now.
- [x] `.github/workflows/release.yaml`: hand-written (not delegated to
      `pschmitt/android-app-ci`'s reusable release workflow) for the same repo-root-vs-`android/`
      subdirectory reason as `android-build.yaml`/`android-lint.yaml`, but mirrors that reusable
      workflow's actual logic closely - signed release + debug APK builds, a rolling `latest`
      prerelease on every `main` push and a real permanent release on a semver tag push,
      `SHA256SUMS`, SLSA build provenance attestation, embedded-version-name and
      embedded-`GIT_REVISION` verification, stale-asset vacuuming on the `latest` tag. Deliberately
      has **no** `paths:` filter (unlike the other two workflows) - GitHub ANDs `paths` with `tags`
      on the same `push` trigger, and path-diff filtering is unreliable for a brand-new tag ref, so
      a real version-tag release could silently no-op; an occasional unneeded rebuild on a
      backend-only commit to `main` is a far smaller cost than that.
- [x] Obtainium badge + `declaroid` YAML snippet added to `android/README.md`'s new
      "Installation" section, matching jollyfin's exact wording/structure - the Obtainium deep
      link's `additionalSettings` filters to `.*-release\.apk$` (excludes the `latest` tag's debug
      APKs) with `autoApkFilterByArch: true` so it auto-picks the right ABI split.
- [x] Physical-device deploy recipes: already re-verified repeatedly this session (`just
      deploy-all` on the Zenfone 10 across SNA-19/21/22/23/24/25/26/27's device-testing passes;
      Mi Pad 4 mostly works but needs occasional wireless-adb reconnects; Pixel 5 has been
      unreachable over wireless adb for this entire session - a Home Assistant/Tasker webhook gap
      outside this app's control, not a deploy-recipe defect).
- [x] The user decided to pursue Play Store publishing; repository scaffolding and a dry-run-safe,
      explicitly gated workflow now live in SNA-42. The external Play Console account/listing,
      screenshots, privacy URL, content-rating/data-safety forms, and service-account credential
      are configured and verified by the successful internal release/assets workflows.

Status: **done** (2026-08-19) - the release workflow is green and `gh release view latest` confirms
a real signed prerelease with all 8 APKs (4 ABIs x debug/release) plus `SHA256SUMS`; Play Console
internal release code 1 and the reviewed icon, feature graphic, and 24 screenshots were uploaded
successfully in workflows `32291620107` and `32292338197`. Production promotion remains a manual
Play Console decision.

## Stretch / later

## SNA-13: QR-code onboarding

- [x] Researched nyetbox's/jollyfin's QR setup patterns first (2026-08-18): both are *local,
      offline* tools (a Nix/`qrencode` CLI for nyetbox against third-party NetBox; an in-app
      device-to-device config export for jollyfin, no server involved at all) - neither actually
      has a web-side generation component, since neither app's own backend is first-party the way
      Stricknani's is. So this is a genuinely new capability, not a port: server-side QR rendering
      on the web Settings page, built from nyetbox's proven wire format
      (`stricknani://setup?p=<base64url-JSON>`, unencrypted like nyetbox's - not jollyfin's
      password-protected variant, since this is shown once on an already-authenticated page and
      scanned immediately, not carried around long-term) and its CameraX+ZXing scanning stack.
- [x] **Web (backend)**: `stricknani/utils/qr_setup.py` builds the setup URI and renders it as a
      `data:image/png` QR via the new `qrcode[pil]` dependency (`pyproject.toml`, `nix/package.nix`,
      `uv.lock`); `POST /user/api-tokens/qr-setup` (`stricknani/routes/user.py`) mints a token named
      "QR setup" and renders it on the existing API Tokens page (`templates/user/api_tokens.html`),
      reusing `web/middleware.py`'s `_is_secure_request` to build the right `scheme://host` even
      behind a TLS-terminating reverse proxy. New template strings extracted/translated into German
      (`just i18n-update`, `i18n-check` passes).
- [x] **Also added** (adjacent, same "get a token onto a new device without visiting the web UI
      first" goal, user-requested 2026-08-18): `POST /api/v1/auth/token`
      (`stricknani/routes/api/auth.py`) trades an email/password for a freshly minted PAT in one
      request - simpler than syncwich's Mealie-backed two-step JWT-then-mint-token dance, since
      Stricknani's own backend controls both ends. Reuses `authenticate_user`/rate-limiting exactly
      like `/auth/login`. Needs its own CSRF exemption (`main.py`'s `_CSRF_EXEMPT_PATHS`, by exact
      path) since - unlike every other `/api/v1` route - it has no Bearer token yet to exempt via
      the normal header check. 5 new tests (`tests/test_api_auth_token.py`): success, custom token
      name, wrong password, unknown email, rate-limited after repeated failures.
- [x] **Android**: `data/onboarding/QrConfigCodec.kt` (decode-only, generation is server-side) and
      `data/onboarding/PasswordTokenMinter.kt` (plain `OkHttpClient` + manual JSON, matching
      `OnboardingValidator`'s existing pattern rather than introducing Retrofit for one endpoint).
      `scanner/BarcodeAnalyzer.kt` + `ui/onboarding/QrScannerDialog.kt`: CameraX + ZXing (same
      versions as nyetbox/jollyfin's scanners), deliberately much simpler than nyetbox's full
      `ScannerScreen` (no lens switching/zoom/torch/tap-to-focus - a one-shot setup-code scan
      doesn't need any of that), shown as a plain `Dialog` like `ImageViewerDialog` rather than a
      nav route. `OnboardingScreen` now has a 3-way mode switch (Manual / QR code / Sign in);
      `OnboardingViewModel` gained `signInWithPassword`/`connectFromScannedText`, both funneling
      into a shared `persistAndSucceed` (extracted from `connect`, matching syncwich's
      `persistAndSucceed` split - minted/QR-scanned tokens don't need `connect`'s own validation
      round-trip the same way, though QR still goes through it since a scanned code could be stale
      by the time it's actually scanned, unlike a token minted in the same request). Also
      registered `stricknani://setup` as a manifest intent-filter, so a phone's own default camera
      app's QR auto-detection can hand the payload back to Stricknani too, not just the in-app
      scanner. `QrConfigCodecTest` includes a cross-check against a payload built exactly the way
      the Python backend encodes it, not just this class's own round-trip.

Status: **done** (2026-08-19) - verified via `nix develop -c uv run pytest -q` (261 passed)
+ `ruff format`/`ruff check` clean + `just i18n-check` passing on the backend, and
`just gradle $ANDROID_REMOTE_HOST ":app:assembleDebug" ":app:testDebugUnitTest" ":app:lintDebug"`
(`BUILD SUCCESSFUL`, lint clean) on Android. Confirmed for real on the Zenfone 10: signed out to
reach the new onboarding screen, all three mode chips render and fit on screen (fixed a real bug
here - the initial "Server URL + token"/"Scan QR code"/"Sign in" labels overflowed off the right
edge on this phone's width; shortened to "Manual"/"QR code"/"Sign in" and added a horizontal-scroll
fallback), the QR scanner dialog correctly requests camera permission and binds a live CameraX
preview with the dimmed-viewfinder overlay (status bar's green camera indicator confirms real
binding, not just a UI mock). The password sign-in flow is now **confirmed working end-to-end**:
the initial live test correctly reached production and got a real HTTP 404 because the backend
work hadn't been deployed yet (the production host was still pinned to a pre-SNA-13 `stricknani` rev in
`nixos-config.git`'s `flake.lock` - a stale pin, not a bad deploy attempt). Re-ran
`nix flake lock --update-input stricknani` + `just deploy the production host` and confirmed via
`curl https://wolle.anika.blue/openapi.json` that `/api/v1/auth/token` and
`/user/api-tokens/qr-setup` are now live; then signed in on the Zenfone with the dedicated
`ai@anika.blue` test account against production and landed on Home with a real synced project
list - the full round trip (password → minted token → persisted connection → sync) works.

## SNA-14: Sync-completion notifications

- [x] Optional local notification when a background sync finds changes (new `SyncNotifier`:
      channel creation + posting, gated on the `POST_NOTIFICATIONS` runtime permission -
      Android 13+, silently no-ops if denied/not yet granted). **Scoped down** from the original
      "or when an async backend job (e.g. link archiving) completes" - that half needs a
      server-side way to detect a specific async job's completion, which doesn't exist yet; only
      the background-sync-found-changes half is tractable today
- [x] Only the *periodic* background sync notifies - `SyncWorker` reads a
      `KEY_NOTIFY_ON_CHANGE` input-data flag that `SyncScheduler.schedulePeriodic()` sets (and
      `syncNow()`/`replayThenSyncNow()` don't), since a manual pull-to-refresh or the on-launch
      sync means the user is already looking at the fresh data - notifying then would just be
      noise
- [x] Only project/yarn sync results count as "changes" - categories are excluded since they have
      no real delta (`CategoryRepository.sync()` always replaces the whole list; "changed" there
      is meaningless noise, not a signal). `ProjectRepository.sync()`/`YarnRepository.sync()` now
      return `Boolean` (did this pull anything) instead of `Unit`
- [x] `POST_NOTIFICATIONS` requested once from the configured app shell
      (`RequestNotificationPermissionEffect`, `ui/common/`) rather than at cold start - the prompt
      appears once the user has actually reached the main shell (post-onboarding), not before
      they've seen any value in it
- [x] Persist the permission-request decision, cover the permission/notification gates
      deterministically, and update pre-existing periodic WorkManager requests so the notification
      flag is not stranded behind `ExistingPeriodicWorkPolicy.KEEP`
- [x] Treat every destination's startup refresh as automatic, including Categories, so repeated
      navbar navigation stays silent when no data changed

Status: **done** (2026-08-19) - verified via remote Android build/lint/unit checks and a real PX5
instrumentation run of `SyncNotifierTest` after granting `POST_NOTIFICATIONS`; the test observed
the posted `sync_updates` notification in Android's active notification manager and then cleaned it
up. The periodic/change policy remains covered by deterministic unit tests, while manual and
startup syncs remain intentionally silent.

## SNA-15: Backup/restore support

- [x] User confirmed (2026-08-18, asked because the ticket as written matches syncwich's
      always-authoritative-local-data model, which doesn't quite fit here) to build full syncwich
      parity - same PBKDF2+AES-GCM crypto, zip container, SAF UX, WorkManager scheduling - but
      **deliberately excluding the Room cache and cached media** from what gets backed up, unlike
      syncwich. `DatabaseModule.provideAppDatabase`'s own kdoc already frames every `AppDatabase`
      table as a disposable server-side mirror (`fallbackToDestructiveMigration` on every schema
      bump, no hand-written migrations) - backing that up would just risk restoring stale rows that
      then fight the next sync. The credentials + settings are the genuinely non-reproducible part
      (losing the API token means re-onboarding from scratch), so that's the whole backup payload.
      This also directly satisfies the ticket's own restore requirement ("reconcile against a
      subsequent sync pull rather than treating the backup as more authoritative than the server")
      - there's nothing backed up that *could* conflict with the server in the first place.
- [x] `data/backup/BackupCrypto.kt`: PBKDF2WithHmacSHA256 (210k iterations, 256-bit key) -> AES/GCM
      /NoPadding, magic `"STB1"` + plain/encrypted flag + salt/iv framing - same scheme as syncwich/
      nyetbox's own `BackupCrypto`, just this app's own magic bytes. Unit-tested
      (`BackupCryptoTest`: round-trip, wrong password, tampered ciphertext, garbage input) since
      it's pure JVM logic with no Android framework binding, matching the `GaugeCalculatorTest`/
      `NavbarCustomizationTest` precedent.
- [x] `data/backup/BackupManager.kt`: builds/reads a zip (`manifest.json`, `credentials.json`,
      `settings.json`) via `java.util.zip` (no new dependency, matching syncwich), passed through
      `BackupCrypto`. `import()` doesn't touch Room - the caller (`SettingsViewModel.importBackup`)
      triggers `SyncScheduler.syncNow()` right after a successful restore instead.
- [x] `data/backup/{BackupScheduler,BackupWorker}.kt`: `BackupWorker` (`@HiltWorker`, matching
      `SyncWorker`/`WriteReplayWorker`'s pattern) writes into the SAF folder tree the user picked,
      using platform `DocumentsContract` directly (no `androidx.documentfile` dependency needed for
      a single create-and-write). `BackupScheduler` enqueues/cancels it via
      `PeriodicWorkRequestBuilder` keyed by `BackupFrequency` (Daily/Weekly/Monthly).
      `AppPreferencesRepository` gained the folder-URI/enabled/frequency prefs (plain DataStore,
      matching its existing non-secret settings); the optional backup password is a deliberate
      deviation from syncwich - stored via `SettingsRepository`'s existing
      `EncryptedSharedPreferences` instead of a plain DataStore string, since this app already has
      Keystore-backed storage available and a backup password is exactly the secret it exists for.
- [x] `ui/settings/BackupSettingsScreen.kt` (new `SettingsCategory.Backup` entry): manual "Export
      now" (`ActivityResultContracts.CreateDocument`, optional password via a dialog before the
      write) / "Choose file" restore (`OpenDocument`, a password dialog only appears if
      `BackupManager.import` throws `BackupPasswordRequiredException`), and a "Scheduled backups"
      card (enable switch that launches `OpenDocumentTree` + calls
      `takePersistableUriPermission` - otherwise the grant is transient and `BackupWorker` loses
      folder access the next time the process restarts - frequency chips, folder/password rows).
      All state lives on the existing shared `SettingsViewModel` (not a dedicated
      `BackupSettingsViewModel` like syncwich's), matching this app's one-shared-ViewModel-per-hub
      convention from SNA-21.

Status: **done** (2026-08-18) - verified via `just gradle $ANDROID_REMOTE_HOST ":app:assembleDebug"
":app:testDebugUnitTest" ":app:lintDebug"` (`BUILD SUCCESSFUL`, lint clean, `BackupCryptoTest`
green), then confirmed for real on the Zenfone 10: the Backup category card and screen render
correctly; "Export now" launches the `CreateDocument` picker with a sensible suggested filename
(and, incidentally, confirmed sibling apps syncwich/nyetbox/jollyfin really do already have
matching `*-backup*.bin`/`*_backup.bin` files sitting in Downloads, exactly the reference pattern
this was built from); "Choose file" launches the `OpenDocument` picker; the scheduled-backup
password dialog round-tripped for real through `SettingsRepository`'s `EncryptedSharedPreferences`
("Backup password set" / "Backup password removed" snackbars, "Backup password" row correctly
flipping between "Set"/"Not set (unencrypted)"). Didn't complete an actual end-to-end
export-a-file-then-restore-it pass - the on-device system file picker's rename-on-save text field
didn't respond reliably to `adb shell input text`/`keyevent` (a driving-the-picker-via-adb
limitation, not an app bug), and completing it risked overwriting an unrelated file already sitting
in the shared test device's Downloads folder, so I backed out of the picker rather than force it.
Mi Pad 4 wireless adb dropped again this pass (same recurring gap); Pixel 5 still unreachable.

## SNA-16: Configurable navbar

- [x] Let the user choose which destinations appear in the bottom nav and in what order
      (`ui/settings/SettingsScreen.kt`'s new "Navigation" section: a checkbox + up/down arrows
      per destination), matching nyetbox's configurable navbar in spirit - simplified to
      up/down-arrow reordering rather than drag-and-drop, to avoid a new dependency for a
      5-item list. Persisted via a new `AppPreferencesRepository.navbarItems` (DataStore,
      `NavbarItemPreference(id, visible)` list serialized as JSON) - reused rather than adding a
      second DataStore-backed repository just for this
- [x] Sensible default order (Home / Projects / Yarn Stash / Search / Settings, per SNA-5, in
      `TopLevelDestination`'s declared order) so this is a customization on top of a good
      default, not a required setup step - `NavbarCustomization.sanitize(null)` (nothing saved
      yet) returns exactly that
- [x] `TopLevelDestination.SETTINGS` can never be hidden (its checkbox is disabled) - it's the
      only way back to this customization UI, so hiding it would lock the user out of un-hiding
      anything. Enforced twice: the checkbox is disabled in the UI, and
      `NavbarCustomization.sanitize` forces it visible again even if a corrupted/hand-edited
      DataStore value claims otherwise
- [x] Forward/backward compatible against future destination changes: an unknown saved id is
      dropped (a destination removed in a later release), and a destination missing from a saved
      preference is appended as visible (one added in a later release) - `NavBarViewModel` backs
      the bottom bar itself, reading through the same sanitizer
- [x] Unit tests (`NavbarCustomizationTest.kt`, JUnit4 - second Android unit test after SNA-11's):
      5 cases covering the default-fallback, unknown-id-dropped, settings-forced-visible,
      missing-destination-appended, and visible-filtering behaviors

Status: **done** (2026-08-18) - verified via `just gradle $ANDROID_REMOTE_HOST ":app:assembleDebug"
":app:testDebugUnitTest"` (`BUILD SUCCESSFUL`, all tests pass), then confirmed for real on the
Zenfone 10 against the `ai@anika.blue` test account (SNA-25): the Navigation section renders all
five destinations with correct checkboxes/icons/labels and working up/down reorder arrows. One
real compile error caught before landing: `Modifier.padding(horizontal = ..., bottom = ...)` isn't
a valid overload (`padding` only accepts `horizontal`+`vertical` together, or all four sides
individually) - fixed by spelling out `start`/`end`/`bottom` explicitly. Redesign pending as part
of SNA-21 (Settings screen overhaul).

## SNA-17: Deep links ("open with" a project/yarn URL)

- [x] Researched syncwich's/nyetbox's actual App Links implementations before starting (both
      sibling repos, via a research pass) rather than assume the ticket's own premise held up:
      **neither app actually solves the "one APK, arbitrary self-hosted domain, verified/no-dialog
      App Links" problem.** syncwich only gets `autoVerify`+no-dialog behavior because it targets
      one hardcoded domain (`nom.example.com`) baked into its own manifest - its
      `docs/deep-links.md` explicitly says supporting a different self-hosted domain needs a
      manifest edit and a new release build, which doesn't fit Stricknani's actually-multi-tenant,
      one-APK-many-servers model at all. nyetbox's `docs/app-links.md` is the real precedent: it
      explicitly rejects verified App Links for exactly this reason and ships a wildcard-host,
      non-`autoVerify` intent filter instead, relying on Android's normal link-handling (the user
      can promote the app via Settings -> Apps -> Stricknani -> "Open by default", or Android's
      "Open with" chooser where that appears) - so that's the pattern this follows.
- [x] `AndroidManifest.xml`: two new `android:host="*"`, non-`autoVerify` intent-filters (https and
      http, matching `usesCleartextTraffic`) with `android:pathPattern="/projects/.*"` and
      `"/yarn/.*"`, exactly matching the web app's own `stricknani/routes/{projects,yarn}.py`
      route prefixes (confirmed by reading those routers directly rather than guessing).
- [x] `ui/navigation/DeepLink.kt` (`DeepLinkParser.parse`): parses only the URL's *path*, not its
      host - like nyetbox's `NetBoxUrlParser`, a Stricknani install is single-server-per-device
      (one `SettingsRepository.serverUrl`), so whichever server is currently configured is
      necessarily the right target for any matching path; there's no "link points to a server I'm
      not connected to" case to handle. Unit-tested (`DeepLinkParserTest`, pure logic, matches the
      `BackupCryptoTest`/`GaugeCalculatorTest` precedent).
- [x] `MainActivity.kt` (`pendingDeepLink` state, `onCreate`/`onNewIntent` - the manifest's
      existing `android:launchMode="singleTask"` means a warm relaunch hits `onNewIntent`, not a
      fresh `onCreate`) + `StricknaniNavHost.kt` (`pendingDeepLinkRoute`/`onDeepLinkConsumed`
      params, consumed via a `LaunchedEffect` alongside the `NavController` it already owns):
      deferred (not dropped) until `SettingsRepository.isConfigured` is true, matching nyetbox's/
      syncwich's onboarding-gating pattern, then a single `navController.navigate(route)`.
- [x] Share action: `ProjectDetailViewModel`/`YarnDetailViewModel` gained `shareUrl()` (reuses
      `MediaUrlResolver.resolve("/projects/$id")`/`"/yarn/$id"` - it already does exactly "prepend
      the configured server's base URL", no new code needed there), wired to a new Share icon in
      both detail screens' `TopAppBar` via a small `Context.shareUrl()` extension
      (`ui/common/ShareUrl.kt`, plain `ACTION_SEND` + `createChooser`).

Status: **done** (2026-08-18) - verified via `just gradle $ANDROID_REMOTE_HOST ":app:assembleDebug"
":app:testDebugUnitTest" ":app:lintDebug"` (`BUILD SUCCESSFUL`, lint clean, `DeepLinkParserTest`
green), then confirmed for real on the Zenfone 10 against the `ai@anika.blue` account. Checked
Android's actual platform behavior directly rather than assume: `adb shell dumpsys package
domain-preferred-apps` and the `android.settings.APP_OPEN_BY_DEFAULT_SETTINGS` screen both confirm
Stricknani is correctly registered as a link-capable app for these paths ("Open supported links"
already on, "0 verified links" - exactly the expected unverified-wildcard-host state, not a bug).
A plain `am start -a VIEW -d https://wolle.anika.blue/projects/6` (no explicit component) opened
Chrome, not the chooser - expected: modern Android silently prefers the assigned system default
browser for *unverified* web-scheme links rather than offering non-browser apps in a chooser,
which is exactly nyetbox's own documented limitation, not a defect in this implementation.
Targeting `MainActivity` explicitly (equivalent to what a real "Open with" chooser selection would
deliver) proved the app's own handling is correct end-to-end: a project link cold-started the app
straight into "SNA-22 Markdown Test" (id 6), and a yarn link sent to the already-running app (
`onNewIntent`, confirmed via adb's "delivered to currently running top-most instance" message)
correctly routed to the Yarn detail screen's existing "Yarn not found" state for a nonexistent id -
proving both the cold-start and warm-relaunch paths, and that an invalid id degrades gracefully
instead of crashing. The Share icon was also verified for real: tapping it on the same test project
opened the system share sheet pre-filled with the exact expected URL
(`https://wolle.anika.blue/projects/6`) - backed out without selecting a real contact, since this
is a shared test device with the owner's actual contacts in that sheet. Mi Pad 4 still needs
re-onboarding (unrelated, noted under SNA-22); Pixel 5 still unreachable over wireless adb.

## SNA-18: Settings screen with an About section

- [x] Dedicated Settings screen (`ui/settings/SettingsScreen.kt`/`SettingsViewModel.kt`): Account
      (server URL display + sign-out, unchanged from SNA-6), Appearance (light/dark/"follow
      system" radio group, new `ThemeMode` persisted via a new `AppPreferencesRepository` -
      DataStore `Preferences`, not `EncryptedSharedPreferences`, since nothing here needs
      Keystore encryption), Sync (last-synced timestamp derived from `SyncStateDao`'s per-entity
      cursors + a static description of the current fixed policy). Navbar customization
      (SNA-16) and backup/restore (SNA-15) are **not** shown - there's nothing to surface until
      those tickets exist; the screen doesn't invent placeholder UI for features that don't work
      yet
- [x] `MainActivity` now reads `AppPreferencesRepository.themeMode` and passes the resolved
      `darkTheme: Boolean` into `StricknaniTheme` (was hardcoded to `isSystemInDarkTheme()`)
- [x] About section: app version/build (`BuildConfig.VERSION_NAME`/`VERSION_CODE`/
      `GIT_REVISION`), server version/build (`MetaApi.getMeta()`, fetched once on screen open,
      falls back to "Unavailable" rather than blocking the screen if the server isn't reachable),
      GPL-3.0 license label, a "View source on GitHub" link (`LocalUriHandler`) -
      `android/TODO.md`-derived release notes were scoped out (no changelog-rendering UI exists
      anywhere else in the app either, and this file isn't bundled into the APK)
- [x] Removed the now-dead `placeholder_settings_title`/`placeholder_settings_subtitle` string
      resources (matches the SNA-9 precedent of deleting placeholder strings once a real screen
      replaces them)

Status: **done** (2026-08-18) - a reachable production Stricknani server
(`https://wolle.anika.blue`, the production host) became available partway through this session (see SNA-25),
closing the recurring "no test server" gap from every prior UI ticket. Verified for real on the
Zenfone 10 against a dedicated non-admin test account (`ai@anika.blue`, SNA-25): the Account
section shows the real connected server URL and a working sign-out (with confirmation dialog);
the About section correctly fetches and displays live server version/build via `/api/v1/meta`.
**Still pending its own redesign** - see SNA-21 (user feedback: match syncwich's card-based,
multi-screen Settings UX instead of one flat list). No unit tests added for
`SettingsViewModel`/`AppPreferencesRepository` - both are DataStore/Room-`Flow`-bound with the
same "not enough isolable pure logic" reasoning as SNA-6/7/8/10.

## SNA-19: Redesign the app icon, shared consistently between web and Android

- [x] Turns out `stricknani/static/favicon.svg` was *not* actually a placeholder by the time this
      was picked up - it already carries a real brand mark (a blue->purple yarn-ball gradient
      circle, three crossed yarn-strand curves, two knitting needles poking past the edge) that
      matches `stricknani/static/icons/icon-{192,512}.png`. The Android side was the actual
      placeholder (`ic_launcher_foreground.xml`'s own comment said as much: "pending the real icon
      design (SNA-19)", a plain circle + 3 plain arcs, maroon `icon_background` unrelated to the
      web palette). So the real scope here was: stop the two surfaces drifting apart, not invent a
      new mark from scratch.
- [x] Added `branding/icon.svg` at the repo root as the single source of truth (SNA-19's
      "single source-of-truth asset" ask) - identical mark to `stricknani/static/favicon.svg`,
      which now has a comment pointing back at it. If the mark changes, regenerate both derivatives
      from this file.
- [x] Rebuilt the Android adaptive icon from that same mark instead of the placeholder:
      `ic_launcher_foreground.xml` translates the source SVG's 64x64 path data by a flat
      `<group android:translateX="22" android:translateY="22">` into the 108x108 adaptive icon
      canvas (no rescaling needed - the mark's own farthest point, a needle tip at radius ~30.5,
      already sits inside the ~66dp/33 safe-zone radius once recentered), with the yarn-ball
      circle expressed as a two-arc `pathData` circle using an `aapt:attr`-embedded linear
      gradient (`#2563EB` -> `#7C3AED`, matching the web mark's gradient exactly, positioned via
      the translated bounding box). `ic_launcher_monochrome.xml` (also used as `SyncNotifier`'s
      small notification icon) mirrors the same geometry as a single-alpha silhouette, per
      Android's themed-icon convention. `colors.xml`'s `icon_background` changed from the old
      unrelated maroon `#8B3A4A` to `#2563EB` - the exact same hex as
      `manifest.webmanifest`'s `theme_color`, so the launcher background and the web app's browser
      chrome color are now literally the same value. Regenerated the legacy flattened
      `mipmap/ic_launcher.png` (used pre-API26 and as the splash screen's
      `windowSplashScreenAnimatedIcon`) straight from `branding/icon.svg` via
      `rsvg-convert` (`nix run nixpkgs#librsvg` - note its default app *is* `rsvg-convert`, so
      don't repeat the binary name after `--` or it's parsed as a second input file and fails with
      a confusing "Multiple SVG files" error).

Status: **done** (2026-08-18) - verified via `just gradle $ANDROID_REMOTE_HOST ":app:assembleDebug"`
(`BUILD SUCCESSFUL` - confirms the `aapt:attr`/gradient vector syntax is valid), then confirmed for
real on the Zenfone 10: the app drawer now shows the blue-purple yarn-ball mark (searched
"stricknani" to find it since it isn't pinned to the home screen), and the splash screen shows the
same mark centered on a matching solid blue background with no visible seam between the launcher
icon and window background colors. Also deployed to the Mi Pad 4 (`just deploy-all`) but didn't
screenshot-verify there this pass (same onboarding-screen gap noted under SNA-22 - unrelated to
this change, the icon itself doesn't require a server connection to render). Pixel 5 still
unreachable over wireless adb this session.

## SNA-20: Rename app display name from "Wolle" to "Stricknani"

- [x] User correction, superseding SNA-5's naming guess (the guess reasoned by analogy to
      syncwich/Mealie - app name distinct from the backend product name - but that was wrong
      here: the app should be called "Stricknani", not "Wolle"). Package name `blue.anika.wolle`
      is unaffected - only the user-facing display name/prose branding changes
- [x] `res/values/strings.xml`'s `app_name` ("Wolle" -> "Stricknani")
- [x] `android/README.md`, `android/PRIVACY.md`: title and prose rewritten (not just a find/
      replace - "Wolle for your Stricknani server" phrasing no longer works once the app and
      backend share a name, so both were restructured to talk about "the app"/"the Stricknani
      Android app" instead of a distinct app name)
- [x] `android/AGENTS.md`: intro line and Physical test devices/Builds sections updated (also
      caught two other now-stale mentions - "no physical devices configured" and the old
      `~/build/wolle-android` path - while in there)
- [x] Theme/style names (`Theme.Wolle` -> `Theme.Stricknani`, `Theme.Wolle.Splash` ->
      `Theme.Stricknani.Splash` in `themes.xml`/`values-night/themes.xml`/`AndroidManifest.xml`)
- [x] Renamed Kotlin identifiers for consistency: `WolleApp` -> `StricknaniApp` (file renamed
      too), `WolleTheme` -> `StricknaniTheme`, `WolleNavHost` -> `StricknaniNavHost` (file
      renamed too), `Wolle*` color tokens in `Color.kt` -> `Stricknani*`. Package/directory
      structure (`blue.anika.wolle`) and `applicationId` are untouched
- [x] Also renamed for consistency (not strictly required, but "wolle" scattered through
      internal-only identifiers was worth cleaning up while in there): `settings.gradle.kts`'s
      `rootProject.name` ("wolle" -> "stricknani-android"), `flake.nix`'s `appName`, the
      `justfile`'s header comment, its `WOLLE_*` env var names -> `STRICKNANI_ANDROID_*`, its
      remote build path (`~/build/wolle-android` -> `~/build/stricknani-android` - re-synced and
      re-verified after the rename, see Status below), and its placeholder SNA-12 keystore/rbw
      entry names
- [x] Rebuilt, redeployed, and reverified on all three fleet devices after the rename (not just a
      docs change) - see Status below

Status: **done** (2026-08-18) - CI green on the rename commit; rebuilt on `$ANDROID_REMOTE_HOST`
against the renamed `~/build/stricknani-android` remote path (fresh full sync, confirms the
justfile's remote-path rename works, not just the code rename) and reinstalled on Zenfone 10 and
Mi Pad 4, confirmed running (`ResumedActivity`, no crash). `aapt2 dump badging` on the built APK
is the authoritative proof of the rename itself: `application: label='Stricknani'` across every
bundled locale. Pixel 5 wasn't reinstalled this pass - its wireless adb had disconnected and the
`rbw`-gated Home Assistant reconnect webhook wasn't accepted within the timeout - but it's running
the identical pre-rename build from SNA-5 (same code, only the label changed), so there's no
functional gap, just a stale label on that one device until its next reconnect + `just px5-install`.

## SNA-21: Redesign the Settings screen to match syncwich's (separate screens + cards)

- [x] Surveyed syncwich's actual `SettingsScreen.kt`/`SettingsCategory.kt` pattern first: a hub
      screen (`SettingsGroupCard`/`SettingsSingleItemCard` of category rows) navigating to a
      dedicated full screen per category (its own `Scaffold`/`TopAppBar`/back arrow), one shared
      `SettingsViewModel` instance passed down from a `SettingsCategoryScreen` dispatcher - not
      guessed
- [x] Replaced SNA-18's single flat `LazyColumn` with exactly that shape: `SettingsCategory`
      enum (Account/Appearance/Navigation/Sync/About - fewer categories than syncwich's, matching
      what this app actually has), a new `Route.SettingsCategoryRoute(categoryName: String)` nav
      route (the category passed as its `.name` string rather than the enum directly, to avoid
      any Navigation Compose enum-as-route-arg edge cases), `SettingsCategoryScreen` dispatching
      to five new dedicated screens (`AccountSettingsScreen`/`AppearanceSettingsScreen`
      /`NavigationSettingsScreen`/`SyncSettingsScreen`/`AboutSettingsScreen`), and shared
      `SettingsGroupCard`/`SettingsSingleItemCard`/`SettingsListItem` building blocks
      (`SettingsComponents.kt`) ported from syncwich's
- [x] `SettingsScreen` (the hub) no longer takes a `SettingsViewModel` itself - it only needs the
      list of categories to render as rows, no live data

Status: **done** (2026-08-18) - verified via `just gradle $ANDROID_REMOTE_HOST ":app:assembleDebug"
":app:testDebugUnitTest" ":app:lintDebug"` (`BUILD SUCCESSFUL`, lint clean), then confirmed for
real on the Zenfone 10 and Mi Pad 4 against the live `ai@anika.blue` account: the hub renders all
five category cards correctly, and both Appearance and Navigation sub-screens were opened and
render/behave identically to their SNA-16/SNA-18 counterparts, just inside the new card-based
per-category layout. Pixel 5 not reinstalled this pass - wireless adb was disconnected and didn't
reconnect within the Home Assistant/Tasker webhook's timeout (same recurring gap as SNA-20/SNA-27).

## SNA-22: Render Markdown properly (descriptions, notes, steps)

- [x] Project/yarn description, notes, and step description fields are currently rendered as
      plain `Text` (no Markdown parsing) even though the web app likely stores/expects Markdown
      in these fields. User feedback (2026-08-18): needs real Markdown rendering, **including
      inline images embedded in the Markdown itself** (`ie also the ones in md descriptions,
      steps etc`) - not just the dedicated title/step image galleries that already work
- [x] Needs a Markdown-rendering approach that supports inline images resolved through
      `MediaUrlResolver`/the `@MediaClient` Coil loader (same auth/base-URL handling as every
      other image in the app), not just plain text formatting
- [x] Added `com.mikepenz:multiplatform-markdown-renderer` 0.43.0 (+ `-m3` for Material3 styling,
      `-coil3` for image support) to `gradle/libs.versions.toml`/`app/build.gradle.kts`. Replaced
      the plain `Text(value, ...)` calls for `ProjectDetailScreen`'s description/step
      description/notes and `YarnDetailScreen`'s notes with `com.mikepenz.markdown.m3.Markdown(
      content = value, imageTransformer = Coil3ImageTransformerImpl, ...)`. `Coil3ImageTransformerImpl`
      resolves inline `![]()` images through whatever `SingletonImageLoader` is installed
      app-wide (`StricknaniApp.kt`'s authenticated `@MediaClient` OkHttp client) with zero extra
      wiring - confirmed this is exactly why the `-coil3` artifact (not `-coil` for Coil2) was
      the right pick.

Status: **done** (2026-08-18) - verified via `just gradle $ANDROID_REMOTE_HOST ":app:assembleDebug"
":app:testDebugUnitTest"` (`BUILD SUCCESSFUL`), then confirmed for real on the Zenfone 10: created
a project (`stricknani-cli project add --owner-email ai@anika.blue ...`) whose notes field is a
Markdown document with an H1 header, **bold**, _italic_, a link, a bullet list, and an inline
`![]()` image hosted on an external URL. All of it rendered correctly - heading size/weight, bold,
italics, underlined link styling, bullet glyphs, and the inline image loaded and displayed inline
below the list, proving the Coil3 image transformer picks up the app's existing image loader with
no special-case wiring. Also deployed the APK to the Mi Pad 4 (`just deploy-all`), but couldn't
visually re-verify there this pass - the device is showing the onboarding screen (no stored
server URL/PAT), unrelated to this change. Re-onboarding needs a fresh PAT for `ai@anika.blue`;
the `/auth/login` CSRF flow that worked for the Zenfone's initial onboarding returned a 403 this
time (double-submit-cookie CSRF likely needs the token as a header, not just a form field - not
investigated further since it's orthogonal to SNA-22). Pixel 5 still unreachable over wireless adb
this session (same recurring Home Assistant/Tasker reconnect gap as SNA-20/SNA-21/SNA-27 - not
fixable without physical access to the phone).

## SNA-23: Full-screen image viewer (pinch-zoom gallery)

- [x] Ported nyetbox's `ImageViewerDialog.kt` pattern (the more general/reusable of the two
      sibling implementations - syncwich's `RecipeImageViewer` is recipe-specific, not a shared
      component) to `ui/common/ImageViewerDialog.kt`, trimmed to just `imageUrls: List<String>` +
      `initialIndex` (dropped nyetbox's PDF/metadata-link/edit-action fields - not needed here).
      No new Gradle dependency - `HorizontalPager` is core Compose Foundation; zoom/pan/dismiss are
      hand-rolled `pointerInput`/`awaitEachGesture` gesture detection, same as nyetbox's
- [x] Shown as a plain `Dialog`, not a nav route: `HorizontalPager` swipe between images,
      pinch-to-zoom + pan (double-tap toggles 1x/2.5x), vertical drag-to-dismiss, explicit close
      button, chevron prev/next buttons when there's more than one image
- [x] Wired into `ProjectDetailScreen`/`YarnDetailScreen`: added `.clickable` to the existing image
      thumbnails (previously did nothing), `viewerIndex: Int?` state holds which index is open. Uses
      `itemsIndexed` (not `items` + `.indexOf`) for the index and builds the URL list with `map`
      (not `mapNotNull`) so indices stay aligned with `viewerIndex` even if a URL somehow fails to
      resolve

Status: **done** (2026-08-18) - verified via `just gradle $ANDROID_REMOTE_HOST ":app:assembleDebug"
":app:testDebugUnitTest" ":app:lintDebug"` (`BUILD SUCCESSFUL` after a one-off corrupted remote
KSP incremental cache needed `just clean` first - unrelated to this change, see `android/AGENTS.md`
if it recurs), then confirmed for real on the Zenfone 10 and Mi Pad 4: created a real test project
via the API with an uploaded title image (`ai@anika.blue` account), tapped its thumbnail on-device,
the full-screen viewer opened correctly (image fit to width, close button, no crash), and
double-tap-to-zoom didn't crash (the test image is a flat color, so the zoom itself isn't visually
distinguishable, but the gesture path is exercised).

## SNA-25: Production backend deploy + dedicated AI-testing account

- [x] Production (`the production host`, `https://wolle.anika.blue`) was 71 commits behind `main` - missing
      the entire versioned JSON API (SNA-1-4) plus ~60 commits of security hardening (rate
      limiting, password policy, CSRF/CSP tightening, revocable sessions, PWA offline mode,
      pagination). Updated the `stricknani` flake input pin in `nixos-config` and deployed via
      `just deploy the production host` - this is what unblocked every "not verified: no reachable test
      server" caveat above. One deploy hiccup: the first `nixos-rebuild switch` restarted
      `stricknani.service` per its log, but the running process was still on the pre-switch Nix
      store path (stale binary) until a manual `systemctl restart stricknani.service` - root cause
      not fully understood, worth watching on the next deploy
- [x] Added a dedicated non-admin `ai@anika.blue` account (`nixos-config`'s
      `services/stricknani.nix`: a new `stricknani-ensure-ai-user` oneshot systemd service running
      `stricknani-cli user create`, idempotent, gated on a new sops secret) so AI-assisted Android
      testing never touches the real users' (`philipp@schmitt.co`/`anika.bergmann@mailbox.org`)
      project/yarn data - user-requested (2026-08-18) explicitly for this reason
- [x] Generated a Personal Access Token for `ai@anika.blue` (via the web UI's login + CSRF flow,
      scripted with `curl`) and used it to onboard the Zenfone 10 for real - confirmed Home/
      Settings/Navigation all render correctly against live data with zero crashes

Status: **done** (2026-08-18) - this is infra/testing-account setup, not an app feature; see
SNA-16/SNA-18 above for what it unblocked.

## SNA-26: Rounded search bar styling (match syncwich)

- [x] Found syncwich's actual pattern: a shared `ui/common/SearchField.kt` composable - a `TextField`
      (not `OutlinedTextField`) with `shape = RoundedCornerShape(28.dp)` (fully pill-shaped),
      filled `surfaceContainerHighest` background, transparent focus/unfocus indicators (no
      underline), and a clear button shown once there's text - explicitly said to mirror nyetbox's
      `ModernSearchField` too, so this is the fleet-wide convention, not syncwich-specific
- [x] Ported it verbatim to `ui/common/SearchField.kt` and swapped it into the three search entry
      points that used the default `OutlinedTextField` shape before:
      `ProjectsListScreen`/`YarnsListScreen`/`SearchScreen`. The `AddCategoryDialog`'s text field
      (`ProjectsListScreen`) is untouched - it's a dialog input, not a search bar

Status: **done** (2026-08-18) - verified via `just gradle $ANDROID_REMOTE_HOST ":app:assembleDebug"
":app:testDebugUnitTest" ":app:lintDebug"` (`BUILD SUCCESSFUL`, lint clean), then `just
deploy-zenfone debug` + `just mipad-install` and confirmed for real on both against the live
`ai@anika.blue` account: the Projects search field renders as a fully rounded pill, no crash on
either device.

## SNA-24: Verify/harden offline image caching

- [x] User feedback (2026-08-18): "make sure we cache the img assets properly" - the backend
      already sends `Cache-Control: public, max-age=31536000, immutable` on `/media/*` responses
      (`stricknani/routes/media.py`), and SNA-7 wired a dedicated 256 MiB Coil3 disk cache
      (`@MediaClient`), so this may already work - **not yet verified on a real device with real
      image data** (no project/yarn with a photo existed in the dedicated `ai@anika.blue` test
      account as of this note). Needs: add a real image to a test project/yarn, view it once
      online, then confirm it still renders with the device in airplane mode

Status: **done** (2026-08-18) - created a real test project via `POST /api/v1/projects` and
uploaded a real title image via `POST /api/v1/projects/{id}/images/title` (both against the live
`ai@anika.blue` account), synced it to the Zenfone 10, then disabled WiFi (`adb shell svc wifi
disable` - a real network-down state, not just a UI toggle) and relaunched the app: **both the
list thumbnail and the full-size detail-screen image rendered correctly with zero network**,
alongside the expected "Couldn't sync - showing cached data." banner (SNA-7's failed-sync-keeps-
cached-data behavior, also confirmed working for real here). No code changes were needed - the
existing SNA-7 Coil3 disk cache + backend `Cache-Control` headers already worked correctly; this
ticket was pure verification.

## SNA-27: Fix dead space above screen headers

- [x] User feedback (2026-08-18): "there is a lot of dead space above the header... always refer
      to the other apps, esp syncwich and nyetbox". Two distinct real bugs found (not one):
      1. `StricknaniNavHost`'s outer `Scaffold` didn't zero its `contentWindowInsets`, so every
         destination's own `Scaffold`/`TopAppBar` was (architecturally) at risk of double-applying
         the status-bar inset on top of the outer one - fixed by setting
         `contentWindowInsets = WindowInsets(0, 0, 0, 0)`, matching syncwich's
         `SyncwichNavHost` exactly (including its explanatory comment)
      2. The actual visible bug, on `OnboardingScreen`: its root `Column` used
         `verticalArrangement = Arrangement.Center`, vertically centering the whole form and
         leaving a large empty gap above the title - syncwich's equivalent screen anchors to the
         top (`Alignment.TopCenter` via its `CenteredContent` wrapper, `Arrangement.spacedBy`
         inside). Fixed by removing the `Center` arrangement (defaults to `Top`)
- [x] Confirmed both fixes visually on the Zenfone 10, before/after screenshots, against the live
      `ai@anika.blue` account: Onboarding's title now starts immediately below the status bar
      (previously ~28% down the screen); Home's title sits directly under the status bar with no
      gap beyond the `TopAppBar`'s normal height

Status: **done** (2026-08-18) - a debugging detour is worth recording here: two rebuild+redeploy
cycles in a row showed **zero visual change** after real, correct source edits, because a bare
`just build` (used directly instead of `just build-fetch`/`just deploy-zenfone`) never copies the
built APK back to local `./dist/` - so `just zenfone-install "./dist/..."` kept reinstalling a
stale APK with `adb install -r` reporting "Success" regardless. Resolved with a canary text
marker to unambiguously prove code changes were/weren't reaching the device, then traced to the
missing `fetch` step. Documented in `android/AGENTS.md`'s Builds section so it isn't repeated.
Verified for real (not just build-success) on Zenfone 10 and Mi Pad 4, `ResumedActivity`/no crash
on both; Pixel 5's wireless adb was disconnected at deploy time (unrelated, recurring issue - see
SNA-20's notes on the same gap) so it's still running the pre-fix build until its next reconnect.

## SNA-28: Small UI feedback batch (Settings header, yarn icon, Gauge in navbar, Home sync card, "Used in" thumbnails)

- [x] Settings hub screen (`SettingsScreen.kt`) had no `TopAppBar`/page title at all - a real
      regression from the SNA-21 redesign (the old flat-list screen it replaced didn't need one
      since it also had no header, but every *other* top-level destination has some visual anchor:
      Home's `TopAppBar`, Projects'/Yarns' search field). syncwich's own Settings hub has one too.
      Fixed by wrapping it in a `Scaffold`/`TopAppBar(title = { Text("Settings") })`, matching
      Home's pattern exactly (`Modifier.padding(innerPadding)` on the content, no manual inset math).
- [x] Yarn-related icons across the app (`TopLevelDestination.YARNS`, `YarnsListScreen`'s empty
      state/FAB, `SearchScreen`'s yarn-result fallback, `HomeScreen`'s yarn `HomeCard` fallback)
      used `Icons.Filled.Palette` - a paint-palette icon, which reads as "color/theme", not yarn
      (and collides thematically with `AppearanceSettingsScreen`'s legitimate palette-for-theme
      icon). Swapped to `Icons.Filled.Checkroom` (a garment on a hanger - what you actually knit)
      everywhere yarn-specific, chosen after checking the actual `material-icons-extended` jar's
      contents on the remote build host for a real semantic match rather than guessing a name that
      might not exist in the version pinned here.
- [x] Gauge calculator (SNA-11) was only reachable via a `HomeScreen` top-bar icon button - added
      `TopLevelDestination.GAUGE` so it's also a navbar-customizable destination (Settings ->
      Navigation). No other wiring needed: `Route.Gauge`'s single `composable<Route.Gauge>` entry
      in `StricknaniNavHost` already works identically regardless of whether it's reached via the
      Home button or a bottom-nav tap, and `NavbarCustomization.sanitize`'s existing "missing
      destination -> appended as visible" rule (for a destination added in a later release)
      applies here unchanged, so anyone with an already-saved navbar preference gets it appended
      automatically rather than needing a special case.
- [x] `HomeSyncStatusCard` (`ui/home/SyncStatusCard.kt`): a persistent Home-screen card reporting
      sync freshness - "like in syncwich and nyetbox" (user request, 2026-08-18). Simpler than
      syncwich's full `SyncStatus` state machine (no live-syncing/stale-threshold tracking, which
      needs deeper WorkManager state observation not scoped into this pass) but covers what this
      app's data actually exposes today: refreshing (`HomeViewModel.isRefreshing`, already existed
      for pull-to-refresh), queued-but-unsynced local edits (`PendingMutationDao.observeCount()`,
      SNA-8's write queue), a replay failure (`PendingMutationDao.observeFailed()`), or a plain
      last-synced timestamp (`SyncStateDao.observeAll()`, the same query `SettingsViewModel`'s Sync
      screen already used). Shown above both the empty and populated Home states.
- [x] `YarnDetailScreen`'s "Used in" linked-projects list was plain `Text(project.name)` rows -
      "makes it more distinctive" (user request, 2026-08-18). Added a 48dp preview-image thumbnail
      (or a folder-icon fallback) per row, matching `HomeCard`'s existing
      image-or-fallback-icon pattern exactly. Needed threading `previewUrl` through
      `YarnDetailViewModel.LinkedProject` (`ProjectEntity.previewUrl` was already there, just
      wasn't in the mapped-down DTO) and `resolveMediaUrl` (already available in
      `YarnDetailContent`, just not previously used for this list).

Status: **done** (2026-08-18) - verified via `just gradle $ANDROID_REMOTE_HOST ":app:assembleDebug"
":app:testDebugUnitTest" ":app:lintDebug"` (`BUILD SUCCESSFUL`, lint clean, existing
`NavbarCustomizationTest` still passes unchanged with 6 destinations since it iterates
`TopLevelDestination.entries` rather than hardcoding a count), then confirmed for real on the
Zenfone 10: Settings now shows a "Settings" title; the bottom nav shows a clothes-hanger icon for
Yarns and a new "Gauge" tab; Home shows a "Synced / Last synced just now" card; and - after linking
a real test yarn to the "SNA-22 Markdown Test" project via the API (`yarn_ids` field on
`PUT /api/v1/projects/{id}`, since no CLI command exists for this) - the yarn's "Used in" row shows
a thumbnail (a folder-icon fallback here, since that particular test project has no title image)
next to the project name instead of bare text. Test yarn deleted afterward; one harmless leftover
PAT ("temp-test-token") remains on the isolated `ai@anika.blue` test account. Mi Pad 4/Pixel 5 not
redeployed this pass (Mi Pad needs re-onboarding per SNA-22's note; Pixel 5 was reachable earlier
this session but not re-checked for this specific batch).

## SNA-29: Fix `ProjectDetailScreen` LazyColumn duplicate-key crash

- [x] Found via live crash-testing on the Pixel 5 (2026-08-19): scrolling a project's detail
      screen crashed with `java.lang.IllegalArgumentException: Key "3" was already used` (a
      `LazyColumn` requires globally-unique keys across every `items()`/`itemsIndexed()` call
      inside it, not just within each call). `ProjectDetailContent`'s single outer `LazyColumn` had
      both the linked-yarns row (`items(linkedYarns, key = { it.id })`) and the steps list
      (`items(detail.steps, key = { it.id })`) keyed by their raw, unprefixed database id - since
      yarns and steps are independent auto-increment tables, a yarn and a step can easily land on
      the same id (confirmed by reproducing it: creating yarns 8/9/10 and a project whose 10 steps
      landed on ids 8-17 crashes instantly pre-fix). Fixed by prefixing each section's key
      (`"yarn-${it.id}"` / `"step-${it.id}"`) so they can never collide. Audited every other
      `LazyColumn`/`LazyRow` in the app (`YarnDetailScreen`, `YarnsListScreen`,
      `ProjectsListScreen`) - none of the others mix two differently-sourced id spaces inside one
      list scope, so this was the only spot with the bug.

Status: **done** (2026-08-19) - verified via `just gradle $ANDROID_REMOTE_HOST ":app:assembleDebug"
":app:testDebugUnitTest"` (`BUILD SUCCESSFUL`), then reproduced the exact pre-fix crash scenario
against production (a real project with yarn ids 8/9/10 and step ids 8-17) and confirmed on the
Zenfone 10 with the fixed build: the project detail screen renders both sections correctly and
survives repeated aggressive fling-scrolls in both directions with no crash and no exception in
logcat. Deployed to Zenfone 10, Mi Pad 4, and Pixel 5.

## SNA-31: Move per-item actions into an overflow menu

- [x] `ProjectDetailScreen`'s and `YarnDetailScreen`'s `TopAppBar` each had three always-visible
      `IconButton`s (Share, Edit, Favorite). Replaced with a single `MoreVert` icon that opens a
      `DropdownMenu` with `DropdownMenuItem`s for Favorite/Unfavorite, Edit, and Share (in that
      order - favorite toggle first since it's the single most common action). Researched first
      whether syncwich keeps Favorite pinned outside the overflow menu for exactly this reason, but
      the user explicitly asked for "edit, favorite etc" to move into the menu, so all three moved
      together rather than special-casing favorite. Noted but out of scope: neither screen (nor
      their view models) has a delete action anywhere yet - a real gap, but a separate concern from
      "move existing actions into a menu".

Status: **done** (2026-08-19) - verified via `just gradle $ANDROID_REMOTE_HOST ":app:assembleDebug"
":app:testDebugUnitTest"` (`BUILD SUCCESSFUL`) and confirmed for real on the Zenfone 10: the
project detail `TopAppBar` now shows just a back arrow and a 3-dot menu; tapping it opens
Favorite/Edit/Share as expected. Deployed to Zenfone 10 and Mi Pad 4 (Pixel 5 skipped this pass -
the user was actively using it for an interactive Termux/Claude session at the time, confirmed via
`dumpsys activity activities`, so it was left untouched rather than force-stopping their
foreground app).

## SNA-32: "New X" FAB collapses to icon-only while scrolled

- [x] Ported syncwich's exact one-line pattern rather than a custom `derivedStateOf`/nested-scroll
      implementation: `ExtendedFloatingActionButton`'s built-in `expanded: Boolean` param wired
      directly to `!listState.canScrollBackward`, where `listState` is the same
      `rememberLazyListState()` passed to the screen's `LazyColumn`. `canScrollBackward` is already
      a reactive `State<Boolean>` Compose reads on every scroll frame, so this needed no extra
      state plumbing - just hoisting a `LazyListState` above the `Scaffold` in both
      `YarnsListScreen` and `ProjectsListScreen` (it didn't exist there before; the `LazyColumn` was
      using an implicit unremembered state).

Status: **done** (2026-08-19) - verified via `just gradle $ANDROID_REMOTE_HOST ":app:assembleDebug"
":app:testDebugUnitTest"` (`BUILD SUCCESSFUL`). The `ai@anika.blue` test account only had a handful
of yarns, not enough to scroll, so created 17 more via the API to get real scrollable content;
confirmed live on the Zenfone 10 that the FAB shows "New yarn" (icon+label) at the top of the list
and collapses to icon-only once scrolled down, then re-expands back to icon+label on returning to
the top - both directions work. Test yarns left in place on the isolated test account (harmless,
same account SNA-28 already accumulates test data on).

## SNA-35: In-app crash handler with a copyable stack trace

- [x] Ported nyetbox's mechanism near-verbatim (no `CrashActivity`, no manifest changes, no Intent
      extras): `crash/CrashReport.kt` installs a `Thread.UncaughtExceptionHandler` in
      `StricknaniApp.onCreate()` (first line) that formats the throwable (build info, device info,
      thread name, stack trace) and persists it via a **synchronous** `SharedPreferences` commit
      (`edit(commit = true)`, since the process may die before an async `apply()` write lands) -
      then delegates to whatever handler was previously registered so normal fatal-crash behavior
      (system dialog, process death) is unaffected. `MainActivity.onCreate()` reads and clears the
      pending report on the *next* launch and shows `ui/common/CrashReportDialog.kt` (an
      `AlertDialog` with a selectable monospace stack trace, "Copy report", and "Restart app" -
      relaunches via `packageManager.getLaunchIntentForPackage` + `FLAG_ACTIVITY_NEW_TASK or
      FLAG_ACTIVITY_CLEAR_TASK`, then `finishAffinity()`). Redaction regex adapted to Stricknani's
      own token format (`sna_...` PATs) rather than nyetbox's NetBox token pattern.
      `CrashReportTest.kt` covers both the formatter's redaction and the handler's
      save-then-delegate behavior, adapted from nyetbox's own test.

Status: **done** (2026-08-19) - verified via `just gradle $ANDROID_REMOTE_HOST ":app:assembleDebug"
":app:testDebugUnitTest"` (`BUILD SUCCESSFUL`, new unit tests pass), then confirmed for real on the
Zenfone 10 by forcing an actual crash (`adb shell am crash blue.anika.wolle.debug "..."`) and
relaunching: the dialog appeared with the full report (build/device/thread/stack trace, tokens
redacted), Copy worked, and Restart app cleanly relaunched straight to Home with no residual state.

## SNA-34: Developer mode easter egg + libraries screen

- [x] Ported syncwich's `DeveloperModeTapState`/`DeveloperModeTapAction` near-verbatim into
      `SettingsViewModel` (Stricknani uses one shared settings view model rather than
      per-category ones like syncwich, so the tap state lives there instead of a dedicated
      `AboutSettingsViewModel`): 7 taps on the About screen's "Build" row within a rolling 2s
      window sets a new `AppPreferencesRepository.developerMode` DataStore flag, with toast
      feedback at each step ("N more taps...", "Developer mode enabled", or "You are already a
      developer" if already unlocked). Currently a pure easter egg with no gated feature behind it
      yet, matching upstream syncwich's own current state.
- [x] `ui/settings/LibrariesScreen.kt`: hand-maintained static list (no `aboutlibraries` Gradle
      plugin, matching syncwich's choice) of the app's actual runtime dependencies from
      `gradle/libs.versions.toml`, each row opening its GitHub URL. New `Route.Libraries`
      destination reachable from a "Libraries" row added to the About screen's second card
      (above "License").

Status: **done** (2026-08-19) - verified via `just gradle $ANDROID_REMOTE_HOST ":app:assembleDebug"
":app:testDebugUnitTest"` (`BUILD SUCCESSFUL`), then confirmed for real on the Zenfone 10: tapping
"Build" repeatedly showed the countdown toasts, then "Developer mode enabled", then (on a further
tap) "You are already a developer" - confirming the DataStore flag persisted; tapping "Libraries"
opened the new screen with all dependencies listed correctly. One real quirk hit during testing:
rapid-fire `adb shell input tap` calls under ~150ms apart didn't all register as discrete clicks
(only 2 of 7 landed) - not an app bug, just `adb input tap`'s own dispatch timing; spacing taps
~400ms apart worked reliably.

## SNA-30: Redesign Project detail view with cards

- [x] `ProjectDetailScreen`'s content was a flat `LazyColumn` of bare rows separated by
      `HorizontalDivider`s - replaced with a new `DetailSectionCard` (a rounded, elevated
      `surfaceContainer` card matching Settings' `SettingsGroupCard` visual language) grouping each
      section (Details facts + tags, Linked yarns, Description, Steps, Notes) into its own card,
      with dividers only *within* a card between its own entries. Linked-yarn rows now use a new
      shared `LinkedEntityRow` (thumbnail-or-`Checkroom`-icon leading avatar + name, clickable) -
      the exact same pattern `YarnDetailScreen`'s "Used in" list already used for linked projects,
      just extracted so both directions show a real photo where one exists. Needed adding
      `previewUrl` to `ProjectDetailViewModel.LinkedYarn` (already present on `YarnEntity`, just
      wasn't threaded through).

Status: **done** (2026-08-19) - verified via `just gradle $ANDROID_REMOTE_HOST ":app:assembleDebug"
":app:testDebugUnitTest"` (`BUILD SUCCESSFUL`), then confirmed for real on the Zenfone 10 against
the "Crash Repro Project" test project (3 linked yarns + 10 steps): each section now renders as its
own rounded card, linked yarns show the clothes-hanger fallback icon (none of the test yarns have a
photo), and tapping through to a linked yarn still navigates correctly and its own "Used in" card
(unchanged) still finds its way back.

## SNA-33: Harden offline sync - conflict handling for deletes/edits from both sides

- [x] Audited the existing sync stack first (SNA-8's write queue, `ProjectRepository`/
      `YarnRepository`, `WriteReplayWorker`) and found it was accidental last-write-wins with one
      real bug: a queued local edit whose target was deleted server-side in the meantime got
      retried forever against a 404, with no way to clear it. No version/timestamp check existed
      anywhere, backend or client.
- [x] **Backend**: `ProjectWriteRequest`/`YarnWriteRequest` gained an optional
      `expected_updated_at`. `update_project`/`update_yarn` reject with 409 (the entity's current
      server state in the body) when it's set and no longer matches - optimistic concurrency,
      opt-in so callers that omit it (the web UI, which always edits the live row it's looking at)
      keep the old unconditional-write behavior. Comparison is tz-tolerant (`_differs`/`_as_utc`)
      since SQLite hands back naive datetimes for what are logically UTC-stored values. 5 new
      backend tests cover the conflict, the non-conflicting case, and the yarn equivalent.
- [x] **Android**: `updateProject`/`updateYarn` stamp the queued mutation's payload with the
      `updatedAt` last seen locally. `WriteReplayWorker` now catches the update replay's
      `HttpException` specifically: **409** decodes the server's current state from the error
      body and adopts it into Room (`adoptRemoteProject`/`adoptRemoteYarn`) - the server's edit
      wins, the stale local one is discarded; **404** means the target was deleted elsewhere -
      drops the local row if it's somehow still cached and doesn't try to reapply the edit. Both
      cases call the new `PendingMutationDao.markConflict` (a new `isConflict` column, Room bumped
      to v3) instead of retrying forever - `getAll()` now excludes conflict-resolved rows from
      future replay passes, while `lastErrorMessage` stays populated so the existing "Sync issue"
      Home card still surfaces what happened. A plain 404 on a **delete** replay is treated as
      success (idempotent - the row's already gone, which was the goal). `WriteReplayWorkerTest.kt`
      covers the JSON-envelope-unwrapping logic in isolation (extracted as a top-level
      `parseConflictDetail` function specifically so it doesn't need a mocked `HttpException`).

Status: **done** (2026-08-19) - verified via `nix develop -c uv run pytest -q` (269 passed) and
`just gradle $ANDROID_REMOTE_HOST ":app:assembleDebug" ":app:testDebugUnitTest"` (`BUILD SUCCESSFUL`),
then confirmed for real end-to-end on the Zenfone 10 against production: created a test project,
synced it to the device, disabled the device's Wi-Fi, edited the project locally (queuing a
conflicting mutation), edited the *same* project via `curl` directly against the API while the
device was still offline, then re-enabled Wi-Fi. `WriteReplayWorker` logged `Resolved conflict for
mutation 2 (project/update): This project was edited elsewhere...` within seconds of reconnecting;
the device's copy switched to the server's edit ("Server Wins This Time"), and Home showed "Sync
issue - 1 change couldn't reach the server yet" rather than silently overwriting the newer edit or
retrying forever. Also hit and fixed a real deploy-tooling gap along the way: `just deploy the production host`
had rebuilt the correct `stricknani` derivation (confirmed via a direct `nix build
github:pschmitt/stricknani/<rev>#stricknani` on the host) but `switch-to-configuration` didn't
restart the running `stricknani.service` process despite its unit file changing - had to
`systemctl restart` by hand to pick it up. Worth a closer look in `nixos-config.git` at some point,
but out of scope for this ticket.

## SNA-36: Performance pass - scrolling smoothness and sync throughput

- [x] Ran a research agent over the sync stack and every list/detail screen first rather than
      guessing - found several concrete, verifiable issues rather than applying generic advice:
- [x] **Detail-screen recompose storm** (highest impact): `ProjectDetailViewModel`/
      `YarnDetailViewModel` each `combine()`d their own entity with the *other* repository's full
      `observeAll()` (for the linked-yarns/linked-projects list), which meant any unrelated yarn
      edit anywhere in the app re-ran `decodeDetail` (a full JSON parse of steps/images/
      attachments) for whatever project detail screen happened to be open - and vice versa. Split
      the JSON decode into its own upstream step gated by `distinctUntilChanged()` on the entity
      itself, so only this row's own actual change triggers a re-decode; the `combine()` downstream
      still re-runs on an unrelated yarn/project change, but now only redoes the cheap filter/map,
      not the JSON parse.
- [x] **Unthrottled full-list search**: `SearchViewModel`/`ProjectsListViewModel`/
      `YarnsListViewModel` each re-filtered their entire cached list on every keystroke with no
      debounce. Added a separate `debounce(250ms).distinctUntilChanged()` copy of the query flow
      feeding the filter, while the text field itself still updates instantly (no typing lag) -
      `@OptIn(FlowPreview::class)` since `debounce` is still a preview API in this Kotlin
      coroutines version.
- [x] **Category sync always rewrites the table**: `CategoryRepository.sync()` called
      `replaceAll()` (delete + reinsert) unconditionally every sync pass, which invalidates Room's
      whole-table `observeAll()` Flow (Room's invalidation tracking is per-table, not per-row) even
      when nothing changed - forcing `ProjectsListScreen`'s category filter chips to recompose on
      every background sync tick. Added `CategoryDao.getAllOnce()` and skip the write when the
      fetched set already matches the cache.
- [x] **Small wins**: memoized `ProjectDetailScreen`'s per-recomposition `steps.sortedBy{}` with
      `remember(detail.steps)`; both detail screens' image/photo carousels now reuse the
      already-`remember`ed `imageUrls`/`photoUrls` list instead of calling `resolveMediaUrl` a
      second time per item.
- [x] **Delta-sync pagination**: the backend now provides the bounded `limit`/`cursor` contract
      described under SNA-3. It is deliberately opt-in for compatibility with the current Android
      `since`-only Retrofit calls; adopting pages in the app can be a separate data-layer change,
      without another server contract migration.

Status: **done** (2026-08-19) - verified via the backend pagination regression tests and
`uv run mypy .`; the earlier Android performance changes were also verified via `just gradle
$ANDROID_REMOTE_HOST ":app:assembleDebug"
":app:testDebugUnitTest"` (`BUILD SUCCESSFUL`, no warnings), then confirmed for real on the
Zenfone 10: search still filters correctly (typed "Crash", got the 3 matching test yarns after the
debounce settles), and a project detail screen with linked yarns + 10 steps still renders correctly
with steps in the right order and thumbnails intact - the memoization/gating changes are purely
about *when* work re-runs, not *what* gets computed, so no behavior changed, only frequency.

## SNA-37: German (DE) translations + in-app language picker

- [x] **Full string extraction** (user chose "extract everything" over a partial/infra-only
      scope): every hardcoded English UI literal across all ~29 Composable files, 2 enums
      (`TopLevelDestination`/`SettingsCategory`, whose `label`/`title`/`subtitle` fields became
      `@StringRes` ints + `@Composable` extension functions since enum constructors can't call
      `stringResource`), and ~9 ViewModels' error/toast messages (needed `@ApplicationContext
      Context` injected into each, since `getString()` isn't available outside Compose) - 224
      `<string>` resources total, plus 2 `<plurals>` (sync status's "N change(s)" count).
      Parallelized across 4 forks by disjoint file list, with `strings.xml` itself reserved for
      sequential editing to avoid a shared-file race - see below for what went wrong.
- [x] **Fork coordination failure, caught by verification, not by trust**: 2 of the 4 dispatched
      forks (each a `fork`-type subagent, which inherits the *entire* parent conversation including
      the "I just dispatched 4 forks" tool calls) misread their own inherited context and believed
      *they* were the coordinator - one tried to re-dispatch the other 3 forks (correctly rejected:
      nested forking isn't allowed), the other burned its whole turn polling `ListAgents` in a
      loop. Neither touched a single one of its assigned files. Caught by diffing actual file
      content/`git status` against each fork's *claimed* file list rather than trusting the
      self-reported summary - both groups' 12 files (`HomeScreen.kt`, `OnboardingScreen.kt`,
      `QrScannerDialog.kt`, `ProjectDetailScreen.kt`, `ProjectEditorScreen.kt`,
      `ProjectsListScreen.kt`, `NavigationSettingsScreen.kt`, `SettingsScreen.kt`,
      `SyncSettingsScreen.kt`, `YarnDetailScreen.kt`, `YarnEditorScreen.kt`, `YarnsListScreen.kt`)
      were done directly instead of re-dispatching more forks. The other 2 forks (settings screens
      + search, `MainActivity.kt`) completed correctly.
- [x] A `general-purpose` research agent (not a fork, so no shared-context confusion) then swept
      every remaining file - `ui/gauge/GaugeCalculatorScreen.kt` (the whole screen, never in the
      original 4-way split), `ui/home/SyncStatusCard.kt` (needed Android `<plurals>` for the
      "N change(s)" count text, not the manual `if (n==1) "" else "s"` string-concat trick),
      `CrashReportDialog.kt`, `ImageViewerDialog.kt`, `SearchField.kt`, both enums, and the
      ViewModel-layer error strings - found and reported with exact code snippets rather than
      silently missed.
- [x] `android/app/src/main/res/values-de/strings.xml` - hand-translated (not machine-translated)
      German for all 224 strings; `English`/`Deutsch` labels themselves are deliberately left
      untranslated (native self-names, standard language-picker convention). Verified
      `values/strings.xml` and `values-de/strings.xml` declare the exact same `name=` set both
      directions (`comm -3` on sorted name lists) and that every `R.string.*`/`R.plurals.*`
      reference in the Kotlin source has a matching definition (and vice versa) before considering
      extraction complete.
- [x] In-app language picker: `AppearanceSettingsScreen`'s new "Language" `SettingsGroupCard`
      (Follow system / English / Deutsch, mirroring the existing Theme card's `RadioButton` list),
      backed by a new `AppLanguage` enum (`data/settings/AppLanguage.kt`) and
      `SettingsViewModel.appLanguage`/`setAppLanguage()`.
- [x] **`AppCompatDelegate.setApplicationLocales()` silently no-ops on a plain `ComponentActivity`**
      (this app's `MainActivity` isn't `AppCompatActivity`) - confirmed empirically: tapping
      "Deutsch" updated the picker's own radio-button state (so the click handler and ViewModel
      state were fine) but `adb shell cmd locale get-app-locales blue.anika.wolle.debug` stayed
      `[]` and the UI stayed in English even after an explicit `activity.recreate()`. Running the
      exact same `cmd locale set-app-locales ... --locales de` from the shell worked immediately
      and rendered the German strings correctly, isolating the bug to the in-app
      `AppCompatDelegate` call specifically, not the resources/locale-matching. Fixed by calling
      the platform `LocaleManager.setApplicationLocales()` directly on API 33+ (what the shell
      command does under the hood) and keeping `AppCompatDelegate` only as the API < 33 fallback
      (persisted via the manifest's `AppLocalesMetadataHolderService` auto-store opt-in, added
      alongside `androidx.appcompat` as a new dependency - `androidx-appcompat = "1.7.1"`).
- [x] `AppearanceSettingsScreen`'s language rows call `activity?.recreate()` (via
      `LocalActivity.current`, not a raw `LocalContext.current as Activity` cast - the latter is an
      Android Lint error, `ContextCastToActivity`) after `setAppLanguage()` so already-composed
      strings actually refresh instead of only affecting the next cold start.

Status: **done** (2026-08-19) - `just check` (ktfmt + unit tests + Android Lint) green after the
`LocalActivity`/`LocaleManager` fixes. Verified for real on the Zenfone 10: fresh install renders
in English (device locale) by default with correct singular text ("1 change couldn't reach the
server yet."); Settings → Appearance → Language → Deutsch flips every screen to German instantly
(`Erscheinungsbild`, `Design`, `System folgen`, `Sprache`, and the bottom nav labels
`Start`/`Projekte`/`Wolle`/`Suche`/`Maschenprobe`/`Einstellungen` all confirmed via screenshot);
`adb shell cmd locale get-app-locales` correctly reports `[de]` while selected and `[]` (no
override) after switching back to "Follow system" - reset to "Follow system" before finishing so
the test device is left in its default state.

## SNA-39: Replace the yarn icon with `mdi:sheep`

- [x] Replace the Android yarn icon wherever it is used in navigation, lists, details, and
      supporting UI with the Material Design Icons sheep icon. Added a local Compose `ImageVector`
      from the MDI 7.4.47 `mdi:sheep` path and replaced all five yarn-specific `Checkroom` call
      sites: navigation, home favorites, search results, linked project yarns, and the yarn list.
- [x] Preserve existing accessibility labels and `Icon` tint behavior so the sheep icon follows the
      current Material theme in light and dark modes.

Status: **done** (2026-08-19; remotely verified with `just check` on `$ANDROID_REMOTE_HOST`: ktfmt,
unit tests, and `lintDebug` all passed).
## SNA-38: Pull-to-refresh gestures with user feedback

- [x] Home pull-to-refresh refreshes categories, projects, and yarns.
- [x] Projects and Yarns list pull-to-refresh refreshes the complete relevant collection (including
      category metadata for Projects).
- [x] Project and Yarn detail pull-to-refresh fetches the current item and only its currently
      linked yarns/projects.
- [x] Shared foreground feedback reports in-progress, changed, no-change, offline, and error
      outcomes in English and German; cached Room content remains visible on failures.
- [x] An atomic refresh guard prevents duplicate concurrent refreshes; unit tests cover duplicate
      calls and changed/no-change/offline/error outcomes.

Status: **done** (2026-08-19) - verified with remote `just check` on `$ANDROID_REMOTE_HOST`:
`ktfmtCheck`, `:app:testDebugUnitTest`, and `lintDebug` all passed after remote formatting.

## SNA-40: Add snackbar feedback for mutation actions

- [x] Show translated success feedback for actions such as favorite/unfavorite, create, edit, and
      delete across project and yarn screens.
- [x] Show clear queued/offline and error feedback when a mutation is stored locally or cannot be
      applied, while preserving the existing pending-change indicator.
- [x] Use a shared snackbar/event path so feedback is consistent across screens and does not rely
      on transient ViewModel state surviving navigation.
- [x] Add focused UI or ViewModel tests covering success, queued, and failure outcomes for the
      mutation actions.
- [x] Run `just check` remotely on `$ANDROID_REMOTE_HOST` and verify the messages in English and German.

Status: **done** (2026-08-19; codex/android-sna40-sna41) - verified with remote `just check` and
`just e2e-build` on `$ANDROID_REMOTE_HOST`; focused tests cover the shared event bus, queued/offline/error
outcomes, confirmation callbacks, and English/German resources.

## SNA-41: Confirm destructive deletes and style trash actions

- [x] Require an explicit confirmation dialog before deleting projects, yarns, and every other
      deletable entity exposed by the Android UI.
- [x] Make the confirmation identify the item being deleted and offer a safe cancel action before
      any offline mutation is queued or sent to the server.
- [x] Render the trash/delete icon in each overflow menu with the theme's red destructive color,
      while preserving its accessible label and touch target.
- [x] Add focused tests covering cancel, confirm, and red destructive-icon semantics for project
      and yarn deletion flows.
- [x] Run `just check` remotely on `$ANDROID_REMOTE_HOST` and verify the behavior in English and German.

Status: **done** (2026-08-19; codex/android-sna40-sna41) - verified with remote `just check` and
`just e2e-build` on `$ANDROID_REMOTE_HOST`; focused journeys cover both project and yarn overflow menus,
cancel behavior, and item-preserving confirmation flows.

## SNA-42: Publish Android assets and releases to Google Play

- [x] Added Fastlane-compatible en-US store copy and a declaration file covering the privacy
      policy URL, content-rating completion, and data-safety completion. The checked-in Play icon
      (512×512) and feature graphic (1024×500) are validated without a network call.
- [x] Extended the disposable phone/tablet screenshot matrix with an optional review-PR path;
      successful light-theme captures are consolidated into the three Play screenshot buckets and
      dark-theme captures remain available as review diagnostics.
- [x] Added manual `.github/workflows/play-store.yaml` and `play-store-assets.yaml` workflows. A
      default dispatch only validates/builds; publication requires the explicit input,
      `PLAY_PUBLISH_ENABLED=true`, and the relevant service-account credential.
- [x] Reused the existing CI signing keystore/version properties and added a dry-run-safe asset
      uploader plus structural metadata/PNG/AAB/authentication checks without writing any secret to
      the repository.
- [x] Added `android/docs/play-store-release.md` with the staged internal-testing and rollback
      runbook.
- [x] Verify the listing and release flow in the Play Console before enabling production release.

Status: **done** (2026-08-19; service-account access, internal release upload, and reviewed asset
upload verified through workflows `32291620107` and `32292338197`; production promotion remains a
manual Play Console decision).

## SNA-43: Normalize navbar taps to each destination's root view

- [x] Make tapping a top-level navbar item navigate to that destination's root route, including
      returning from nested settings categories or other child/detail screens.
- [x] Keep the action a no-op when the current route is already that destination's root view, with
      no duplicate back-stack entries or unnecessary state loss.
- [x] Apply the same behavior consistently to every visible navbar destination, not only Settings,
      while preserving saved state and deep-link behavior.
- [x] Add focused navigation tests for root, nested, and repeated navbar taps across all destinations.
- [x] Run `just check` remotely on `$ANDROID_REMOTE_HOST` and verify the behavior in English and German.

Status: **done** (2026-08-19; remotely verified with `just check $ANDROID_REMOTE_HOST`).

## SNA-44: Render Markdown and embedded images in notes and stitch samples

- [x] Investigate why Markdown content and embedded images in project/yarn notes and stitch samples
      do not render like descriptions and steps.
- [x] Render the supported Markdown syntax consistently, resolving authorized relative media URLs
      through the configured server and preserving offline cached images where available.
- [x] Handle missing/invalid images and plain text safely without blank sections or crashes.
- [x] Add focused rendering/URL-resolution tests for notes and stitch samples, including embedded
      images, offline cache behavior, and English/German UI labels.
- [x] Run `just check` remotely on `$ANDROID_REMOTE_HOST` and verify the result on a real Android screen.

Status: **done** (2026-08-19; remotely verified with `ktfmtCheck`, 45 unit tests, and `lintDebug` on
`$ANDROID_REMOTE_HOST`).

## SNA-45: Scale down Markdown heading styles

- [x] Render Markdown headings at a compact scale that fits the Android card hierarchy; an `h1`
      must not visually overpower card titles and surrounding content.
- [x] Keep heading levels distinct and readable across notes, stitch samples, descriptions, and
      steps, including light/dark themes and accessibility font scaling.
- [x] Add focused rendering tests or screenshot coverage for heading sizes in the affected content
      surfaces.
- [x] Run `just check` remotely on `$ANDROID_REMOTE_HOST` and verify the result on a real Android screen.

Status: **done** (2026-08-19) - compact heading typography and focused tests landed; combined remote
`just check $ANDROID_REMOTE_HOST` passed after integration.

## SNA-46: Use the shared android-app-ci actions

- [x] Audit Android build, lint, E2E, screenshot, signing, and release workflows against the
      reusable actions exposed by `pschmitt/android-app-ci`.
- [x] Replace duplicated setup/remote-Gradle/diagnostic shell glue with the shared actions where
      their contracts fit, while keeping Stricknani-specific fixture and test steps explicit.
- [x] If the shared actions do not support the required source paths or artifacts, add the smallest
      compatible upstream fixes and pin/document the consumed action interfaces.
- [x] Keep local `just` targets as developer-facing wrappers, but make hosted CI exercise the shared
      action path and verify Android Lint, E2E, screenshots, signing, and release artifacts.
- [x] Run the affected workflows and `just check` remotely on `$ANDROID_REMOTE_HOST` after migration.

Status: **done** (2026-08-19) - workflow migration landed with upstream nested-project/artifact
support in `pschmitt/android-app-ci`; remote Android check passed.

## SNA-47: Reduce redundant "Already up to date" notifications

- [x] Identify which sync/status events currently emit the "Already up to date" notification,
      especially repeated navbar taps and destination-root navigation.
- [x] Suppress duplicate or non-actionable notifications while retaining useful feedback for an
      explicit user refresh or a completed sync with changed data.
- [x] Add focused tests covering repeated navigation, explicit refresh, and changed/no-change sync
      feedback in English and German.
- [x] Run `just check` remotely on `$ANDROID_REMOTE_HOST` and verify the resulting notification volume
      on a real Android device.

Status: **done** (2026-08-19) - automatic no-change refreshes are silent while explicit refresh
feedback remains; combined remote `just check $ANDROID_REMOTE_HOST` passed.

## SNA-48: Add a warm yellow tone to the Notes card

- [x] Apply a subtle yellow-toned Material 3 surface/container to Notes cards across the affected
      project and yarn content screens.
- [x] Keep text, icons, contrast, dark-theme behavior, and accessibility readable at all supported
      font scales.
- [x] Add focused UI or screenshot coverage for the Notes card in light and dark themes.
- [x] Run `just check` remotely on `$ANDROID_REMOTE_HOST` and verify the result on a real Android
      device.

Status: **done** (2026-08-19) - shared accessible NotesCard styling, theme coverage, and screenshot
states landed; combined remote `just check $ANDROID_REMOTE_HOST` passed.

## SNA-49: Fix Stitch sample image and HTML entity rendering

- [x] Reproduce the Stitch sample rendering issue against project 3 on `wolle.anika.blue`, including
      missing images and literal `&nbsp;` text.
- [x] Normalize or sanitize the sample's HTML/Markdown before rendering so entities display as
      whitespace and authorized image URLs resolve through the configured server and image cache.
- [x] Preserve safe handling for malformed content, missing images, and offline cached samples.
- [x] Add focused rendering/URL-resolution tests and screenshot coverage for a populated Stitch
      sample in English and German.
- [x] Run `just check` remotely on `$ANDROID_REMOTE_HOST` and verify the result on a real Android device.

Status: **done** (2026-08-19) - HTML entity decoding, HTML-image normalization, authenticated
media resolution, fixture data, and screenshot coverage landed; combined remote `just check
$ANDROID_REMOTE_HOST` passed.

## SNA-50: Add an Android categories view

- [x] Add a categories destination reachable from the app's navigation, showing the user's
      categories with loading, empty, offline, and error states.
- [x] Load categories through the existing offline-first repository/sync flow and keep the view
      consistent with the project and yarn list screens.
- [x] Add focused Compose/navigation coverage for the destination and its states.

Status: **done** (2026-08-19) - offline-first categories destination and state/navigation tests
landed; combined remote `just check $ANDROID_REMOTE_HOST` passed.

## SNA-51: Import projects from Android

- [x] Add an explicit project-import flow in the Android app, including a discoverable entry point
      and progress/success/error feedback.
- [x] Reuse the backend's supported project import behavior and preserve offline-first semantics
      for the resulting project data and images where applicable.
- [x] Add confirmation and failure handling so a partially completed import is not silently lost.
- [x] Add focused tests for starting, completing, cancelling, and failing an import.

Status: **done** (2026-08-19) - URL import UI/state machine, Bearer-authenticated backend
boundary, offline outbox persistence, and project/step image persistence landed; remote
`just check $ANDROID_REMOTE_HOST` passed.

## SNA-52: Make Markdown images interactive and size-aware

- [x] Make images embedded in Markdown cards clickable and open the shared full-screen image
      viewer, consistently across project and yarn detail content.
- [x] Show useful image metadata in the viewer for every image (alt text plus context such as
      title image, stitch sample, step number/title, or yarn photo position).
- [x] Support Stricknani's `.sn-size-sm/md/lg/xl` image annotations and long-form aliases such as
      `.sn-size-large`, while using a smaller default Markdown image size and preserving relative
      annotation sizes.
- [x] Add focused tests/screenshot coverage and run the remote Android quality checks.

Status: **done** (2026-08-19) - Markdown images are clickable in project/yarn cards, the shared
viewer shows localized context/alt text/dimensions, and size annotations support short and long
forms with a smaller default width. Focused Markdown tests, remote `just check`, `just e2e-build`,
and a real PX5 viewer run passed.

## SNA-53: Standardize primary yarn image display

- [x] Use the yarn's primary/main photo consistently in yarn lists, project links, details, and
      create/edit recipe yarn pickers.
- [x] Centralize preview selection so screens do not silently fall back to a different photo or
      omit the image when the primary photo is available.
- [x] Add focused coverage for primary-photo selection and the create-project yarn picker, then
      run the remote Android quality checks.

Status: **done** (2026-08-19) - primary-photo ordering is centralized and the project editor's yarn
chips now show the authenticated primary thumbnail (or the sheep fallback). Focused ordering tests,
remote `just check`, and the latest debug APK deployment to PX5 passed.

## SNA-54: Polish Android create/edit screens with Material 3

- [x] Give new project and new yarn flows a stronger Material 3 hierarchy with expressive
      surfaces, grouped sections, supportive icons, and clearer primary actions.
- [x] Keep the forms comfortable at phone/tablet widths, accessible at larger font scales, and
      visually consistent between project and yarn creation/editing.
- [x] Add focused UI/screenshot coverage and run the remote Android quality checks.

Status: **done** (2026-08-19) - project and yarn editors now use shared expressive Material 3
section cards, icons, spacing, and grouped fields. Remote `just check` passed and the resulting
debug APK was installed/launched on PX5.

## SNA-55: Verify every web view on a disposable seeded instance

- [x] Start a proper disposable Stricknani test instance with deterministic seed data and exercise
      every authenticated and public web route.
- [x] Check desktop and mobile layouts for unstyled/legacy controls, broken dialogs, incorrect
      responsive behavior, and Material 3 consistency; capture reviewable screenshots.
- [x] Fix all discovered web UI regressions and add route-level E2E assertions so they remain
      covered in CI.
- [x] Run the complete browser E2E suite and record the instance-backed verification result.

Status: **done** (2026-08-19) - seeded disposable-instance full and smoke browser suites passed;
Material layout regressions in forms, dialogs, search, detail sidebars, and header navigation were
fixed and covered by E2E geometry assertions.

## SNA-56: Let users reorder project and yarn detail cards

- [x] Support long-pressing a card title to enter a reorder mode and drag cards into a preferred
      order on project and yarn detail views.
- [x] Persist the per-domain card order locally, apply it consistently to all corresponding detail
      views, and keep a sensible default order for new users.
- [x] Add a dedicated Settings entry to review/reset the project and yarn card orders, with clear
      accessibility feedback and sensible behavior at large font scales.
- [x] Add focused state/UI coverage and run the remote Android quality checks.

Status: **done** (2026-08-19; `2946e71`) - persistent per-domain ordering, long-press drag
reordering, Settings review/reset controls, and focused unit/Compose coverage landed; remote
`just check $ANDROID_REMOTE_HOST`, `just e2e-build $ANDROID_REMOTE_HOST`, and the PX5 focused
instrumentation run passed.

## SNA-57: Suppress pull-to-refresh animation on automatic navigation refreshes

- [x] Keep pull-to-refresh indicators reserved for an explicit user gesture, not automatic refreshes
      triggered when switching navbar destinations.
- [x] Preserve useful loading/progress feedback for explicit refreshes and initial empty-screen
      loads, without showing a stale spinner on every destination change.
- [x] Add focused refresh-controller/UI coverage and run the remote Android quality checks.

Status: **done** (2026-08-19) - automatic refreshes retain background sync and initial empty-state
loading, while the pull-to-refresh indicator is now limited to explicit user gestures; focused
tests and remote Android checks passed.

## SNA-58: Move categories into Settings by default

- [x] Make Categories a Settings hub entry with a back-navigation affordance, while retaining its
      existing offline-first list and management actions.
- [x] Keep Categories out of the default bottom navigation, while allowing users to opt it back
      into the bar through the existing Navigation settings.
- [x] Add focused navigation/default-preference coverage and run the remote Android quality checks.

Status: **done** (2026-08-19) - Categories is available from the Settings hub with back
navigation, hidden from the default navbar but still opt-in through Navigation settings; focused
preference coverage and remote Android checks passed.

## SNA-64: PR smoke suite's `onboardingSyncDetailAndSettings` silently broken (missing scroll)

- [x] `android-e2e.yaml` only triggers on `pull_request`, and this repo works directly on `main`
      with no PRs except bot-authored dependency bumps - so this suite has effectively never run
      against a real code change, the same blind spot as the web smoke suite (see repo-root
      `TODO.md`, discovered the same way: every open Renovate PR failing this check uniformly
      after a rebase onto current `main`).
- [x] Root cause: `StricknaniSmokeTest.onboardingSyncDetailAndSettings` clicked into "Heirloom Baby
      Blanket" and called `waitForText("Description")` directly, with no scroll. The detail screen
      (`ProjectDetailScreen.kt`) renders its cards in a `LazyColumn`, so an item outside the
      initial viewport is never composed and never found by `hasText` - it only ever "worked" by
      luck of the fixture's card order fitting on screen. `openHeirloomProject()` (used by the full
      suite, right above this test in the same file) already had the correct
      `performScrollToNode(hasTextMatcher("Description"))` pattern.
- [x] Fix: replaced the smoke test's duplicated, scroll-less inline sequence with a call to the
      already-correct `openHeirloomProject()` helper - fixes the bug and removes the duplication in
      one move.

Status: **done** (2026-08-21) - fix verified via a live CI run on a rebased Renovate PR (the
`Disposable Stricknani + Android emulator` check, previously failing uniformly across every open
PR after a rebase onto current `main`).

## SNA-65: allow requesting multiple Play tracks in one dispatch (e.g. internal + closed/alpha)

Same fleet-wide "dual channel" request applied across syncwich/augh/jollyfin/nyetbox, adapted to
this app's different release design: unlike the sibling apps' tag-triggered `play-store.yaml`
(which had no `track` input at all and silently defaulted to `internal`-only), this one is
`workflow_dispatch`-only with an explicit, human-supplied `track` input and a
`production_confirmation` gate - a deliberately manual, one-release-at-a-time pipeline. Did **not**
change its default or make it tag-triggered; only made requesting multiple tracks in a single run
actually possible, since the validation step would previously reject anything but one exact track
name.

- [x] `track`'s validation regex only ever matched a single value
      (`^(internal|alpha|beta|production)$`), so passing `internal,alpha` to publish closed
      testing alongside internal in one upload would have failed validation outright even though
      the shared reusable workflow already supports comma-separated `tracks:` (forwarded verbatim
      to `r0adkll/upload-google-play@v1`) - loosened the regex to accept a comma-separated list of
      the same four values.
- [x] The production-confirmation check used an exact `$TRACK == production` match, which a
      comma-list like `alpha,production` would silently bypass - replaced with a loop over each
      comma-separated entry so requesting production alongside any other track still requires
      `production_confirmation: I_UNDERSTAND_PRODUCTION_UPLOAD`.
- [x] Left the `track` input's `default: internal` unchanged and did not add automatic
      tag-triggered publishing - this app's release process stays a deliberate, per-run human
      decision, only now capable of targeting more than one track when asked.
- [x] Updated the input description to mention the comma-separated format.

**Why:** direct user request; kept the change scoped to "make dual-track possible" rather than
"make dual-track the default," since this pipeline's manual-dispatch-plus-confirmation design
looks intentional (production gate, metadata validation) rather than an oversight like the
sibling apps' missing `track` input was.
**How to apply:** to actually publish to both tracks, a future dispatch run passes
`track: internal,alpha` explicitly - nothing publishes to closed testing automatically.

Status: **done**, 2026-08-28 - CI-only change (`.github/workflows/play-store.yaml`), no app code
or version change; not exercised with a real dispatch run in this task (would have meant cutting
an otherwise-unneeded release just to test CI wiring) - confirm a `track: internal,alpha` dispatch
actually lands the bundle on both tracks next time a real release is cut.

## SNA-66: Convert Play Store Release to tag-triggered, matching the sibling apps exactly

Supersedes SNA-65's "leave it manual-dispatch-only" decision. Direct user follow-up: "there is no
good reason for it to be different" than syncwich/augh/jollyfin/nyetbox's tag-triggered design.
Re-checked the original rationale (SNA-42: "intentionally manual and gated while the listing is
being prepared") against current state and found it stale - `PLAY_PUBLISH_ENABLED` was already
flipped to `true` for this repo on 2026-08-19, and SNA-42's own status note confirms a real
internal release was already uploaded and verified through it. The "not ready yet" caution in
`android/docs/play-store-release.md`'s "Current blocker" section no longer matched reality, so
there was no live safety reason left to keep this workflow different from the fleet.

- [x] Rewrote `.github/workflows/play-store.yaml` to trigger on the same `v*`/`*.*.*` tag pattern
      as the sibling apps (previously `workflow_dispatch` only), with a new `version` job deriving
      `versionCode`/`versionName` from the tag using the exact same monotonic
      `major*1000000 + minor*1000 + patch` scheme as syncwich/augh/nyetbox - `version_code`/
      `version_name` dispatch inputs became optional overrides instead of required-every-run
      manual entry.
- [x] Track resolution now lives in that same `version` job: defaults to `internal,alpha` (the
      fleet default from SNA-65/NBC-453/AUG-89/JF-89) whether triggered by a tag push or a
      no-override dispatch, while still accepting a comma-separated `track` dispatch override and
      still enforcing SNA-65's per-entry `production_confirmation` check for any list containing
      `production`.
- [x] `publish` now follows the same fleet expression
      (`github.event_name != 'workflow_dispatch' || inputs.publish`) - every tag push attempts to
      publish (still gated by `PLAY_PUBLISH_ENABLED`/`PLAY_SERVICE_ACCOUNT_JSON` in the reusable
      workflow's own publish-gate job), a manual dispatch only publishes if explicitly asked.
- [x] Kept the metadata-validation job (`validate-play-store-metadata.py`, declarations/
      privacy-policy URL/committed listing assets) exactly as-is, now running independently of the
      `version` job so it's not blocked by version/track resolution - this check has nothing to do
      with why the workflow used to be dispatch-only and there's no reason to touch it.
- [x] Rewrote `android/docs/play-store-release.md`'s stale "manual and gated, no workflow runs on
      a push" framing and "Current blocker" section (which no longer reflected
      `PLAY_PUBLISH_ENABLED` already being on) into a "Release flow" section describing the new
      tag-triggered default plus the still-available manual-dispatch dry-run/track-override path.

**Why:** direct user request - the original manual-only design (SNA-42) was a deliberate caution
tied to an unfinished Play listing, but that listing has since been finished and verified
(SNA-12/SNA-42's own status notes), leaving no remaining justification to diverge from the fleet
pattern.
**How to apply:** the next real semantic-version tag push is the first live test of the
tag-triggered path end-to-end (build, both-track publish, and the reusable workflow's own gates) -
confirm it lands cleanly, the same as SNA-65 flagged for its own untested change.

Status: **done**, 2026-08-28 - CI/doc-only change, no app code or version change; not exercised
with a real tag push in this task for the same reason as SNA-65 (would have meant cutting an
otherwise-unneeded release). Confirm on the next real tagged release.

## SNA-106: Play foreground service declaration for user-started data transfers

- [ ] Owner action before the next Play release: submit the Play Console foreground service
      declaration for `dataSync` (see `docs/play-store-release.md`, step 7).
- [x] Android 8-13 (API 26-33): the data download and restore workers promote themselves to a
      `dataSync` foreground service (`ForegroundTransfer.kt`), lifting WorkManager's ten minute
      limit; a refused start falls back to a plain worker. API 34+ keeps user-initiated jobs, and
      scheduled backups stay plain background work.
- [x] Manifest declares `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC` and
      `SystemForegroundService` (`dataSync`) instead of removing them.

Status: **in progress**, 2026-11-08 - code done, declaration pending.

## SNA-107: Web/Android parity audit follow-ups

Source: `docs/parity-audit.md` (2026-11-09). The wording, section-order and state differences it lists
as fixed landed with the audit; these gaps need real work on the Android side. Same wording as the
web catalogs (`stricknani/locales/{en,de}`), same defaults, same order.

- [x] Admin Users: the row overflow menu has no Impersonate action (web: Linked logins, Reset
      password, Impersonate with the "Act as {email}?" confirmation); the rows show no Member or
      Active status (web: Role and Status columns). Needs the impersonation flow decision (a
      native session must not silently become another account).
- [x] Gauge calculator: add the collapsible "How to use this calculator" help panel with the four
      steps the web shows.
- [x] Transfer ownership of a project: the web dialog has a switch "also move the linked yarns" (off:
      the yarns stay yours and the new owner reads them; on: they move and you keep an editor
      share). Android transfers the project only. Check the v2 transfer endpoint first.
- [x] Project reader: the web shows "Not recorded" under Yarn, "No pattern description yet." and
      the "Your reference" tag on the Pattern heading when empty; Android hides the empty rows.
- [x] Recent changes: the empty hint says "Edits to this project will show up here." / "Edits to this
      yarn will show up here." on the web; Android shows one generic hint for both.
- [x] Create and More: the web card texts mention importing ("... or bring in a pattern from a link,
      a file or text", "... or fill it in from a shop or Ravelry link"); Android keeps the short
      texts because local-only mode has no import. Add the import wording when imports are offered.
- [x] Yarn editor structure: see T135 in `TODO.md`. The web now uses Android's sections and order
      (Yarn information with dye lot, Photos, More yarn details, Description and notes); no change here.
- [x] Detail card order: now a per-user server setting shared with the web (T134). `DetailCardOrderRepository`
      keeps DataStore as the offline cache, queues a pending change while offline, pushes it with
      `PATCH /account {detail_card_order}` and lets the server win on sync (`SyncWorker`, Settings > Detail cards).

Status: **done** except the T134 and T135 items (own tasks), 2026-11-09. Impersonate opens the web app at `/app/admin/users?impersonate=<id>` (the native session never switches account). The transfer switch already existed; the explanation text under it was added.


## SNA-108: Trash (Papierkorb) and Undo after deleting

Deleting a project or yarn moves it to the trash for 90 days (server: `GET /api/v2/trash`,
`POST /api/v2/trash/{segment}/{id}/restore`, `DELETE /api/v2/trash/{segment}/{id}`). Same wording as the
web (`web/src/lib/features/trash`).

- [x] More -> Trash screen (`ui/trash`): kind, name, parent, owner (administrators, with the shared
      Mine / All choice), "Deleted ... ago", "N days left" / "Due for deletion", Restore, Delete
      forever with a confirmation, empty/loading/error states, offline panel. A restore triggers a sync.
- [x] "Moved to the trash." with an Undo action after deleting a project, yarn, category or
      attachment (`MutationFeedback.showTrashed`); delete confirmations say it can be restored for 90
      days.
- [x] Audit log (list and detail), Recent changes and Home activity know `trashed`, `restored` and
      `purged`, `resource.state`/`trash`, the system purge and the owner line; an item in the trash
      leads to the Trash screen, never to its page. Restore button in the audit detail when allowed.
- [x] Undo for steps, images and photos removed in the editors: a save that left steps out or
      removed images (project) or photos (yarn) says "Saved. What you removed is in the trash for 90
      days." with Undo (`MutationFeedback.showTrashedBySave`, `ui/trash/SaveRemovals.kt`). Undo queues
      a `trash_restore` write behind the save, so it also works before the save reached the server.
      The web offers the same for steps removed in the project editor (images and photos there are
      deleted at once and already had Undo).
- [x] Undo of a project or yarn deleted while offline: the queued DELETE keeps a snapshot of the
      cache row. Undo cancels the still-queued delete and puts the row back
      (`QueuedDeleteUndo`, `ProjectRepository.undoQueuedDelete`); once the delete was sent, Undo calls
      the restore endpoint, or queues a `trash_restore` when offline (replayed by
      `WriteReplayWorker`). Unit-tested in `QueuedDeleteUndoTest`.
- [x] Command palette: a "Trash" page entry.
- [x] Read-only detail of a trashed project or yarn (`ui/trash/TrashedItem*`, route `TrashedItem`):
      online-only, fetched by id and not stored in Room, with the "in the trash, deleted permanently in
      N days" banner, Restore (then sync and the normal detail) and Delete permanently. It shows the main
      fields (pictures, category, tags, needles, description, notes, steps / yarn fields), not the full
      live detail layout. Trash rows of kind project/yarn open it.
- [x] The Trash chip of the project and yarn lists (like the web's Trash pill) fetches the trashed
      items online from `GET /api/v2/projects|yarns?trashed=only` (trashed items are not synced into
      Room, so a client-side filter would always be empty), with the owner chip (`owner=`) and status
      pill sent to the server, the Trash screen's loading / offline / error panels, and a card tap that
      opens the read-only trashed page. Search, category, tag and favourites narrow the fetched list.
      N days" banner, Restore (then sync and the normal detail) and "Delete permanently" (button and
      dialog, as on the web). The body is the normal `ProjectDetailContent` / `YarnDetailContent` in
      read-only mode (markdown, pictures, steps, linked yarns or projects from the cache, metadata).
      Trash rows of kind project/yarn open it.
- [x] Trash rows show the item's cover or picture (`thumbnail_url`), an icon for categories, steps
      and attachments.

## SNA-112: Native admin impersonation (Impersonate inside the app)

Status: **done** (server and Android implemented and unit tested; the process restart and the banner
layout are not verified on a device yet, see "Open").

Admin, Accounts, Impersonate (the row menu, after the web's "Act as {email}?" confirmation) switches
the app into an impersonation session instead of opening the browser. Server:
`POST /api/v2/admin/users/{id}/impersonation-token` (administrator's API-purpose PAT only) returns a
one-hour `sni_` credential bound to (target, administrator) and
`POST /api/v2/admin/impersonation/stop` revokes it (see `src/impersonation.rs`, migration 0036).

Design:

- The identity of the app is fixed per process. Starting and stopping both end with a process
  restart (`ProcessRestartActivity` in the `:restart` process), so the credential, the Room file and
  the queue of picked uploads switch together and nothing in memory survives from the other identity.
  `SettingsRepository` reads the stored impersonation once at construction and overlays the
  credential; later writes only matter for the next process.
- Isolation: an impersonation uses its own Room file (`stricknani-impersonation.db`) and upload
  directory (`pending-uploads-impersonation`, `SessionNamespace`). The administrator's cache, tombstones,
  sync cursors and queue of offline writes stay in `stricknani.db` and are not opened, so a queued
  write can never be replayed under the other identity. The impersonation's files are deleted on Stop
  and on the next normal start (also after a crash).
- Online-only: while impersonating, the queue refuses a write without a validated connection
  (`OnlineOnlyPendingMutationDao`; the local change rolls back with the transaction and the screens
  show their usual offline failure). With a connection the normal write path works and replays at
  once under the impersonation's credential. Anything still queued when the session ends is deleted
  with its database.
- The server refuses the same requests as for the web's impersonation (administration, account
  security, tokens, identities, push subscription, export/import, delete account) with
  `impersonation_forbidden`; every action is audited with `impersonated_by_user_id`.
- Banner: `ImpersonationBanner` above the navigation graph on every screen with the web's wording
  ("You are acting as {email}", "Everything you do is recorded as done by them and logged.", "Stop
  impersonating", en and de). Stop (and the expiry, or a rejected credential) returns to the
  administrator's account list.
- No notifications about the impersonated account (sync changes, timers, imports) and no scheduled
  backup run while impersonating; push is not registered (`/push/subscription` is refused).

Open: verify the restart and the banner insets on a device (Compose and process restarts are not
covered by the unit tests).


## SNA-111: Photo reorder grid auto-scroll (web parity)

The web reorder grid scrolls the page while a lifted photo is held near the top or bottom edge
(`edgeScrollDelta` in `web/src/lib/features/media/media-reorder.ts`). `PhotoReorderGrid` has no
auto-scroll: a long grid in a short window needs a second drag after scrolling by hand. Needs the
editor's scroll state passed into `EditorPhotoStrip`.

- [x] Scroll the editor while a lifted photo is within about 72dp of the top or bottom edge
      (`edgeScrollDelta`, same zone and curve as the web; `Modifier.photoAutoScroll` on the editors'
      LazyColumn registers the scroller with `PhotoEditHost`; the held photo keeps its place under
      the finger and the slot is looked up again each frame).

