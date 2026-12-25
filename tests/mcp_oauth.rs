//! OAuth sign-in for the MCP endpoint, from discovery to a tool call.

use axum::{
    Router,
    body::Body,
    http::{HeaderMap, Method, Request, StatusCode},
};
use base64::{Engine, engine::general_purpose::URL_SAFE_NO_PAD};
use http_body_util::BodyExt;
use serde_json::{Value, json};
use sha2::{Digest, Sha256};
use sqlx::SqlitePool;
use stricknani_server::{app_with_state, db};
use tower::ServiceExt;
use url::Url;

const HOST: &str = "knit.example.test";
const ORIGIN: &str = "https://knit.example.test";
const PAT: &str = "synthetic-oauth-api-pat";
const SESSION: &str = "synthetic-oauth-browser-session";
const VERIFIER: &str = "synthetic-code-verifier-that-is-long-enough-0123456789";
const CALLBACK: &str = "http://127.0.0.1:49152/callback";

struct Reply {
    status: StatusCode,
    headers: HeaderMap,
    body: Value,
}

struct Fixture {
    app: Router,
    pool: SqlitePool,
    user_id: i64,
}

fn form(pairs: &[(&str, &str)]) -> String {
    url::form_urlencoded::Serializer::new(String::new())
        .extend_pairs(pairs)
        .finish()
}

async fn fixture_with(enabled: bool) -> Fixture {
    let pool = db::connect("sqlite::memory:").await.unwrap();
    let user_id = db::create_user(&pool, "oauth@example.test", "long-password-1".into())
        .await
        .unwrap();
    for (token, purpose) in [(PAT, "api"), (SESSION, "browser")] {
        sqlx::query(
            "INSERT INTO api_tokens (user_id, name, token_hash, created_at, expires_at, purpose) \
             VALUES (?, 'synthetic', ?, unixepoch(), unixepoch() + 86400, ?)",
        )
        .bind(user_id)
        .bind(hex::encode(Sha256::digest(token.as_bytes())))
        .bind(purpose)
        .execute(&pool)
        .await
        .unwrap();
    }
    let state = db::AppState::new(pool.clone())
        .with_secure_cookies(true)
        .with_mcp_enabled(enabled);
    Fixture {
        app: app_with_state(state),
        pool,
        user_id,
    }
}

impl Fixture {
    async fn send(
        &self,
        method: Method,
        path: &str,
        headers: &[(&str, &str)],
        body: String,
    ) -> Reply {
        let mut request = Request::builder()
            .method(method)
            .uri(path)
            .header("host", HOST);
        for (name, value) in headers {
            request = request.header(*name, *value);
        }
        let response = self
            .app
            .clone()
            .oneshot(request.body(Body::from(body)).unwrap())
            .await
            .unwrap();
        let (status, headers) = (response.status(), response.headers().clone());
        let bytes = response.into_body().collect().await.unwrap().to_bytes();
        Reply {
            status,
            headers,
            body: serde_json::from_slice(&bytes).unwrap_or(Value::Null),
        }
    }

    async fn get(&self, path: &str) -> Reply {
        self.send(Method::GET, path, &[], String::new()).await
    }

    async fn browser(&self, method: Method, path: &str, body: String) -> Reply {
        let cookie = format!("__Host-stricknani_session={SESSION}");
        let session = self
            .send(
                Method::GET,
                "/api/v2/session",
                &[("cookie", &cookie)],
                String::new(),
            )
            .await;
        let csrf = session.body["data"]["csrf_token"].as_str().unwrap();
        self.send(
            method,
            path,
            &[
                ("cookie", &cookie),
                ("origin", ORIGIN),
                ("x-csrf-token", csrf),
                ("content-type", "application/json"),
            ],
            body,
        )
        .await
    }

    async fn register(&self, redirect_uri: &str) -> Reply {
        self.send(
            Method::POST,
            "/oauth/register",
            &[("content-type", "application/json")],
            json!({"client_name": "Knit Bot", "redirect_uris": [redirect_uri],
                   "token_endpoint_auth_method": "client_secret_post"})
            .to_string(),
        )
        .await
    }

    async fn client_id(&self) -> String {
        let reply = self.register("http://127.0.0.1/callback").await;
        assert_eq!(reply.status, StatusCode::CREATED);
        reply.body["client_id"].as_str().unwrap().to_owned()
    }

    async fn answer(&self, request: &Value, approve: bool) -> Reply {
        self.browser(
            Method::POST,
            "/api/v2/account/mcp-authorization",
            json!({"request": request, "approve": approve}).to_string(),
        )
        .await
    }

    async fn code(&self, client_id: &str) -> String {
        let reply = self.answer(&authorization(client_id), true).await;
        assert_eq!(reply.status, StatusCode::OK, "{}", reply.body);
        let redirect = Url::parse(reply.body["data"]["redirect_to"].as_str().unwrap()).unwrap();
        assert!(redirect.as_str().starts_with(CALLBACK));
        assert_eq!(query(&redirect, "state").as_deref(), Some("a state&more"));
        assert_eq!(query(&redirect, "iss").as_deref(), Some(ORIGIN));
        query(&redirect, "code").unwrap()
    }

    async fn token(&self, pairs: &[(&str, &str)]) -> Reply {
        self.send(
            Method::POST,
            "/oauth/token",
            &[("content-type", "application/x-www-form-urlencoded")],
            form(pairs),
        )
        .await
    }

    async fn exchange(&self, client_id: &str, code: &str) -> Reply {
        self.token(&[
            ("grant_type", "authorization_code"),
            ("client_id", client_id),
            ("code", code),
            ("code_verifier", VERIFIER),
            ("redirect_uri", CALLBACK),
            ("resource", "https://knit.example.test/mcp"),
        ])
        .await
    }

    async fn refresh(&self, client_id: &str, token: &str) -> Reply {
        self.token(&[
            ("grant_type", "refresh_token"),
            ("client_id", client_id),
            ("refresh_token", token),
        ])
        .await
    }

    /// Sign in completely: client id, access token and refresh token.
    async fn connect(&self) -> (String, String, String) {
        let client_id = self.client_id().await;
        let code = self.code(&client_id).await;
        let reply = self.exchange(&client_id, &code).await;
        assert_eq!(reply.status, StatusCode::OK, "{}", reply.body);
        assert_eq!(reply.headers["cache-control"], "no-store");
        let (access, refresh) = tokens(&reply);
        (client_id, access, refresh)
    }

    async fn mcp(&self, token: &str) -> Reply {
        self.send(
            Method::POST,
            "/mcp",
            &[
                ("authorization", &format!("Bearer {token}")),
                ("content-type", "application/json"),
            ],
            json!({"jsonrpc": "2.0", "id": 1, "method": "tools/call",
                   "params": {"name": "create_project", "arguments": {"name": "Socks"}}})
            .to_string(),
        )
        .await
    }

    async fn works(&self, token: &str) -> bool {
        let reply = self.mcp(token).await;
        if reply.status == StatusCode::UNAUTHORIZED {
            return false;
        }
        assert_eq!(reply.body["result"]["isError"], false, "{}", reply.body);
        true
    }
}

fn tokens(reply: &Reply) -> (String, String) {
    let text = |name: &str| reply.body[name].as_str().unwrap().to_owned();
    (text("access_token"), text("refresh_token"))
}

fn query(url: &Url, name: &str) -> Option<String> {
    url.query_pairs()
        .find(|(key, _)| key == name)
        .map(|(_, value)| value.into_owned())
}

fn authorization(client_id: &str) -> Value {
    json!({
        "response_type": "code",
        "client_id": client_id,
        "redirect_uri": CALLBACK,
        "code_challenge": URL_SAFE_NO_PAD.encode(Sha256::digest(VERIFIER.as_bytes())),
        "code_challenge_method": "S256",
        "state": "a state&more",
        "resource": "https://knit.example.test/mcp",
    })
}

#[tokio::test]
async fn a_client_finds_the_way_from_the_401_to_the_sign_in() {
    let fixture = fixture_with(true).await;
    let reply = fixture.send(Method::POST, "/mcp", &[], "{}".into()).await;
    assert_eq!(reply.status, StatusCode::UNAUTHORIZED);
    assert_eq!(
        reply.headers["www-authenticate"],
        "Bearer resource_metadata=\"https://knit.example.test/.well-known/oauth-protected-resource/mcp\""
    );
    let reply = fixture.mcp("unknown").await;
    assert!(
        reply.headers["www-authenticate"]
            .to_str()
            .unwrap()
            .ends_with("error=\"invalid_token\"")
    );

    for path in [
        "/.well-known/oauth-protected-resource/mcp",
        "/.well-known/oauth-protected-resource",
    ] {
        let resource = fixture.get(path).await;
        assert_eq!(resource.status, StatusCode::OK);
        assert_eq!(resource.body["resource"], "https://knit.example.test/mcp");
        assert_eq!(resource.body["authorization_servers"], json!([ORIGIN]));
    }
    let server = fixture
        .get("/.well-known/oauth-authorization-server")
        .await
        .body;
    assert_eq!(server["issuer"], ORIGIN);
    assert_eq!(
        server["authorization_endpoint"],
        "https://knit.example.test/app/connect"
    );
    assert_eq!(server["code_challenge_methods_supported"], json!(["S256"]));
    assert_eq!(
        server["token_endpoint_auth_methods_supported"],
        json!(["none"])
    );
    assert_eq!(server["client_id_metadata_document_supported"], true);
}

#[tokio::test]
async fn nothing_is_served_while_mcp_is_off() {
    let fixture = fixture_with(false).await;
    for path in [
        "/.well-known/oauth-protected-resource/mcp",
        "/.well-known/oauth-authorization-server",
    ] {
        assert_eq!(fixture.get(path).await.status, StatusCode::NOT_FOUND);
    }
    assert_eq!(
        fixture.register(CALLBACK).await.status,
        StatusCode::NOT_FOUND
    );
    assert_eq!(
        fixture.answer(&authorization("x"), true).await.status,
        StatusCode::NOT_FOUND
    );
}

#[tokio::test]
async fn an_approved_assistant_uses_tools_and_shows_up_as_an_app() {
    let fixture = fixture_with(true).await;
    let client_id = fixture.client_id().await;
    let request = authorization(&client_id);
    let pairs: Vec<(&str, &str)> = request
        .as_object()
        .unwrap()
        .iter()
        .map(|(name, value)| (name.as_str(), value.as_str().unwrap()))
        .collect();
    let shown = fixture
        .browser(
            Method::GET,
            &format!("/api/v2/account/mcp-authorization?{}", form(&pairs)),
            String::new(),
        )
        .await;
    assert_eq!(
        shown.body["data"],
        json!({"client_name": "Knit Bot", "client_host": null,
               "redirect_host": "127.0.0.1", "local": true})
    );

    let (_, access, _) = fixture.connect().await;
    assert!(fixture.works(&access).await);
    // Both ways to sign in work side by side.
    assert!(fixture.works(PAT).await);
    let owner: i64 = sqlx::query_scalar("SELECT DISTINCT owner_id FROM projects")
        .fetch_one(&fixture.pool)
        .await
        .unwrap();
    assert_eq!(owner, fixture.user_id);

    let apps = fixture
        .browser(Method::GET, "/api/v2/account/api-tokens", String::new())
        .await;
    let app = &apps.body["data"][0];
    assert_eq!(app["name"], "Knit Bot (MCP)");
    let revoked = fixture
        .browser(
            Method::DELETE,
            &format!("/api/v2/account/api-tokens/{}", app["id"]),
            String::new(),
        )
        .await;
    assert!(revoked.status.is_success());
    assert!(!fixture.works(&access).await);
}

#[tokio::test]
async fn oauth_tokens_open_nothing_but_the_mcp_endpoint() {
    let fixture = fixture_with(true).await;
    let (_, access, refresh) = fixture.connect().await;
    for token in [&access, &refresh] {
        for path in [
            "/api/v2/account",
            "/api/v2/account/api-tokens",
            "/api/v2/projects",
            "/api/v1/projects",
        ] {
            let reply = fixture
                .send(
                    Method::GET,
                    path,
                    &[("authorization", &format!("Bearer {token}"))],
                    String::new(),
                )
                .await;
            assert_eq!(reply.status, StatusCode::UNAUTHORIZED, "{path}");
        }
    }
    assert!(!fixture.works(&refresh).await);
}

#[tokio::test]
async fn only_a_signed_in_browser_can_approve() {
    let fixture = fixture_with(true).await;
    let body = json!({"request": authorization(&fixture.client_id().await), "approve": true});
    let path = "/api/v2/account/mcp-authorization";
    let token = format!("Bearer {PAT}");
    let cookie = format!("__Host-stricknani_session={SESSION}");
    for (headers, status) in [
        (vec![("origin", ORIGIN)], StatusCode::UNAUTHORIZED),
        (
            vec![("origin", ORIGIN), ("authorization", token.as_str())],
            StatusCode::UNAUTHORIZED,
        ),
        // Without the CSRF token.
        (
            vec![("origin", ORIGIN), ("cookie", cookie.as_str())],
            StatusCode::FORBIDDEN,
        ),
    ] {
        let mut headers = headers;
        headers.push(("content-type", "application/json"));
        let reply = fixture
            .send(Method::POST, path, &headers, body.to_string())
            .await;
        assert_eq!(reply.status, status);
    }

    let refused = fixture.answer(&body["request"], false).await;
    let redirect = Url::parse(refused.body["data"]["redirect_to"].as_str().unwrap()).unwrap();
    assert_eq!(query(&redirect, "error").as_deref(), Some("access_denied"));
    assert_eq!(query(&redirect, "code"), None);
}

#[tokio::test]
async fn unsafe_requests_are_never_offered() {
    let fixture = fixture_with(true).await;
    for uri in [
        "http://assistant.example/callback",
        "javascript:alert(1)",
        "https://assistant.example/#fragment",
    ] {
        let reply = fixture.register(uri).await;
        assert_eq!(reply.body["error"], "invalid_redirect_uri", "{uri}");
    }
    let client_id = fixture.client_id().await;
    for (field, value, code) in [
        (
            "redirect_uri",
            "https://evil.example/cb",
            "invalid_redirect_uri",
        ),
        ("client_id", "dcr.broken", "unknown_client"),
        ("response_type", "token", "invalid_authorization_request"),
        ("code_challenge", "short", "invalid_authorization_request"),
        (
            "code_challenge_method",
            "plain",
            "invalid_authorization_request",
        ),
        (
            "resource",
            "https://other.example/mcp",
            "invalid_authorization_request",
        ),
    ] {
        let mut request = authorization(&client_id);
        request[field] = value.into();
        let reply = fixture.answer(&request, true).await;
        assert_eq!(reply.status, StatusCode::BAD_REQUEST, "{field}");
        assert_eq!(reply.body["error"]["code"], code, "{field}");
    }
}

#[tokio::test]
async fn a_code_needs_its_verifier_and_a_second_use_ends_the_connection() {
    let fixture = fixture_with(true).await;
    let client_id = fixture.client_id().await;
    let code = fixture.code(&client_id).await;
    let wrong = fixture
        .token(&[
            ("grant_type", "authorization_code"),
            ("client_id", &client_id),
            ("code", &code),
            ("code_verifier", "something-else"),
        ])
        .await;
    assert_eq!(wrong.status, StatusCode::BAD_REQUEST);
    assert_eq!(wrong.body["error"], "invalid_grant");

    let (access, _) = tokens(&fixture.exchange(&client_id, &code).await);
    assert!(fixture.works(&access).await);
    let replay = fixture.exchange(&client_id, &code).await;
    assert_eq!(replay.body["error"], "invalid_grant");
    assert!(!fixture.works(&access).await);

    let expired = fixture.code(&client_id).await;
    sqlx::query("UPDATE mcp_oauth_codes SET expires_at = unixepoch() - 1")
        .execute(&fixture.pool)
        .await
        .unwrap();
    let reply = fixture.exchange(&client_id, &expired).await;
    assert_eq!(reply.body["error"], "invalid_grant");
}

#[tokio::test]
async fn refresh_tokens_rotate_and_a_late_reuse_ends_the_connection() {
    let fixture = fixture_with(true).await;
    let (client_id, first_access, first_refresh) = fixture.connect().await;
    sqlx::query("UPDATE mcp_oauth_tokens SET expires_at = unixepoch() - 1 WHERE kind = 'access'")
        .execute(&fixture.pool)
        .await
        .unwrap();
    assert!(!fixture.works(&first_access).await);

    let other = fixture.refresh("another-client", &first_refresh).await;
    assert_eq!(other.body["error"], "invalid_grant");
    let (access, _) = tokens(&fixture.refresh(&client_id, &first_refresh).await);
    assert!(fixture.works(&access).await);

    // A second session of the same client refreshing right after gets its own tokens.
    let (parallel, _) = tokens(&fixture.refresh(&client_id, &first_refresh).await);
    assert!(fixture.works(&parallel).await);
    assert!(fixture.works(&access).await);

    sqlx::query("UPDATE mcp_oauth_tokens SET used_at = used_at - 3600 WHERE used_at IS NOT NULL")
        .execute(&fixture.pool)
        .await
        .unwrap();
    let late = fixture.refresh(&client_id, &first_refresh).await;
    assert_eq!(late.status, StatusCode::BAD_REQUEST);
    assert_eq!(late.body["error"], "invalid_grant");
    assert!(!fixture.works(&access).await);
    assert!(!fixture.works(&parallel).await);
}

#[tokio::test]
async fn a_disabled_account_loses_its_connections() {
    let fixture = fixture_with(true).await;
    let (client_id, access, refresh) = fixture.connect().await;
    sqlx::query("UPDATE users SET active = 0")
        .execute(&fixture.pool)
        .await
        .unwrap();
    assert!(!fixture.works(&access).await);
    let reply = fixture.refresh(&client_id, &refresh).await;
    assert_eq!(reply.body["error"], "invalid_grant");
}
