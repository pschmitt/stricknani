//! The Model Context Protocol endpoint, driven like a client drives it.

use axum::{
    Router,
    body::Body,
    http::{HeaderMap, Request, StatusCode},
};
use http_body_util::BodyExt;
use serde_json::{Value, json};
use sha2::{Digest, Sha256};
use sqlx::SqlitePool;
use stricknani_server::{app_with_state, db};
use tower::ServiceExt;

const PAT: &str = "synthetic-mcp-api-pat";
const OTHER_PAT: &str = "synthetic-other-mcp-api-pat";
const SESSION: &str = "synthetic-mcp-browser-session";
const MODERN: &str = "2026-07-28";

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

async fn add_token(pool: &SqlitePool, user_id: i64, token: &str, purpose: &str) {
    sqlx::query(
        "INSERT INTO api_tokens (user_id, name, token_hash, created_at, expires_at, purpose) \
         VALUES (?, 'synthetic', ?, unixepoch(), unixepoch() + 86400, ?)",
    )
    .bind(user_id)
    .bind(hex::encode(Sha256::digest(token.as_bytes())))
    .bind(purpose)
    .execute(pool)
    .await
    .unwrap();
}

async fn fixture_with(enabled: bool) -> Fixture {
    let pool = db::connect("sqlite::memory:").await.unwrap();
    let user_id = db::create_user(&pool, "mcp@example.test", "long-password-1".into())
        .await
        .unwrap();
    let other_id = db::create_user(&pool, "other@example.test", "long-password-2".into())
        .await
        .unwrap();
    add_token(&pool, user_id, PAT, "api").await;
    add_token(&pool, user_id, SESSION, "browser").await;
    add_token(&pool, other_id, OTHER_PAT, "api").await;
    let state = db::AppState::new(pool.clone())
        .with_secure_cookies(true)
        .with_mcp_enabled(enabled);
    Fixture {
        app: app_with_state(state),
        pool,
        user_id,
    }
}

async fn fixture() -> Fixture {
    fixture_with(true).await
}

impl Fixture {
    async fn send(&self, request: Request<Body>) -> Reply {
        let response = self.app.clone().oneshot(request).await.unwrap();
        let (status, headers) = (response.status(), response.headers().clone());
        let bytes = response.into_body().collect().await.unwrap().to_bytes();
        Reply {
            status,
            headers,
            body: serde_json::from_slice(&bytes).unwrap_or(Value::Null),
        }
    }

    async fn post(&self, token: Option<&str>, headers: &[(&str, &str)], body: Value) -> Reply {
        let mut request = Request::post("/mcp")
            .header("host", "app.example.test")
            .header("content-type", "application/json")
            .header("accept", "application/json, text/event-stream");
        if let Some(token) = token {
            request = request.header("authorization", format!("Bearer {token}"));
        }
        for (name, value) in headers {
            request = request.header(*name, *value);
        }
        self.send(request.body(Body::from(body.to_string())).unwrap())
            .await
    }

    /// A tool call by an `initialize`-era client: the result object.
    async fn call_as(&self, token: &str, name: &str, arguments: Value) -> Value {
        let reply = self
            .post(
                Some(token),
                &[("mcp-protocol-version", "2025-11-25")],
                json!({"jsonrpc": "2.0", "id": 7, "method": "tools/call",
                       "params": {"name": name, "arguments": arguments}}),
            )
            .await;
        assert_eq!(reply.status, StatusCode::OK);
        assert_eq!(reply.body["id"], 7);
        reply.body["result"].clone()
    }

    async fn ok(&self, name: &str, arguments: Value) -> Value {
        let result = self.call_as(PAT, name, arguments).await;
        assert_eq!(result["isError"], false, "{name}: {result}");
        let text: Value =
            serde_json::from_str(result["content"][0]["text"].as_str().unwrap()).unwrap();
        assert_eq!(text, result["structuredContent"]);
        text
    }

    async fn error(&self, name: &str, arguments: Value) -> Value {
        tool_error(&self.call_as(PAT, name, arguments).await)
    }
}

fn tool_error(result: &Value) -> Value {
    assert_eq!(result["isError"], true, "{result}");
    let text: Value = serde_json::from_str(result["content"][0]["text"].as_str().unwrap()).unwrap();
    text["error"].clone()
}

fn rpc(method: &str, params: Value) -> Value {
    json!({"jsonrpc": "2.0", "id": 1, "method": method, "params": params})
}

fn modern(method: &str, mut params: Value) -> Value {
    params["_meta"] = json!({
        "io.modelcontextprotocol/protocolVersion": MODERN,
        "io.modelcontextprotocol/clientCapabilities": {},
    });
    rpc(method, params)
}

#[tokio::test]
async fn disabled_by_default() {
    let fixture = fixture_with(false).await;
    let reply = fixture
        .post(Some(PAT), &[], rpc("tools/list", json!({})))
        .await;
    assert_eq!(reply.status, StatusCode::NOT_FOUND);
}

#[tokio::test]
async fn only_api_tokens_are_accepted() {
    let fixture = fixture().await;
    let cookie = format!("__Host-stricknani_session={SESSION}");
    for (token, headers) in [
        (None, vec![]),
        (Some("wrong"), vec![]),
        (Some(SESSION), vec![]),
        (None, vec![("cookie", cookie.as_str())]),
    ] {
        let reply = fixture
            .post(token, &headers, rpc("tools/list", json!({})))
            .await;
        assert_eq!(reply.status, StatusCode::UNAUTHORIZED);
        assert!(
            reply.headers["www-authenticate"]
                .to_str()
                .unwrap()
                .starts_with("Bearer resource_metadata=")
        );
    }
    let foreign = fixture
        .post(
            Some(PAT),
            &[("origin", "https://evil.example")],
            rpc("tools/list", json!({})),
        )
        .await;
    assert_eq!(foreign.status, StatusCode::FORBIDDEN);
    let own = fixture
        .post(
            Some(PAT),
            &[("origin", "https://app.example.test")],
            rpc("tools/list", json!({})),
        )
        .await;
    assert_eq!(own.status, StatusCode::OK);
}

#[tokio::test]
async fn initialize_era_handshake() {
    let fixture = fixture().await;
    for (requested, answered) in [
        ("2025-06-18", "2025-06-18"),
        ("2025-11-25", "2025-11-25"),
        ("1999-01-01", "2025-11-25"),
    ] {
        let reply = fixture
            .post(
                Some(PAT),
                &[],
                rpc(
                    "initialize",
                    json!({"protocolVersion": requested, "capabilities": {},
                           "clientInfo": {"name": "test", "version": "1"}}),
                ),
            )
            .await;
        assert_eq!(reply.status, StatusCode::OK);
        assert_eq!(reply.body["result"]["protocolVersion"], answered);
        assert_eq!(reply.body["result"]["serverInfo"]["name"], "stricknani");
    }
    let initialized = fixture
        .post(
            Some(PAT),
            &[],
            json!({"jsonrpc": "2.0", "method": "notifications/initialized"}),
        )
        .await;
    assert_eq!(initialized.status, StatusCode::ACCEPTED);
    let ping = fixture.post(Some(PAT), &[], rpc("ping", json!({}))).await;
    assert_eq!(ping.body["result"], json!({}));
    let unknown = fixture
        .post(Some(PAT), &[], rpc("resources/list", json!({})))
        .await;
    assert_eq!(unknown.body["error"]["code"], -32601);
    let version = fixture
        .post(
            Some(PAT),
            &[("mcp-protocol-version", "1999-01-01")],
            rpc("tools/list", json!({})),
        )
        .await;
    assert_eq!(version.status, StatusCode::BAD_REQUEST);
    assert_eq!(version.body["error"]["code"], -32022);
    let stream = fixture
        .send(
            Request::get("/mcp")
                .header("host", "app.example.test")
                .body(Body::empty())
                .unwrap(),
        )
        .await;
    assert_eq!(stream.status, StatusCode::METHOD_NOT_ALLOWED);
}

#[tokio::test]
async fn stateless_era_requests() {
    let fixture = fixture().await;
    let version = ("mcp-protocol-version", MODERN);
    let discover = fixture
        .post(
            Some(PAT),
            &[version, ("mcp-method", "server/discover")],
            modern("server/discover", json!({})),
        )
        .await;
    assert_eq!(discover.status, StatusCode::OK);
    assert_eq!(
        discover.body["result"]["supportedVersions"],
        json!([MODERN])
    );
    assert_eq!(discover.body["result"]["resultType"], "complete");

    let call = modern("tools/call", json!({"name": "list_yarns"}));
    let headers = [
        version,
        ("mcp-method", "tools/call"),
        ("mcp-name", "list_yarns"),
    ];
    let reply = fixture.post(Some(PAT), &headers, call.clone()).await;
    assert_eq!(reply.status, StatusCode::OK);
    assert_eq!(reply.body["result"]["resultType"], "complete");
    assert_eq!(reply.body["result"]["isError"], false);
    let encoded = [
        version,
        ("mcp-method", "tools/call"),
        ("mcp-name", "=?base64?bGlzdF95YXJucw==?="),
    ];
    let reply = fixture.post(Some(PAT), &encoded, call.clone()).await;
    assert_eq!(reply.status, StatusCode::OK);

    let wrong_name = [
        version,
        ("mcp-method", "tools/call"),
        ("mcp-name", "list_projects"),
    ];
    for headers in [&headers[..2], &headers[..1], &headers[1..], &wrong_name] {
        let reply = fixture.post(Some(PAT), headers, call.clone()).await;
        assert_eq!(reply.status, StatusCode::BAD_REQUEST);
        assert_eq!(reply.body["error"]["code"], -32020);
    }
    let no_meta = fixture
        .post(
            Some(PAT),
            &[version, ("mcp-method", "tools/list")],
            rpc("tools/list", json!({})),
        )
        .await;
    assert_eq!(no_meta.status, StatusCode::BAD_REQUEST);
    assert_eq!(no_meta.body["error"]["code"], -32602);
    let gone = fixture
        .post(
            Some(PAT),
            &[version, ("mcp-method", "ping")],
            modern("ping", json!({})),
        )
        .await;
    assert_eq!(gone.status, StatusCode::NOT_FOUND);
    assert_eq!(gone.body["error"]["code"], -32601);
}

#[tokio::test]
async fn tools_have_valid_schemas() {
    let fixture = fixture().await;
    let reply = fixture
        .post(Some(PAT), &[], rpc("tools/list", json!({})))
        .await;
    let tools = reply.body["result"]["tools"].as_array().unwrap();
    assert_eq!(tools.len(), 16);
    for tool in tools {
        let schema = &tool["inputSchema"];
        assert_eq!(schema["type"], "object", "{tool}");
        for required in schema["required"].as_array().unwrap() {
            assert!(
                schema["properties"]
                    .get(required.as_str().unwrap())
                    .is_some(),
                "{tool}"
            );
        }
        assert!(tool["annotations"]["readOnlyHint"].is_boolean());
    }
}

#[tokio::test]
async fn project_update_keeps_the_other_fields() {
    let fixture = fixture().await;
    let yarn = fixture
        .ok(
            "create_yarn",
            json!({"name": "Sock yarn", "weight_grams": 100, "brand": null}),
        )
        .await;
    let created = fixture
        .ok(
            "create_project",
            json!({
                "name": "Socks",
                "category": "Accessories",
                "needles": "2.5 mm",
                "stitch_sample": "30 x 42",
                "description": "**Warm** socks",
                "notes": "For winter",
                "other_materials": "Markers",
                "tags": ["gift", "wool"],
                "link": "https://example.test/socks",
                "washing_instructions": "Cold",
                "washing_symbols": {"temperature": "30", "drying": "flat"},
                "yarn_ids": [yarn["data"]["id"]],
                "steps": [{"title": "Cuff", "description": "Rib"}, {"title": "Heel"}],
            }),
        )
        .await["data"]
        .clone();
    let id = created["id"].as_i64().unwrap();
    assert_eq!(
        created["url"],
        format!("https://app.example.test/app/projects/{id}")
    );
    assert!(created.get("description_html").is_none());
    assert_eq!(created["steps"][1]["step_number"], 2);

    let updated = fixture
        .ok("update_project", json!({"id": id, "status": "done"}))
        .await["data"]
        .clone();
    assert_eq!(updated["status"], "done");
    let mut expected = created.clone();
    expected["status"] = "done".into();
    expected["updated_at"] = updated["updated_at"].clone();
    assert_eq!(updated, expected, "only the status may change");

    // Reorder: the kept step stays the same step, null clears a field.
    let steps = json!([{"title": "Toe"}, {"id": created["steps"][0]["id"], "title": "Cuff"}]);
    let updated = fixture
        .ok(
            "update_project",
            json!({"id": id, "notes": null, "washing_instructions": null,
                   "washing_symbols": null, "steps": steps}),
        )
        .await["data"]
        .clone();
    assert_eq!(updated["notes"], Value::Null);
    assert_eq!(updated["washing_instructions"], Value::Null);
    assert_eq!(updated["steps"][0]["title"], "Toe");
    assert_eq!(updated["steps"][1]["id"], created["steps"][0]["id"]);
    assert_eq!(updated["tags"], created["tags"]);

    let conflict = fixture
        .error(
            "update_project",
            json!({"id": id, "name": "Old", "expected_updated_at": created["updated_at"]}),
        )
        .await;
    assert_eq!(conflict["code"], "conflict");
}

#[tokio::test]
async fn yarn_update_keeps_the_other_fields() {
    let fixture = fixture().await;
    let created = fixture
        .ok(
            "create_yarn",
            json!({
                "name": "Merino", "description": "Soft", "brand": "Acme", "colorway": "Rose",
                "dye_lot": "12", "fiber_content": "100% merino", "weight_category": "DK",
                "recommended_needles": "4 mm", "weight_grams": 50, "length_meters": 120,
                "notes": "Three skeins", "link": "https://example.test/yarn",
                "washing_instructions": "By hand", "washing_symbols": {"temperature": "hand_wash"},
            }),
        )
        .await["data"]
        .clone();
    let updated = fixture
        .ok(
            "update_yarn",
            json!({"id": created["id"], "colorway": "Sage"}),
        )
        .await["data"]
        .clone();
    let mut expected = created;
    expected["colorway"] = "Sage".into();
    expected["updated_at"] = updated["updated_at"].clone();
    assert_eq!(updated, expected);
}

#[tokio::test]
async fn lists_favorites_trash_and_gauge() {
    let fixture = fixture().await;
    let project = fixture
        .ok(
            "create_project",
            json!({"name": "Hat & scarf", "tags": ["a&b"], "category": "Head"}),
        )
        .await;
    let id = project["data"]["id"].clone();
    fixture
        .ok("create_project", json!({"name": "Blanket"}))
        .await;

    for filter in [
        json!({"q": "Hat & scarf"}),
        json!({"tag": "a&b"}),
        json!({"category": "Head"}),
    ] {
        let list = fixture.ok("list_projects", filter.clone()).await;
        assert_eq!(list["data"].as_array().unwrap().len(), 1, "{filter}");
        assert_eq!(list["data"][0]["id"], id);
    }
    let favorite = json!({"kind": "project", "id": id, "favorite": true});
    let item = fixture.ok("set_favorite", favorite).await;
    assert_eq!(item["data"]["is_favorite"], true);
    let list = fixture.ok("list_projects", json!({"favorite": true})).await;
    assert_eq!(list["data"].as_array().unwrap().len(), 1);
    assert_eq!(
        fixture.ok("list_categories", json!({})).await["data"][0]["name"],
        "Head"
    );
    let tags = fixture.ok("list_project_tags", json!({})).await;
    assert_eq!(tags["data"].as_array().unwrap().len(), 1);

    fixture.ok("delete_project", json!({"id": id})).await;
    let list = fixture.ok("list_projects", json!({})).await;
    assert_eq!(list["data"].as_array().unwrap().len(), 1);
    let trash = fixture.ok("list_trash", json!({})).await;
    assert_eq!(trash["data"].as_array().unwrap().len(), 1);
    let restored = fixture
        .ok("restore_from_trash", json!({"kind": "project", "id": id}))
        .await;
    assert_eq!(restored["data"]["trashed_at"], Value::Null);

    let gauge = fixture
        .ok(
            "calculate_gauge",
            json!({"pattern_gauge_stitches": 20, "pattern_gauge_rows": 28,
                   "user_gauge_stitches": 22, "user_gauge_rows": 28,
                   "pattern_cast_on_stitches": 100}),
        )
        .await;
    assert_eq!(gauge["data"]["adjusted_stitches"], "110");
}

#[tokio::test]
async fn bad_arguments_are_reported_to_the_model() {
    let fixture = fixture().await;
    for (tool, arguments) in [
        ("create_project", json!({})),
        ("create_project", json!({"name": "X", "titel": "typo"})),
        (
            "create_project",
            json!({"name": "X", "steps": [{"title": "A", "text": "typo"}]}),
        ),
        ("create_project", json!({"name": "X", "status": "paused"})),
        ("get_project", json!({"id": "1/../../admin/users"})),
        ("get_project", json!({"id": -1})),
        (
            "set_favorite",
            json!({"kind": "user", "id": 1, "favorite": true}),
        ),
        ("list_projects", json!({"page": "abc"})),
    ] {
        let error = fixture.error(tool, arguments).await;
        assert_eq!(error["code"], "validation_error", "{tool}");
    }
    assert_eq!(
        fixture.ok("list_projects", json!({})).await["data"],
        json!([])
    );
    let reply = fixture
        .post(
            Some(PAT),
            &[],
            rpc("tools/call", json!({"name": "drop_everything"})),
        )
        .await;
    assert_eq!(reply.body["error"]["code"], -32602);
}

#[tokio::test]
async fn access_rules_and_audit_are_those_of_the_api() {
    let fixture = fixture().await;
    let project = fixture
        .ok("create_project", json!({"name": "Private"}))
        .await;
    let id = project["data"]["id"].clone();
    for (tool, arguments) in [
        ("get_project", json!({"id": id})),
        ("update_project", json!({"id": id, "name": "Taken"})),
        ("delete_project", json!({"id": id})),
    ] {
        let error = tool_error(&fixture.call_as(OTHER_PAT, tool, arguments).await);
        assert_eq!(error["code"], "not_found", "{tool}");
    }
    let list = fixture.call_as(OTHER_PAT, "list_projects", json!({})).await;
    assert_eq!(list["structuredContent"]["data"], json!([]));

    // Administrators see their own library unless they ask for everybody's.
    sqlx::query("UPDATE users SET is_admin = 1 WHERE email = 'other@example.test'")
        .execute(&fixture.pool)
        .await
        .unwrap();
    for (arguments, count) in [(json!({}), 0), (json!({"scope": "all"}), 1)] {
        let list = fixture.call_as(OTHER_PAT, "list_projects", arguments).await;
        let items = &list["structuredContent"]["data"];
        assert_eq!(items.as_array().unwrap().len(), count);
    }

    let events: i64 =
        sqlx::query_scalar("SELECT COUNT(*) FROM audit_events WHERE actor_user_id = ?")
            .bind(fixture.user_id)
            .fetch_one(&fixture.pool)
            .await
            .unwrap();
    assert!(events > 0, "the creation is in the audit log");
}
