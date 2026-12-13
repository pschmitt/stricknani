//! The callback route and provider id follow the configured provider id.

use std::sync::Arc;

use axum::{Router, http::StatusCode};
use stricknani_server::{api_v2, db, oidc::OidcProvider, oidc_http_state::OidcRuntime};
use tower::ServiceExt;

mod common;

use common::oidc::MockOidcIssuer;

async fn app_with_id(id: &str) -> Router {
    let mock = MockOidcIssuer::start().await;
    let provider = Arc::new(
        OidcProvider::discover(mock.provider_config_with_id(id, Vec::new()))
            .await
            .unwrap(),
    );
    let pool = db::connect("sqlite::memory:").await.unwrap();
    let state = db::AppState::new(pool)
        .with_secure_cookies(true)
        .with_oidc(Arc::new(OidcRuntime::new(provider)));
    api_v2::router(state, false)
}

async fn get(app: &Router, uri: &str) -> StatusCode {
    app.clone()
        .oneshot(
            axum::http::Request::builder()
                .uri(uri)
                .body(axum::body::Body::empty())
                .unwrap(),
        )
        .await
        .unwrap()
        .status()
}

#[tokio::test]
async fn only_the_configured_id_has_a_callback_route() {
    let app = app_with_id("kanidm").await;
    // The old path is not routed unless it is the configured id.
    assert_eq!(
        get(&app, "/auth/oidc/callback/authelia?state=x").await,
        StatusCode::NOT_FOUND
    );
    // The configured id reaches the flow (unknown state, so a flow error, not 404).
    assert_ne!(
        get(&app, "/auth/oidc/callback/kanidm?state=x").await,
        StatusCode::NOT_FOUND
    );
}
