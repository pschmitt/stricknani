//! The consent page of `/app/connect`: may an AI assistant use this library?
//!
//! Browser sessions only. A token must not be able to approve further access,
//! and the path below `/account` keeps an impersonating administrator out.

use axum::{
    Json, Router,
    extract::{Query, State, rejection::JsonRejection, rejection::QueryRejection},
    http::{HeaderMap, StatusCode},
    response::{IntoResponse, Response},
    routing::get,
};
use serde::Deserialize;
use serde_json::json;

use crate::mcp::oauth::{Authorization, AuthorizationRequest, AuthorizeError};

use super::{
    ApiV2State, Envelope,
    access::{browser_user, mutation_user, rate_limited},
    api_error,
};

/// Each look at a request may fetch the client's metadata document.
const REQUEST_LIMIT: usize = 30;

pub(super) fn router() -> Router<ApiV2State> {
    Router::new().route("/account/mcp-authorization", get(show).post(answer))
}

#[derive(Deserialize)]
struct Answer {
    request: AuthorizationRequest,
    approve: bool,
}

fn authorize_error(error: AuthorizeError) -> Response {
    let (code, message) = match error {
        AuthorizeError::Request => (
            "invalid_authorization_request",
            "The sign-in request is incomplete or not supported",
        ),
        AuthorizeError::Client => ("unknown_client", "The app could not be identified"),
        AuthorizeError::Redirect => (
            "invalid_redirect_uri",
            "The app asked to return to an address it never registered",
        ),
        AuthorizeError::Internal => {
            return api_error(
                StatusCode::INTERNAL_SERVER_ERROR,
                "internal_error",
                "Request failed",
            );
        }
    };
    api_error(StatusCode::BAD_REQUEST, code, message)
}

fn invalid_request() -> Response {
    authorize_error(AuthorizeError::Request)
}

async fn check(
    state: &ApiV2State,
    headers: &HeaderMap,
    user_id: i64,
    request: AuthorizationRequest,
) -> Result<Authorization, Box<Response>> {
    if state
        .app
        .auth_limiter
        .reserve_with_limits(&[(format!("mcp-consent:{user_id}"), REQUEST_LIMIT)])
        .is_none()
    {
        return Err(Box::new(rate_limited(60, "Too many sign-in requests")));
    }
    Authorization::check(request, headers, state.app.secure_cookies)
        .await
        .map_err(|error| Box::new(authorize_error(error)))
}

fn disabled(state: &ApiV2State) -> Option<Response> {
    (!state.app.mcp_enabled).then(|| api_error(StatusCode::NOT_FOUND, "not_found", "Not found"))
}

async fn show(
    State(state): State<ApiV2State>,
    headers: HeaderMap,
    request: Result<Query<AuthorizationRequest>, QueryRejection>,
) -> Response {
    if let Some(response) = disabled(&state) {
        return response;
    }
    let user_id = match browser_user(&state.app, &headers).await {
        Ok(user_id) => user_id,
        Err(error) => return *error,
    };
    let Ok(Query(request)) = request else {
        return invalid_request();
    };
    match check(&state, &headers, user_id, request).await {
        Ok(authorization) => Json(Envelope {
            data: authorization.info(),
        })
        .into_response(),
        Err(error) => *error,
    }
}

async fn answer(
    State(state): State<ApiV2State>,
    headers: HeaderMap,
    request: Result<Json<Answer>, JsonRejection>,
) -> Response {
    if let Some(response) = disabled(&state) {
        return response;
    }
    let user_id = match mutation_user(&state.app, &headers).await {
        Ok(user_id) => user_id,
        Err(error) => return *error,
    };
    let Ok(Json(answer)) = request else {
        return invalid_request();
    };
    let authorization = match check(&state, &headers, user_id, answer.request).await {
        Ok(authorization) => authorization,
        Err(error) => return *error,
    };
    let redirect_to = if answer.approve {
        match authorization.approve(&state.app.pool, user_id).await {
            Ok(redirect_to) => redirect_to,
            Err(error) => return authorize_error(error),
        }
    } else {
        authorization.refuse()
    };
    Json(Envelope {
        data: json!({ "redirect_to": redirect_to }),
    })
    .into_response()
}
