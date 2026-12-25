# Changelog

## 1.9.1 - 2026-12-25

- AI assistants can read and change projects and yarns through a Model Context
  Protocol server at `/mcp`. Sign in with the browser (OAuth) or use a normal API
  token; a connected assistant is listed under Apps and devices (migration
  0044). It is off by default: set `MCP_ENABLED=true` or
  `services.stricknani.mcp.enable`. See `docs/mcp.md`.
- Android: opening the app sends waiting changes right away. Before, a change
  that was cut off by closing the app waited up to 15 minutes, or for the next
  edit or pull to refresh.
- Android: "Only on this phone" works without a network connection: new projects
  reach the server in the app, and timer reminders, downloads and restores run.
- Android: a project or yarn the server has already stored is no longer listed
  twice while the app waits to hear about it.
- Android: when the answer to an edit gets lost, the next edit is no longer
  reported as "Changed somewhere else". Real changes from another device still
  are.
- Android: release APKs carry a version code that rises with every release, so
  F-Droid offers updates again. Until now every APK had the code 1. Going back
  to an older release needs an uninstall from now on.

## 1.9.0 - 2026-12-24

- Android: a photo or file whose upload reply got lost is stored once, not once
  per attempt. The API accepts an `Idempotency-Key` on media uploads
  (migration 0043); older apps keep working.
- Android: edits no longer get lost or end up as "Changed somewhere else"
  because of the app's own uploads, deletions or an edit that was being sent at
  the same time. Real changes from another device are still reported.
- Android: one item the server refuses no longer holds up all other changes.
- Android: pulling down to refresh sends waiting changes first, a new edit no
  longer waits for the retry delay of an older one, and returning to the app
  syncs again after five minutes.
- Android: list photos of the newest projects and yarns are loaded on unmetered
  networks, so the lists have photos offline.
- Imports: an AI answer that only lacks its last closing brackets is repaired,
  and an unreadable one is sent back to the model once, within the same time
  limit. Before, either one threw the whole AI result away.

## 1.8.2 - 2026-12-19

- Dependencies: Rust (tokio, tracing, jni, tar, zip), npm minor and patch
  updates, Sentry Android 8.69, Compose Rich Editor 1.3.0, kotlinx-datetime
  0.9.0, androidx.activity 1.13.1, KSP 2.3.16 and lock file maintenance.
  Rich Editor 1.3 removes a half-deleted picture chip itself; the Android test
  now only requires the chip to be gone.

## 1.8.1 - 2026-12-19

- Photo editor (web and Android): Save is available right away. Without any
  crop, rotation or description change it just closes, so a freshly uploaded
  photo no longer needs a crop interaction to get past the dialog.
- OIDC: the provider id is configurable (`OIDC_PROVIDER_ID`, module option
  `oidc.providerId`, a `[a-z0-9-]{1,32}` string; default `authelia`, so
  unchanged deployments keep working). The callback route is
  `/api/v2/auth/oidc/callback/<id>`.
- OIDC: `OIDC_PROVIDER_PREVIOUS_IDS` (`oidc.previousProviderIds`) renames stored
  identities, tokens and pending proofs from earlier ids to the current one at
  startup, before provider reconciliation, so links and tokens survive an id
  change. See `docs/oidc-server-configuration.md`.
- Android: the neutral fallback provider name is "Single sign-on".
- Docs: `oidc-authelia-settings.md` is now `oidc-provider-settings.md` with a
  Kanidm section.
