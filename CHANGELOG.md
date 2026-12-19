# Changelog

## Unreleased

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
