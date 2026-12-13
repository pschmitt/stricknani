# OIDC provider client settings

This records the client registration contract for Stricknani's OIDC relying
party. It is documentation only. Stricknani is a confidential relying party and
brokers the provider callback on its server. The server callback is therefore
the provider's `redirect_uri`; the Android app's verified HTTPS App Link or
explicitly allowlisted `stricknani://oidc-callback` fallback is only
Stricknani's final first-party return after the server has exchanged and
validated the authorization code. Never register the app link or a custom app
scheme at the provider.

The callback is `https://<host>/api/v2/auth/oidc/callback/<provider id>`. The
provider id is `OIDC_PROVIDER_ID` (default `authelia`; `kanidm` for Kanidm).
Callback URIs are case-sensitive exact matches; register no wildcards and not
the other environment's callback. Use separate clients (and secrets) for
preview and production.

Requirements on any provider: authorization code flow with PKCE `S256`,
confidential client with `client_secret_basic`, scopes `openid email profile`,
and RS256 or ES256 ID tokens. Keep refresh-token grants off. For step-up the
server sends a bounded `max_age` and checks the returned `auth_time`.

## Kanidm

Kanidm serves one issuer per client, so the issuer is
`https://<idm host>/oauth2/openid/<client name>`. Kanidm is deny-by-default:
a client sees only users in groups that have a scope map.

```sh
kanidm system oauth2 create stricknani "Stricknani" https://wolle.anika.blue
kanidm system oauth2 add-redirect-url stricknani \
  https://wolle.anika.blue/api/v2/auth/oidc/callback/kanidm
kanidm system oauth2 update-scope-map stricknani <group> openid email profile
kanidm system oauth2 show-basic-secret stricknani   # write to the secret file
```

PKCE is enforced by default. Do not disable it. Then set on Stricknani:
`OIDC_PROVIDER_ID=kanidm`, `OIDC_ISSUER=https://<idm host>/oauth2/openid/stricknani`,
`OIDC_CALLBACK_URI=https://wolle.anika.blue/api/v2/auth/oidc/callback/kanidm`,
and optionally `OIDC_PROVIDER_NAME=Kanidm`. Moving from another provider that
used the same user subjects is not automatic: Stricknani matches identities by
exact issuer and subject, so a different IdP issues new subjects. See
"Changing the provider" in `oidc-server-configuration.md`.

## Authelia

Register a confidential client (`public: false`) per environment:

```yaml
identity_providers:
  oidc:
    clients:
      - client_id: "stricknani"
        client_name: "Stricknani"
        client_secret: "<CLIENT_SECRET_DIGEST>"
        public: false
        redirect_uris:
          - "https://wolle.anika.blue/api/v2/auth/oidc/callback/authelia"
        scopes: [openid, email, profile]
        grant_types: [authorization_code]
        response_types: [code]
        consent_mode: explicit
        require_pkce: true
        pkce_challenge_method: S256
        token_endpoint_auth_method: client_secret_basic
        id_token_signed_response_alg: RS256
```

Authelia stores a digest of the secret; Stricknani gets the original through its
runtime secret file. Never put either in public Nix files, store paths,
arguments, logs or documents. Authelia has no `inherit` authorization policy
(default `two_factor`): decide the policy explicitly.

## Account linking and review checklist

Stricknani has no trusted local email-verification state: automatic email
linking and account creation stay off, and existing users link from their
authenticated account. Email equality never selects or attaches an account.

- Confirm the client is confidential, only `authorization_code`/`code` is
  enabled, PKCE is `S256`, and consent behavior is intended.
- Verify the registered callback exactly against the server route.
- Rehearse login and existing-user linking for web and Android; an unknown
  identity must not create or claim an account.
- Check proxy, provider and application logs redact callback query strings,
  codes, `state`, `nonce`, verifiers, tokens and credentials.
- Rotate a secret by provisioning a new one, updating both ends together,
  verifying login and linking, then retiring the old one. Never print it.
