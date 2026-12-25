//! Model Context Protocol server (`/mcp`, off unless `MCP_ENABLED=true`).
//!
//! A stateless, tools-only Streamable HTTP endpoint. Callers authenticate with
//! an ordinary API token, or sign in with OAuth ([`oauth`]); every tool runs the matching API v2 route in-process
//! with that token, so sharing, quotas, conflict checks and the audit log are
//! exactly those of the apps. Nothing here reads or writes resources itself.
//!
//! Two protocol generations share the endpoint: the stateless one, where each
//! request carries its version in `_meta`, and the older `initialize` one.

use std::sync::Arc;

use axum::{
    Json, Router,
    body::{Body, Bytes},
    extract::{DefaultBodyLimit, State},
    http::{HeaderMap, HeaderValue, Method, Request, StatusCode, header},
    response::{IntoResponse, Response},
    routing::post,
};
use base64::Engine;
use serde_json::{Map, Value, json};
use tower::ServiceExt;

use crate::{
    auth::{self, AuthError, RateLimiter},
    db::AppState,
};

pub(crate) mod oauth;
mod tools;

/// The stateless revision: no `initialize`, `_meta` on every request.
const MODERN: &str = "2026-07-28";
/// Revisions that start with `initialize`, newest first.
const LEGACY: &[&str] = &["2025-11-25", "2025-06-18"];

const META_VERSION: &str = "io.modelcontextprotocol/protocolVersion";
const META_CAPABILITIES: &str = "io.modelcontextprotocol/clientCapabilities";
const META_SERVER: &str = "io.modelcontextprotocol/serverInfo";

const INVALID_REQUEST: i64 = -32600;
const METHOD_NOT_FOUND: i64 = -32601;
const INVALID_PARAMS: i64 = -32602;
const PARSE_ERROR: i64 = -32700;
const HEADER_MISMATCH: i64 = -32020;
const UNSUPPORTED_VERSION: i64 = -32022;

/// Requests per account in the rate limiter's five-minute window.
const REQUEST_LIMIT: usize = 600;
const MAX_REQUEST_BYTES: usize = 2 * 1024 * 1024;
const MAX_RESPONSE_BYTES: usize = 16 * 1024 * 1024;
const TOOLS_TTL_MS: u64 = 5 * 60 * 1000;

const INSTRUCTIONS: &str = "Stricknani is a personal library of knitting projects and yarns. \
Projects have steps, tags, one category and linked yarns. Longer text fields are Markdown. \
Look up ids with list_projects and list_yarns. Updates change only the fields you pass. \
Deleting moves an item to the trash, from where restore_from_trash brings it back.";

#[derive(Clone)]
struct McpState {
    app: AppState,
    /// The API v2 router, without its `/api/v2` prefix.
    api: Router,
    limiter: Arc<RateLimiter>,
}

pub(crate) fn router(app: AppState, api: Router) -> Router {
    Router::new()
        // GET (server-sent events) and DELETE (sessions) answer 405: neither exists here.
        .route("/mcp", post(handle))
        .layer(DefaultBodyLimit::max(MAX_REQUEST_BYTES))
        .with_state(McpState {
            app: app.clone(),
            api,
            limiter: Arc::default(),
        })
        .merge(oauth::router(app))
}

/// A JSON-RPC error with the HTTP status it is sent with.
struct RpcError {
    status: StatusCode,
    code: i64,
    message: String,
    data: Option<Value>,
}

impl RpcError {
    fn new(status: StatusCode, code: i64, message: impl Into<String>) -> Self {
        Self {
            status,
            code,
            message: message.into(),
            data: None,
        }
    }

    fn unsupported_version(requested: &str) -> Self {
        let supported: Vec<&str> = std::iter::once(MODERN)
            .chain(LEGACY.iter().copied())
            .collect();
        Self {
            data: Some(json!({"supported": supported, "requested": requested})),
            ..Self::new(
                StatusCode::BAD_REQUEST,
                UNSUPPORTED_VERSION,
                "Unsupported protocol version",
            )
        }
    }

    fn into_response(self, id: Option<Value>) -> Response {
        let mut error = json!({"code": self.code, "message": self.message});
        if let Some(data) = self.data {
            error["data"] = data;
        }
        let mut body = json!({"jsonrpc": "2.0", "error": error});
        if let Some(id) = id {
            body["id"] = id;
        }
        respond(self.status, body)
    }
}

fn respond(status: StatusCode, body: Value) -> Response {
    let mut response = (status, Json(body)).into_response();
    response
        .headers_mut()
        .insert(header::CACHE_CONTROL, HeaderValue::from_static("no-store"));
    response
}

async fn handle(State(state): State<McpState>, headers: HeaderMap, body: Bytes) -> Response {
    oauth::scope(answer(&state, headers, body)).await
}

async fn answer(state: &McpState, headers: HeaderMap, body: Bytes) -> Response {
    if !origin_allowed(&headers) {
        return RpcError::new(
            StatusCode::FORBIDDEN,
            INVALID_REQUEST,
            "Origin is not allowed",
        )
        .into_response(None);
    }
    let user_id = match auth::bearer_pat_user(&state.app.pool, &headers).await {
        Ok(user_id) => user_id,
        Err(AuthError::Unauthorized) => {
            let mut response = RpcError::new(
                StatusCode::UNAUTHORIZED,
                INVALID_REQUEST,
                "Sign in, or send a Stricknani API token as a Bearer token",
            )
            .into_response(None);
            response.headers_mut().insert(
                header::WWW_AUTHENTICATE,
                oauth::challenge(&headers, state.app.secure_cookies),
            );
            return response;
        }
        Err(AuthError::Database(_)) => {
            return RpcError::new(StatusCode::INTERNAL_SERVER_ERROR, -32603, "Request failed")
                .into_response(None);
        }
    };
    if state
        .limiter
        .reserve_with_limits(&[(format!("mcp:{user_id}"), REQUEST_LIMIT)])
        .is_none()
    {
        let mut response = RpcError::new(
            StatusCode::TOO_MANY_REQUESTS,
            INVALID_REQUEST,
            "Too many requests. Try again in a few minutes",
        )
        .into_response(None);
        response
            .headers_mut()
            .insert(header::RETRY_AFTER, HeaderValue::from_static("60"));
        return response;
    }

    let Ok(message) = serde_json::from_slice::<Value>(&body) else {
        return RpcError::new(StatusCode::BAD_REQUEST, PARSE_ERROR, "Invalid JSON")
            .into_response(None);
    };
    let id = message.get("id").cloned();
    let method = message.get("method").and_then(Value::as_str);
    let (Some(method), true) = (method, message["jsonrpc"] == "2.0") else {
        return RpcError::new(
            StatusCode::BAD_REQUEST,
            INVALID_REQUEST,
            "Not a JSON-RPC 2.0 request",
        )
        .into_response(None);
    };
    // Notifications need no answer, and none of them changes anything here.
    let Some(id) = id else {
        return StatusCode::ACCEPTED.into_response();
    };
    if !(id.is_string() || id.is_number()) {
        return RpcError::new(
            StatusCode::BAD_REQUEST,
            INVALID_REQUEST,
            "The request id must be a string or a number",
        )
        .into_response(None);
    }
    let params = message.get("params").cloned().unwrap_or_else(|| json!({}));
    match dispatch(state, &headers, method, &params).await {
        Ok(result) => respond(
            StatusCode::OK,
            json!({"jsonrpc": "2.0", "id": id, "result": result}),
        ),
        Err(error) => error.into_response(Some(id)),
    }
}

async fn dispatch(
    state: &McpState,
    headers: &HeaderMap,
    method: &str,
    params: &Value,
) -> Result<Value, RpcError> {
    let modern = is_modern(headers, method, params)?;
    let mut result = match method {
        "initialize" if !modern => {
            let requested = params["protocolVersion"].as_str().unwrap_or_default();
            let version = LEGACY
                .iter()
                .find(|version| **version == requested)
                .unwrap_or(&LEGACY[0]);
            json!({
                "protocolVersion": version,
                "capabilities": {"tools": {}},
                "serverInfo": server_info(),
                "instructions": INSTRUCTIONS,
            })
        }
        "ping" if !modern => json!({}),
        "server/discover" if modern => json!({
            "supportedVersions": [MODERN],
            "capabilities": {"tools": {}},
            "instructions": INSTRUCTIONS,
            "ttlMs": TOOLS_TTL_MS,
            "cacheScope": "public",
        }),
        "tools/list" => {
            let mut list = json!({"tools": tools::definitions()});
            if modern {
                list["ttlMs"] = TOOLS_TTL_MS.into();
                list["cacheScope"] = "public".into();
            }
            list
        }
        "tools/call" => call_tool(state, headers, params).await?,
        _ => {
            // Older clients expect protocol errors with a 200 response.
            let status = if modern {
                StatusCode::NOT_FOUND
            } else {
                StatusCode::OK
            };
            return Err(RpcError::new(status, METHOD_NOT_FOUND, "Method not found"));
        }
    };
    if modern {
        result["resultType"] = "complete".into();
        result["_meta"] = json!({META_SERVER: server_info()});
    }
    Ok(result)
}

fn server_info() -> Value {
    json!({"name": "stricknani", "title": "Stricknani", "version": env!("CARGO_PKG_VERSION")})
}

/// Which protocol generation a request belongs to, after checking the metadata
/// and headers the stateless one requires.
fn is_modern(headers: &HeaderMap, method: &str, params: &Value) -> Result<bool, RpcError> {
    let version_header = header_text(headers, "mcp-protocol-version");
    let meta = &params["_meta"];
    let meta_version = meta[META_VERSION].as_str();
    if meta_version.is_none() && version_header != Some(MODERN) {
        return match version_header {
            // `initialize` negotiates the version in its body.
            Some(version) if method != "initialize" && !LEGACY.contains(&version) => {
                Err(RpcError::unsupported_version(version))
            }
            _ => Ok(false),
        };
    }
    let (Some(version), true) = (meta_version, meta[META_CAPABILITIES].is_object()) else {
        return Err(RpcError::new(
            StatusCode::BAD_REQUEST,
            INVALID_PARAMS,
            "params._meta must carry the protocol version and client capabilities",
        ));
    };
    let mismatch = |name: &str| {
        RpcError::new(
            StatusCode::BAD_REQUEST,
            HEADER_MISMATCH,
            format!("The {name} header is missing or does not match the request"),
        )
    };
    if version_header != Some(version) {
        return Err(mismatch("MCP-Protocol-Version"));
    }
    if version != MODERN {
        return Err(RpcError::unsupported_version(version));
    }
    if header_text(headers, "mcp-method") != Some(method) {
        return Err(mismatch("Mcp-Method"));
    }
    if method == "tools/call"
        && header_text(headers, "mcp-name")
            .and_then(decode_header)
            .as_deref()
            != params["name"].as_str()
    {
        return Err(mismatch("Mcp-Name"));
    }
    Ok(true)
}

fn header_text<'a>(headers: &'a HeaderMap, name: &str) -> Option<&'a str> {
    headers.get(name)?.to_str().ok()
}

/// Undo the `=?base64?...?=` wrapping used for values that are not plain ASCII.
fn decode_header(value: &str) -> Option<String> {
    let Some(encoded) = value
        .strip_prefix("=?base64?")
        .and_then(|value| value.strip_suffix("?="))
    else {
        return Some(value.to_owned());
    };
    let bytes = base64::engine::general_purpose::STANDARD
        .decode(encoded)
        .ok()?;
    String::from_utf8(bytes).ok()
}

/// Browsers send `Origin`; only pages of this very server may call it.
fn origin_allowed(headers: &HeaderMap) -> bool {
    let Some(origin) = headers.get(header::ORIGIN) else {
        return true;
    };
    let host = header_text(headers, "host");
    origin
        .to_str()
        .ok()
        .and_then(|origin| origin.split_once("://"))
        .is_some_and(|(_, authority)| host.is_some_and(|host| host.eq_ignore_ascii_case(authority)))
}

async fn call_tool(
    state: &McpState,
    headers: &HeaderMap,
    params: &Value,
) -> Result<Value, RpcError> {
    let invalid = |message: String| RpcError::new(StatusCode::OK, INVALID_PARAMS, message);
    let name = params["name"]
        .as_str()
        .ok_or_else(|| invalid("A tool name is required".into()))?;
    let tool =
        tools::find(name).ok_or_else(|| invalid(format!("Unknown tool: {}", preview(name))))?;
    let empty = Map::new();
    let arguments = match params.get("arguments") {
        None | Some(Value::Null) => &empty,
        Some(Value::Object(arguments)) => arguments,
        Some(_) => return Err(invalid("arguments must be an object".into())),
    };
    let api = Api {
        router: &state.api,
        headers,
        secure: state.app.secure_cookies,
    };
    let outcome = match tools::check_arguments(&tool, arguments) {
        Ok(()) => tools::run(&api, tool.name, arguments).await,
        Err(message) => Err(ToolError::message(message)),
    };
    Ok(match outcome {
        Ok(value) => json!({
            "content": [{"type": "text", "text": value.to_string()}],
            "structuredContent": value,
            "isError": false,
        }),
        // No structuredContent: the model reads the reason and can correct itself.
        Err(ToolError(value)) => json!({
            "content": [{"type": "text", "text": value.to_string()}],
            "isError": true,
        }),
    })
}

fn preview(value: &str) -> String {
    value.chars().take(64).collect()
}

/// Why a tool failed, as the `{"error": {...}}` body the API uses.
struct ToolError(Value);

impl ToolError {
    fn message(message: impl Into<String>) -> Self {
        Self(json!({"error": {"code": "validation_error", "message": message.into()}}))
    }
}

/// In-process access to API v2 with the caller's own token.
struct Api<'a> {
    router: &'a Router,
    headers: &'a HeaderMap,
    secure: bool,
}

impl Api<'_> {
    /// Run one API route. `204` answers become `null`.
    async fn send(
        &self,
        method: Method,
        path: &str,
        body: Option<Value>,
    ) -> Result<Value, ToolError> {
        let failed =
            || ToolError(json!({"error": {"code": "internal_error", "message": "Request failed"}}));
        let mut request = Request::builder().method(method).uri(path);
        // Never a cookie: the token is the only credential of this endpoint.
        for name in [header::AUTHORIZATION, header::USER_AGENT, header::HOST] {
            if let Some(value) = self.headers.get(&name) {
                request = request.header(name, value);
            }
        }
        let body = match body {
            Some(body) => {
                request = request.header(header::CONTENT_TYPE, "application/json");
                Body::from(body.to_string())
            }
            None => Body::empty(),
        };
        let request = request.body(body).map_err(|_| failed())?;
        let response = self
            .router
            .clone()
            .oneshot(request)
            .await
            .map_err(|never| match never {})?;
        let status = response.status();
        let bytes = axum::body::to_bytes(response.into_body(), MAX_RESPONSE_BYTES)
            .await
            .map_err(|_| failed())?;
        let mut value = if bytes.is_empty() {
            Value::Null
        } else {
            serde_json::from_slice(&bytes).map_err(|_| failed())?
        };
        drop_rendered_html(&mut value);
        if status.is_success() {
            Ok(value)
        } else if value.is_null() {
            Err(failed())
        } else {
            Err(ToolError(value))
        }
    }

    /// The page of an item in the web app; the Android app opens it too.
    fn page_url(&self, kind: &str, id: i64) -> Option<String> {
        let host = header_text(self.headers, "host")?;
        let scheme = if self.secure { "https" } else { "http" };
        Some(format!("{scheme}://{host}/app/{kind}/{id}"))
    }
}

/// Drop the rendered `*_html` twins of Markdown fields: they double the size
/// of a result and tell a model nothing new.
fn drop_rendered_html(value: &mut Value) {
    match value {
        Value::Object(fields) => {
            fields.retain(|name, _| !name.ends_with("_html"));
            fields.values_mut().for_each(drop_rendered_html);
        }
        Value::Array(items) => items.iter_mut().for_each(drop_rendered_html),
        _ => {}
    }
}
