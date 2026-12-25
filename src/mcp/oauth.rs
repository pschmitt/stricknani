//! OAuth sign-in for `/mcp`, next to plain API tokens.
//!
//! Stricknani is its own authorization server: an assistant discovers it from
//! the 401 answer, opens `/app/connect` in the browser, and the signed-in
//! person allows or refuses it there. Only the authorization code flow with
//! PKCE (S256) for public clients exists.
//!
//! Clients are never stored. A client is either the URL of its metadata
//! document, or registers itself and gets its own registration back as the
//! client id. Neither proves who is asking, so the consent page shows where
//! the answer is sent.

use std::future::Future;

use axum::{
    Form, Json, Router,
    extract::{DefaultBodyLimit, State, rejection::FormRejection, rejection::JsonRejection},
    http::{HeaderMap, HeaderValue, StatusCode, header},
    response::{IntoResponse, Response},
    routing::{get, post},
};
use base64::{Engine, engine::general_purpose::URL_SAFE_NO_PAD};
use serde::{Deserialize, Serialize};
use serde_json::{Value, json};
use sha2::{Digest, Sha256};
use sqlx::SqlitePool;
use subtle::ConstantTimeEq;
use url::Url;

use crate::{
    account_service::{self, CreateTokenOptions},
    auth,
    db::AppState,
};

const CODE_SECONDS: i64 = 5 * 60;
const ACCESS_SECONDS: i64 = 60 * 60;
/// An assistant that stays unused this long has to sign in again.
const REFRESH_SECONDS: i64 = 90 * 24 * 60 * 60;
/// Two sessions of one client may refresh at the same time, or an answer may
/// get lost: a used refresh token keeps working this long.
const REFRESH_GRACE_SECONDS: i64 = 60;
/// How long a used refresh token is remembered to notice that it was stolen.
const REUSE_MEMORY_SECONDS: i64 = 7 * 24 * 60 * 60;

const REGISTERED_PREFIX: &str = "dcr.";
/// The client id travels in a URL together with the other parameters.
const MAX_CLIENT_ID_BYTES: usize = 1024;
const MAX_REDIRECT_URIS: usize = 10;
const MAX_METADATA_BYTES: usize = 64 * 1024;
const MAX_NAME_CHARS: usize = 80;

tokio::task_local! {
    static MCP_REQUEST: ();
}

/// Run an MCP request: only in here are OAuth access tokens accepted.
pub(super) async fn scope<F: Future>(future: F) -> F::Output {
    MCP_REQUEST.scope((), future).await
}

/// The user of an OAuth access token, when the current request came in through `/mcp`.
pub(crate) async fn request_user(
    pool: &SqlitePool,
    token: &str,
) -> Result<Option<i64>, sqlx::Error> {
    if MCP_REQUEST.try_with(|()| ()).is_err() {
        return Ok(None);
    }
    let row = sqlx::query_as::<_, (i64, i64, Option<i64>, bool)>(
        "SELECT users.id, api_tokens.id, api_tokens.last_used_at, users.error_reporting \
         FROM mcp_oauth_tokens oauth \
         JOIN api_tokens ON api_tokens.id = oauth.api_token_id \
         JOIN users ON users.id = api_tokens.user_id \
         WHERE oauth.token_hash = ? AND oauth.kind = 'access' \
           AND oauth.expires_at > unixepoch() \
           AND api_tokens.revoked_at IS NULL \
           AND (api_tokens.expires_at IS NULL OR api_tokens.expires_at > unixepoch()) \
           AND users.active = 1",
    )
    .bind(auth::token_hash(token.as_bytes()))
    .fetch_optional(pool)
    .await?;
    Ok(
        row.map(|(user_id, token_id, last_used_at, error_reporting)| {
            auth::touch_last_used(pool, token_id, last_used_at);
            crate::error_reporting::bind_user(user_id, error_reporting);
            user_id
        }),
    )
}

pub(super) fn router(app: AppState) -> Router {
    Router::new()
        // A client looks for the path of the MCP endpoint first, then for the bare one.
        .route(
            "/.well-known/oauth-protected-resource/mcp",
            get(resource_metadata),
        )
        .route(
            "/.well-known/oauth-protected-resource",
            get(resource_metadata),
        )
        .route(
            "/.well-known/oauth-authorization-server",
            get(server_metadata),
        )
        .route("/oauth/register", post(register))
        .route("/oauth/token", post(token))
        .layer(DefaultBodyLimit::max(16 * 1024))
        .with_state(app)
}

/// This server's address as the client sees it. The host was checked against
/// `TRUSTED_HOSTS` before the request got here.
fn origin(headers: &HeaderMap, secure: bool) -> Option<String> {
    let host = headers.get(header::HOST)?.to_str().ok()?;
    let scheme = if secure { "https" } else { "http" };
    Some(format!("{scheme}://{}", host.to_ascii_lowercase()))
}

/// The `WWW-Authenticate` value that tells a client where to sign in.
pub(super) fn challenge(headers: &HeaderMap, secure: bool) -> HeaderValue {
    origin(headers, secure)
        .map(|origin| {
            let error = if headers.contains_key(header::AUTHORIZATION) {
                ", error=\"invalid_token\""
            } else {
                ""
            };
            format!(
                "Bearer resource_metadata=\"{origin}/.well-known/oauth-protected-resource/mcp\"{error}"
            )
        })
        .and_then(|value| HeaderValue::from_str(&value).ok())
        .unwrap_or_else(|| HeaderValue::from_static("Bearer"))
}

async fn resource_metadata(State(app): State<AppState>, headers: HeaderMap) -> Response {
    let Some(origin) = origin(&headers, app.secure_cookies) else {
        return StatusCode::BAD_REQUEST.into_response();
    };
    Json(json!({
        "resource": format!("{origin}/mcp"),
        "resource_name": "Stricknani",
        "authorization_servers": [origin],
        "bearer_methods_supported": ["header"],
    }))
    .into_response()
}

async fn server_metadata(State(app): State<AppState>, headers: HeaderMap) -> Response {
    let Some(origin) = origin(&headers, app.secure_cookies) else {
        return StatusCode::BAD_REQUEST.into_response();
    };
    Json(json!({
        "issuer": origin,
        "authorization_endpoint": format!("{origin}/app/connect"),
        "token_endpoint": format!("{origin}/oauth/token"),
        "registration_endpoint": format!("{origin}/oauth/register"),
        "response_types_supported": ["code"],
        "response_modes_supported": ["query"],
        "grant_types_supported": ["authorization_code", "refresh_token"],
        "token_endpoint_auth_methods_supported": ["none"],
        "code_challenge_methods_supported": ["S256"],
        "client_id_metadata_document_supported": true,
        "authorization_response_iss_parameter_supported": true,
    }))
    .into_response()
}

/// An OAuth error answer (RFC 6749, section 5.2).
fn oauth_error(status: StatusCode, error: &'static str, description: &'static str) -> Response {
    no_store(
        (
            status,
            Json(json!({"error": error, "error_description": description})),
        )
            .into_response(),
    )
}

fn no_store(mut response: Response) -> Response {
    response
        .headers_mut()
        .insert(header::CACHE_CONTROL, HeaderValue::from_static("no-store"));
    response
}

/// What a client says about itself, in its metadata document or registration.
#[derive(Deserialize)]
struct ClientMetadata {
    client_id: Option<String>,
    client_name: Option<String>,
    redirect_uris: Vec<String>,
}

#[derive(Debug)]
struct Client {
    name: String,
    /// The host vouching for the metadata; absent when the client registered itself.
    host: Option<String>,
    redirect_uris: Vec<String>,
}

fn clean_name(name: Option<&str>) -> Option<String> {
    let name: String = name?
        .chars()
        .map(|char| if char.is_control() { ' ' } else { char })
        .take(MAX_NAME_CHARS)
        .collect();
    let name = name.trim();
    (!name.is_empty()).then(|| name.to_owned())
}

fn is_loopback(url: &Url) -> bool {
    url.scheme() == "http" && matches!(url.host_str(), Some("localhost" | "127.0.0.1" | "[::1]"))
}

/// HTTPS, or plain HTTP to the person's own computer; nothing else.
fn redirect_url(value: &str) -> Option<Url> {
    if value.len() > 2048 {
        return None;
    }
    let url = Url::parse(value).ok()?;
    let allowed = (url.scheme() == "https" && url.host_str().is_some()) || is_loopback(&url);
    (allowed && url.fragment().is_none() && url.username().is_empty() && url.password().is_none())
        .then_some(url)
}

/// Redirect addresses match exactly, except that an app on the person's own
/// computer picks its port when it starts (RFC 8252, section 7.3).
fn redirect_registered(registered: &[String], requested: &str) -> bool {
    let Some(url) = redirect_url(requested) else {
        return false;
    };
    registered.iter().any(|candidate| {
        candidate == requested
            || (is_loopback(&url)
                && Url::parse(candidate).is_ok_and(|candidate| {
                    is_loopback(&candidate)
                        && candidate.host_str() == url.host_str()
                        && candidate.path() == url.path()
                        && candidate.query() == url.query()
                }))
    })
}

/// The registration, packed into the id. Anyone may register anything, so a
/// stored or signed copy would prove nothing more.
fn registered_client_id(name: &str, redirect_uris: &[String]) -> String {
    let packed = json!({"client_name": name, "redirect_uris": redirect_uris}).to_string();
    format!("{REGISTERED_PREFIX}{}", URL_SAFE_NO_PAD.encode(packed))
}

async fn register(request: Result<Json<ClientMetadata>, JsonRejection>) -> Response {
    let invalid = |description| {
        oauth_error(
            StatusCode::BAD_REQUEST,
            "invalid_client_metadata",
            description,
        )
    };
    let Ok(Json(request)) = request else {
        return invalid("Send JSON with client_name and redirect_uris");
    };
    let redirect_uris = request.redirect_uris;
    if redirect_uris.is_empty()
        || redirect_uris.len() > MAX_REDIRECT_URIS
        || !redirect_uris.iter().all(|uri| redirect_url(uri).is_some())
    {
        return oauth_error(
            StatusCode::BAD_REQUEST,
            "invalid_redirect_uri",
            "Redirect addresses must use HTTPS, or HTTP on localhost",
        );
    }
    let name = clean_name(request.client_name.as_deref()).unwrap_or_else(|| "MCP client".into());
    let client_id = registered_client_id(&name, &redirect_uris);
    if client_id.len() > MAX_CLIENT_ID_BYTES {
        return invalid("The registration is too long");
    }
    no_store(
        (
            StatusCode::CREATED,
            Json(json!({
                "client_id": client_id,
                "client_id_issued_at": chrono::Utc::now().timestamp(),
                "client_name": name,
                "redirect_uris": redirect_uris,
                "grant_types": ["authorization_code", "refresh_token"],
                "response_types": ["code"],
                "token_endpoint_auth_method": "none",
            })),
        )
            .into_response(),
    )
}

/// Why an authorization request cannot be shown to the person.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub(crate) enum AuthorizeError {
    /// The parameters are missing or not supported.
    Request,
    /// The client is unknown or its metadata could not be loaded.
    Client,
    /// The answer would go somewhere the client never named.
    Redirect,
    Internal,
}

fn parse_metadata(client_id: &str, host: &str, body: &[u8]) -> Result<Client, AuthorizeError> {
    if body.len() > MAX_METADATA_BYTES {
        return Err(AuthorizeError::Client);
    }
    let metadata: ClientMetadata =
        serde_json::from_slice(body).map_err(|_| AuthorizeError::Client)?;
    if metadata.client_id.as_deref() != Some(client_id) {
        return Err(AuthorizeError::Client);
    }
    Ok(Client {
        name: clean_name(metadata.client_name.as_deref()).unwrap_or_else(|| host.to_owned()),
        host: Some(host.to_owned()),
        redirect_uris: metadata.redirect_uris,
    })
}

async fn load_client(client_id: &str) -> Result<Client, AuthorizeError> {
    if client_id.len() > MAX_CLIENT_ID_BYTES {
        return Err(AuthorizeError::Client);
    }
    if let Some(packed) = client_id.strip_prefix(REGISTERED_PREFIX) {
        let metadata: ClientMetadata = URL_SAFE_NO_PAD
            .decode(packed)
            .ok()
            .and_then(|packed| serde_json::from_slice(&packed).ok())
            .ok_or(AuthorizeError::Client)?;
        return Ok(Client {
            name: clean_name(metadata.client_name.as_deref()).ok_or(AuthorizeError::Client)?,
            host: None,
            redirect_uris: metadata.redirect_uris,
        });
    }
    let url = Url::parse(client_id).map_err(|_| AuthorizeError::Client)?;
    // The serialized form also rules out dot segments and odd spellings.
    let (true, Some(host)) = (
        url.scheme() == "https" && url.path() != "/" && url.as_str() == client_id,
        url.host_str(),
    ) else {
        return Err(AuthorizeError::Client);
    };
    // Refuses private addresses, so nobody can point the server at its own network.
    let document = crate::imports::fetch_url(client_id)
        .await
        .map_err(|error| {
            tracing::info!(%error, "could not load an MCP client's metadata");
            AuthorizeError::Client
        })?;
    if document.final_url != url {
        return Err(AuthorizeError::Client);
    }
    parse_metadata(client_id, host, &document.body)
}

/// The parameters of an authorization request, as the client put them in the URL.
#[derive(Clone, Deserialize)]
pub(crate) struct AuthorizationRequest {
    response_type: Option<String>,
    client_id: Option<String>,
    redirect_uri: Option<String>,
    code_challenge: Option<String>,
    code_challenge_method: Option<String>,
    state: Option<String>,
    resource: Option<String>,
}

/// What the consent page shows.
#[derive(Serialize)]
pub(crate) struct ConsentInfo {
    client_name: String,
    /// The host that vouches for the name, or null when nobody does.
    client_host: Option<String>,
    redirect_host: String,
    /// The answer goes to an app on the person's own computer.
    local: bool,
}

/// An authorization request that may be shown and answered.
pub(crate) struct Authorization {
    client_id: String,
    client: Client,
    redirect_uri: String,
    redirect: Url,
    code_challenge: String,
    state: Option<String>,
    issuer: String,
}

fn is_this_resource(resource: &str, origin: &str) -> bool {
    Url::parse(resource).is_ok_and(|resource| {
        Url::parse(&format!("{origin}/mcp"))
            .is_ok_and(|expected| resource.as_str().trim_end_matches('/') == expected.as_str())
    })
}

impl Authorization {
    pub(crate) async fn check(
        request: AuthorizationRequest,
        headers: &HeaderMap,
        secure: bool,
    ) -> Result<Self, AuthorizeError> {
        let issuer = origin(headers, secure).ok_or(AuthorizeError::Request)?;
        let (Some(client_id), Some(redirect_uri), Some(code_challenge)) = (
            request.client_id,
            request.redirect_uri,
            request.code_challenge,
        ) else {
            return Err(AuthorizeError::Request);
        };
        let challenge_ok = code_challenge.len() == 43
            && URL_SAFE_NO_PAD
                .decode(&code_challenge)
                .is_ok_and(|digest| digest.len() == 32);
        if request.response_type.as_deref() != Some("code")
            || request.code_challenge_method.as_deref() != Some("S256")
            || !challenge_ok
            || request
                .resource
                .is_some_and(|resource| !is_this_resource(&resource, &issuer))
        {
            return Err(AuthorizeError::Request);
        }
        let client = load_client(&client_id).await?;
        let redirect = redirect_url(&redirect_uri)
            .filter(|_| redirect_registered(&client.redirect_uris, &redirect_uri))
            .ok_or(AuthorizeError::Redirect)?;
        Ok(Self {
            client_id,
            client,
            redirect_uri,
            redirect,
            code_challenge,
            state: request.state,
            issuer,
        })
    }

    pub(crate) fn info(&self) -> ConsentInfo {
        ConsentInfo {
            client_name: self.client.name.clone(),
            client_host: self.client.host.clone(),
            redirect_host: self.redirect.host_str().unwrap_or_default().to_owned(),
            local: is_loopback(&self.redirect),
        }
    }

    /// The address that tells the client the person's answer.
    fn answer(&self, name: &str, value: &str) -> String {
        let mut redirect = self.redirect.clone();
        {
            let mut query = redirect.query_pairs_mut();
            query.append_pair(name, value);
            if let Some(state) = &self.state {
                query.append_pair("state", state);
            }
            query.append_pair("iss", &self.issuer);
        }
        redirect.into()
    }

    pub(crate) fn refuse(&self) -> String {
        self.answer("error", "access_denied")
    }

    pub(crate) async fn approve(
        &self,
        pool: &SqlitePool,
        user_id: i64,
    ) -> Result<String, AuthorizeError> {
        let code = auth::generate_secret("snc_").map_err(|()| AuthorizeError::Internal)?;
        let store = async {
            let mut tx = crate::db::begin_write(pool).await?;
            sqlx::query("DELETE FROM mcp_oauth_codes WHERE expires_at <= unixepoch()")
                .execute(&mut *tx)
                .await?;
            sqlx::query(
                "INSERT INTO mcp_oauth_codes (code_hash, user_id, client_id, client_name, \
                 redirect_uri, code_challenge, expires_at) \
                 VALUES (?, ?, ?, ?, ?, ?, unixepoch() + ?)",
            )
            .bind(auth::token_hash(code.as_bytes()))
            .bind(user_id)
            .bind(&self.client_id)
            .bind(&self.client.name)
            .bind(&self.redirect_uri)
            .bind(&self.code_challenge)
            .bind(CODE_SECONDS)
            .execute(&mut *tx)
            .await?;
            tx.commit().await
        };
        store
            .await
            .map_err(|_: sqlx::Error| AuthorizeError::Internal)?;
        Ok(self.answer("code", &code))
    }
}

#[derive(Deserialize)]
struct TokenRequest {
    grant_type: Option<String>,
    client_id: Option<String>,
    code: Option<String>,
    code_verifier: Option<String>,
    redirect_uri: Option<String>,
    refresh_token: Option<String>,
    resource: Option<String>,
}

/// Why no tokens were issued.
enum TokenError {
    Request(&'static str),
    Grant,
    Target,
    Busy,
    Internal,
}

impl From<sqlx::Error> for TokenError {
    fn from(_: sqlx::Error) -> Self {
        Self::Internal
    }
}

impl IntoResponse for TokenError {
    fn into_response(self) -> Response {
        let bad = StatusCode::BAD_REQUEST;
        match self {
            Self::Request(description) => oauth_error(bad, "invalid_request", description),
            Self::Grant => oauth_error(
                bad,
                "invalid_grant",
                "The sign-in expired, was used already or was revoked",
            ),
            Self::Target => oauth_error(
                bad,
                "invalid_target",
                "This server only issues tokens for its own /mcp",
            ),
            Self::Busy => oauth_error(
                StatusCode::TOO_MANY_REQUESTS,
                "temporarily_unavailable",
                "Too many apps were connected recently. Try again later",
            ),
            Self::Internal => oauth_error(
                StatusCode::INTERNAL_SERVER_ERROR,
                "server_error",
                "Request failed",
            ),
        }
    }
}

async fn token(
    State(app): State<AppState>,
    headers: HeaderMap,
    request: Result<Form<TokenRequest>, FormRejection>,
) -> Response {
    let Ok(Form(request)) = request else {
        return TokenError::Request("Send the parameters as a form").into_response();
    };
    if let (Some(resource), Some(origin)) =
        (&request.resource, origin(&headers, app.secure_cookies))
        && !is_this_resource(resource, &origin)
    {
        return TokenError::Target.into_response();
    }
    let issued = match request.grant_type.as_deref() {
        Some("authorization_code") => exchange_code(&app.pool, request).await,
        Some("refresh_token") => refresh(&app.pool, request).await,
        _ => {
            return oauth_error(
                StatusCode::BAD_REQUEST,
                "unsupported_grant_type",
                "Use authorization_code or refresh_token",
            );
        }
    };
    match issued {
        Ok(tokens) => no_store(Json(tokens).into_response()),
        Err(error) => error.into_response(),
    }
}

async fn exchange_code(pool: &SqlitePool, request: TokenRequest) -> Result<Value, TokenError> {
    let (Some(client_id), Some(code), Some(verifier)) =
        (request.client_id, request.code, request.code_verifier)
    else {
        return Err(TokenError::Request(
            "client_id, code and code_verifier are required",
        ));
    };
    let code_hash = auth::token_hash(code.as_bytes());
    let (user_id, name, redirect_uri, challenge, used, api_token_id) =
        sqlx::query_as::<_, (i64, String, String, String, bool, Option<i64>)>(
            "SELECT user_id, client_name, redirect_uri, code_challenge, used_at IS NOT NULL, \
             api_token_id FROM mcp_oauth_codes \
             WHERE code_hash = ? AND client_id = ? AND expires_at > unixepoch()",
        )
        .bind(&code_hash)
        .bind(&client_id)
        .fetch_optional(pool)
        .await?
        .ok_or(TokenError::Grant)?;
    let digest = URL_SAFE_NO_PAD.encode(Sha256::digest(verifier.as_bytes()));
    if !bool::from(digest.as_bytes().ct_eq(challenge.as_bytes()))
        || request
            .redirect_uri
            .is_some_and(|requested| requested != redirect_uri)
    {
        return Err(TokenError::Grant);
    }
    if used {
        // Somebody else has the code too: end what it was exchanged for.
        if let Some(api_token_id) = api_token_id {
            revoke(pool, api_token_id).await?;
        }
        return Err(TokenError::Grant);
    }
    let claimed = sqlx::query(
        "UPDATE mcp_oauth_codes SET used_at = unixepoch() WHERE code_hash = ? AND used_at IS NULL",
    )
    .bind(&code_hash)
    .execute(pool)
    .await?;
    if claimed.rows_affected() != 1 {
        return Err(TokenError::Grant);
    }
    // The secret of this entry is dropped: only the tokens issued below work, and only on `/mcp`.
    let entry = account_service::create_token_with(
        pool,
        user_id,
        Some(format!("{name} (MCP)")),
        CreateTokenOptions {
            requested_expires_at: Some(chrono::Utc::now().timestamp() + REFRESH_SECONDS),
            bearer: None,
        },
    )
    .await
    .map_err(|error| match error {
        account_service::AccountError::TokenRateLimited(_) => TokenError::Busy,
        account_service::AccountError::TokenNotFound => TokenError::Grant,
        _ => TokenError::Internal,
    })?;
    let mut tx = crate::db::begin_write(pool).await?;
    sqlx::query("UPDATE mcp_oauth_codes SET api_token_id = ? WHERE code_hash = ?")
        .bind(entry.id)
        .bind(&code_hash)
        .execute(&mut *tx)
        .await?;
    let tokens = issue(&mut tx, entry.id, &client_id).await?;
    tx.commit().await?;
    Ok(tokens)
}

async fn refresh(pool: &SqlitePool, request: TokenRequest) -> Result<Value, TokenError> {
    let (Some(client_id), Some(refresh_token)) = (request.client_id, request.refresh_token) else {
        return Err(TokenError::Request(
            "client_id and refresh_token are required",
        ));
    };
    let hash = auth::token_hash(refresh_token.as_bytes());
    let mut tx = crate::db::begin_write(pool).await?;
    let (api_token_id, reused) = sqlx::query_as::<_, (i64, bool)>(
        "SELECT api_tokens.id, coalesce(oauth.used_at + ? < unixepoch(), 0) \
         FROM mcp_oauth_tokens oauth \
         JOIN api_tokens ON api_tokens.id = oauth.api_token_id \
         JOIN users ON users.id = api_tokens.user_id \
         WHERE oauth.token_hash = ? AND oauth.kind = 'refresh' AND oauth.client_id = ? \
           AND oauth.expires_at > unixepoch() \
           AND api_tokens.revoked_at IS NULL AND users.active = 1",
    )
    .bind(REFRESH_GRACE_SECONDS)
    .bind(&hash)
    .bind(&client_id)
    .fetch_optional(&mut *tx)
    .await?
    .ok_or(TokenError::Grant)?;
    if reused {
        tx.rollback().await?;
        revoke(pool, api_token_id).await?;
        return Err(TokenError::Grant);
    }
    sqlx::query(
        "UPDATE mcp_oauth_tokens SET used_at = unixepoch(), \
         expires_at = min(expires_at, unixepoch() + ?) WHERE token_hash = ? AND used_at IS NULL",
    )
    .bind(REUSE_MEMORY_SECONDS)
    .bind(&hash)
    .execute(&mut *tx)
    .await?;
    sqlx::query(
        "DELETE FROM mcp_oauth_tokens WHERE api_token_id = ? AND expires_at <= unixepoch()",
    )
    .bind(api_token_id)
    .execute(&mut *tx)
    .await?;
    sqlx::query("UPDATE api_tokens SET expires_at = unixepoch() + ? WHERE id = ?")
        .bind(REFRESH_SECONDS)
        .bind(api_token_id)
        .execute(&mut *tx)
        .await?;
    let tokens = issue(&mut tx, api_token_id, &client_id).await?;
    tx.commit().await?;
    Ok(tokens)
}

async fn issue(
    tx: &mut sqlx::SqliteConnection,
    api_token_id: i64,
    client_id: &str,
) -> Result<Value, TokenError> {
    let access = auth::generate_secret("snm_").map_err(|()| TokenError::Internal)?;
    let refresh = auth::generate_secret("snr_").map_err(|()| TokenError::Internal)?;
    for (kind, token, seconds) in [
        ("access", &access, ACCESS_SECONDS),
        ("refresh", &refresh, REFRESH_SECONDS),
    ] {
        sqlx::query(
            "INSERT INTO mcp_oauth_tokens (token_hash, api_token_id, kind, client_id, expires_at) \
             VALUES (?, ?, ?, ?, unixepoch() + ?)",
        )
        .bind(auth::token_hash(token.as_bytes()))
        .bind(api_token_id)
        .bind(kind)
        .bind(client_id)
        .bind(seconds)
        .execute(&mut *tx)
        .await?;
    }
    Ok(json!({
        "access_token": access,
        "token_type": "Bearer",
        "expires_in": ACCESS_SECONDS,
        "refresh_token": refresh,
    }))
}

async fn revoke(pool: &SqlitePool, api_token_id: i64) -> Result<(), sqlx::Error> {
    tracing::warn!("an MCP sign-in was used twice and is revoked");
    sqlx::query(
        "UPDATE api_tokens SET revoked_at = coalesce(revoked_at, unixepoch()) WHERE id = ?",
    )
    .bind(api_token_id)
    .execute(pool)
    .await?;
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    const DOCUMENT: &str = "https://assistant.example/client.json";

    #[test]
    fn metadata_must_name_its_own_address() {
        let document = |id: &str| {
            json!({"client_id": id, "client_name": " Knit\nBot ", "redirect_uris": ["https://assistant.example/cb"]})
                .to_string()
        };
        let client =
            parse_metadata(DOCUMENT, "assistant.example", document(DOCUMENT).as_bytes()).unwrap();
        assert_eq!(client.name, "Knit Bot");
        assert_eq!(client.host.as_deref(), Some("assistant.example"));
        let other = document("https://evil.example/client.json");
        assert_eq!(
            parse_metadata(DOCUMENT, "assistant.example", other.as_bytes()).unwrap_err(),
            AuthorizeError::Client
        );
    }

    #[tokio::test]
    async fn client_ids_must_be_plain_public_https_documents() {
        for id in [
            "",
            "assistant",
            "http://assistant.example/client.json",
            "https://assistant.example",
            "https://assistant.example/",
            "https://assistant.example/a/../client.json",
            "https://127.0.0.1/client.json",
            "https://user@assistant.example/client.json",
            "dcr.not-a-registration",
        ] {
            assert_eq!(
                load_client(id).await.unwrap_err(),
                AuthorizeError::Client,
                "{id}"
            );
        }
    }

    #[test]
    fn only_the_port_of_a_local_redirect_may_differ() {
        let registered = [
            "http://localhost/callback".to_owned(),
            "https://assistant.example/cb".to_owned(),
        ];
        for uri in [
            "http://localhost/callback",
            "http://localhost:49152/callback",
            "https://assistant.example/cb",
        ] {
            assert!(redirect_registered(&registered, uri), "{uri}");
        }
        for uri in [
            "http://localhost:49152/other",
            "http://127.0.0.1:49152/callback",
            "http://localhost.evil.example/callback",
            "https://localhost/callback",
            "https://assistant.example:8443/cb",
            "https://assistant.example/cb?x=1",
            "http://assistant.example/cb",
            "javascript:alert(1)",
        ] {
            assert!(!redirect_registered(&registered, uri), "{uri}");
        }
    }

    #[test]
    fn tokens_are_only_for_this_endpoint() {
        let origin = "https://knit.example";
        for resource in [
            "https://knit.example/mcp",
            "https://KNIT.example:443/mcp",
            "https://knit.example/mcp/",
        ] {
            assert!(is_this_resource(resource, origin), "{resource}");
        }
        for resource in ["https://knit.example", "https://other.example/mcp", "mcp"] {
            assert!(!is_this_resource(resource, origin), "{resource}");
        }
    }
}
