//! Login rate limits behind a reverse proxy: with `TRUSTED_PROXIES` every forwarded client has
//! its own budget; without it (or from an untrusted peer) the header changes nothing.

use std::net::SocketAddr;

use axum::Router;
use axum::body::Body;
use axum::extract::ConnectInfo;
use axum::http::{Request, StatusCode};
use stricknani_server::client_ip::{TrustedProxies, with_trusted_proxies};
use stricknani_server::{auth, db};
use tower::ServiceExt;

async fn app(proxies: &str) -> Router {
    let pool = db::connect("sqlite::memory:").await.unwrap();
    db::create_user(
        &pool,
        "knitter@example.test",
        "a-long-test-password".to_owned(),
    )
    .await
    .unwrap();
    db::create_user(
        &pool,
        "other@example.test",
        "another-long-test-password".to_owned(),
    )
    .await
    .unwrap();
    with_trusted_proxies(
        auth::router().with_state(db::AppState::new(pool)),
        TrustedProxies::parse(proxies).unwrap(),
    )
}

async fn attempt(
    app: &Router,
    peer: &str,
    forwarded_for: Option<&str>,
    email: &str,
    password: &str,
) -> StatusCode {
    let mut request = Request::post("/auth/token").header("content-type", "application/json");
    if let Some(forwarded_for) = forwarded_for {
        request = request.header("x-forwarded-for", forwarded_for);
    }
    let mut request = request
        .body(Body::from(
            serde_json::json!({ "email": email, "password": password }).to_string(),
        ))
        .unwrap();
    let peer: SocketAddr = format!("{peer}:50000").parse().unwrap();
    request.extensions_mut().insert(ConnectInfo(peer));
    app.clone().oneshot(request).await.unwrap().status()
}

#[tokio::test]
async fn forwarded_clients_behind_a_trusted_proxy_are_limited_independently() {
    let app = app("loopback").await;
    // Client A burns its budget against one account.
    for _ in 0..5 {
        assert_eq!(
            attempt(
                &app,
                "127.0.0.1",
                Some("198.51.100.1"),
                "knitter@example.test",
                "wrong-password-1"
            )
            .await,
            StatusCode::UNAUTHORIZED
        );
    }
    assert_eq!(
        attempt(
            &app,
            "127.0.0.1",
            Some("198.51.100.1"),
            "knitter@example.test",
            "wrong-password-1"
        )
        .await,
        StatusCode::TOO_MANY_REQUESTS
    );
    // Client B, behind the same proxy, still signs in to the same account.
    assert_eq!(
        attempt(
            &app,
            "127.0.0.1",
            Some("198.51.100.2"),
            "knitter@example.test",
            "a-long-test-password"
        )
        .await,
        StatusCode::OK
    );
    // A client cannot dodge its own limit by prepending addresses: the proxy's
    // appended entry is what counts.
    assert_eq!(
        attempt(
            &app,
            "127.0.0.1",
            Some("203.0.113.77, 198.51.100.1"),
            "knitter@example.test",
            "wrong-password-1"
        )
        .await,
        StatusCode::TOO_MANY_REQUESTS
    );
}

#[tokio::test]
async fn without_trusted_proxies_the_forwarded_header_is_ignored() {
    let app = app("").await;
    for _ in 0..5 {
        assert_eq!(
            attempt(
                &app,
                "127.0.0.1",
                Some("198.51.100.1"),
                "knitter@example.test",
                "wrong-password-1"
            )
            .await,
            StatusCode::UNAUTHORIZED
        );
    }
    // A different forwarded address does not give a fresh budget.
    assert_eq!(
        attempt(
            &app,
            "127.0.0.1",
            Some("198.51.100.2"),
            "knitter@example.test",
            "wrong-password-1"
        )
        .await,
        StatusCode::TOO_MANY_REQUESTS
    );
}

#[tokio::test]
async fn an_untrusted_peer_cannot_choose_its_address() {
    let app = app("loopback").await;
    for _ in 0..5 {
        assert_eq!(
            attempt(
                &app,
                "203.0.113.9",
                Some("198.51.100.1"),
                "knitter@example.test",
                "wrong-password-1"
            )
            .await,
            StatusCode::UNAUTHORIZED
        );
    }
    assert_eq!(
        attempt(
            &app,
            "203.0.113.9",
            Some("198.51.100.2"),
            "knitter@example.test",
            "wrong-password-1"
        )
        .await,
        StatusCode::TOO_MANY_REQUESTS
    );
}

#[tokio::test]
async fn strangers_cannot_lock_an_account_out_for_everyone() {
    let app = app("loopback").await;
    // Five different clients each fail a few times against the same account ...
    for client in 1..=5 {
        for _ in 0..3 {
            assert_eq!(
                attempt(
                    &app,
                    "127.0.0.1",
                    Some(&format!("198.51.100.{client}")),
                    "knitter@example.test",
                    "wrong-password-1"
                )
                .await,
                StatusCode::UNAUTHORIZED
            );
        }
    }
    // ... the owner, from yet another address, still gets in (the per-account cap is higher).
    assert_eq!(
        attempt(
            &app,
            "127.0.0.1",
            Some("192.0.2.50"),
            "knitter@example.test",
            "a-long-test-password"
        )
        .await,
        StatusCode::OK
    );
}
