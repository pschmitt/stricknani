//! The MCP tools: their schemas and how each maps to API v2 routes.

use axum::http::Method;
use serde_json::{Map, Value, json};

use super::{Api, ToolError};

/// Fields of `PUT /projects/{id}`. A PUT replaces them all, so an update sends
/// the current value of each field the caller left out.
const PROJECT_FIELDS: &[&str] = &[
    "name",
    "category",
    "needles",
    "stitch_sample",
    "description",
    "notes",
    "washing_instructions",
    "washing_symbols",
    "other_materials",
    "tags",
    "link",
    "is_ai_enhanced",
    "status",
    "yarn_ids",
    "steps",
];

/// Fields of `PUT /yarns/{id}`, see [`PROJECT_FIELDS`].
const YARN_FIELDS: &[&str] = &[
    "name",
    "description",
    "brand",
    "colorway",
    "dye_lot",
    "fiber_content",
    "weight_category",
    "recommended_needles",
    "weight_grams",
    "length_meters",
    "notes",
    "washing_instructions",
    "washing_symbols",
    "link",
    "is_ai_enhanced",
];

pub(super) struct Tool {
    pub(super) name: &'static str,
    title: &'static str,
    description: &'static str,
    effect: Effect,
    properties: Value,
    required: &'static [&'static str],
}

#[derive(Clone, Copy)]
enum Effect {
    Read,
    /// Adds something new; repeating it adds another one.
    Create,
    /// Changes or removes existing data; repeating it changes nothing more.
    Change,
    /// Sets or brings back something without losing data.
    Set,
}

impl Tool {
    fn definition(&self) -> Value {
        let (read_only, destructive, idempotent) = match self.effect {
            Effect::Read => (true, false, true),
            Effect::Create => (false, false, false),
            Effect::Change => (false, true, true),
            Effect::Set => (false, false, true),
        };
        json!({
            "name": self.name,
            "title": self.title,
            "description": self.description,
            "inputSchema": {
                "type": "object",
                "properties": self.properties,
                "required": self.required,
                "additionalProperties": false,
            },
            "annotations": {
                "title": self.title,
                "readOnlyHint": read_only,
                "destructiveHint": destructive,
                "idempotentHint": idempotent,
                "openWorldHint": false,
            },
        })
    }
}

pub(super) fn definitions() -> Vec<Value> {
    all().iter().map(Tool::definition).collect()
}

pub(super) fn find(name: &str) -> Option<Tool> {
    all().into_iter().find(|tool| tool.name == name)
}

fn text(description: &str) -> Value {
    json!({"type": ["string", "null"], "description": description})
}

fn id(description: &str) -> Value {
    json!({"type": "integer", "minimum": 1, "description": description})
}

fn merged(parts: &[Value]) -> Value {
    let mut all = Map::new();
    for part in parts.iter().filter_map(Value::as_object) {
        all.extend(part.clone());
    }
    Value::Object(all)
}

fn washing() -> Value {
    json!({
        "washing_instructions": text("Washing instructions"),
        "washing_symbols": {
            "type": ["object", "null"],
            "description": "Care symbols; null clears both",
            "properties": {
                "temperature": {"enum": ["hand_wash", "30", "40", "60", null]},
                "drying": {"enum": ["flat", "line", "no_tumble", null]},
            },
            "additionalProperties": false,
        },
    })
}

fn project_fields() -> Value {
    merged(&[
        json!({
            "name": {"type": "string", "minLength": 1, "maxLength": 256},
            "category": text("Category name; a new name creates the category"),
            "needles": text("Needle sizes, for example 4.0 mm"),
            "stitch_sample": text("Gauge swatch, for example 22 stitches x 30 rows = 10 x 10 cm"),
            "description": text("Description, Markdown"),
            "notes": text("Personal notes, Markdown"),
            "other_materials": text("Other materials such as buttons, Markdown"),
            "tags": {"type": "array", "items": {"type": "string"}, "description": "All tags of the project"},
            "link": text("Source link of the pattern"),
            "status": {"type": "string", "enum": ["in_progress", "done"]},
            "yarn_ids": {
                "type": "array",
                "items": {"type": "integer"},
                "description": "All yarns linked to the project",
            },
            "steps": {
                "type": "array",
                "description": "All instruction steps in order. On an update, pass the id of each \
        step you keep: steps you leave out move to the trash together with their pictures.",
                "items": {
                    "type": "object",
                    "properties": {
                        "id": {"type": "integer", "description": "Id of an existing step"},
                        "title": {"type": "string", "minLength": 1, "maxLength": 256},
                        "description": text("Instructions, Markdown"),
                    },
                    "required": ["title"],
                    "additionalProperties": false,
                },
            },
        }),
        washing(),
    ])
}

fn yarn_fields() -> Value {
    merged(&[
        json!({
            "name": {"type": "string", "minLength": 1, "maxLength": 256},
            "description": text("Description, Markdown"),
            "brand": text("Brand"),
            "colorway": text("Colorway"),
            "dye_lot": text("Dye lot"),
            "fiber_content": text("Fiber content, for example 100% merino"),
            "weight_category": text("Yarn weight, for example DK or Worsted"),
            "recommended_needles": text("Recommended needles, for example 3.5-4 mm"),
            "weight_grams": {"type": ["integer", "null"], "description": "Grams per skein"},
            "length_meters": {"type": ["integer", "null"], "description": "Meters per skein"},
            "notes": text("Personal notes, Markdown"),
            "link": text("Product link"),
        }),
        washing(),
    ])
}

fn image_urls() -> Value {
    json!({"image_urls": {
        "type": "array",
        "items": {"type": "string"},
        "description": "Public picture links to download as photos (needs link imports on the server)",
    }})
}

fn expected() -> Value {
    json!({"expected_updated_at": {
        "type": "string",
        "description": "updated_at of the version you read; the update fails if it changed since",
    }})
}

fn list_filters() -> Value {
    json!({
        "q": {"type": "string", "description": "Search text"},
        "favorite": {"type": "boolean", "description": "true lists favorites only"},
        "owner": {"type": "string", "description": "me, shared (shared with you) or a user id"},
        "page": {"type": "integer", "minimum": 1},
        "scope": scope(),
    })
}

fn scope() -> Value {
    json!({
        "type": "string",
        "enum": ["mine", "all"],
        "description": "mine (default): your own items and those shared with you. \
    all: everybody's items, administrators only",
    })
}

fn all() -> Vec<Tool> {
    let tool = |name, title, description, effect, properties, required| Tool {
        name,
        title,
        description,
        effect,
        properties,
        required,
    };
    let project_id = || json!({"id": id("Project id")});
    let yarn_id = || json!({"id": id("Yarn id")});
    vec![
        tool(
            "list_projects",
            "List projects",
            "Search and list knitting projects, one page at a time (see meta.has_more).",
            Effect::Read,
            merged(&[
                list_filters(),
                json!({
                    "category": {"type": "string", "description": "Exact category name"},
                    "tag": {"type": "string", "description": "Exact tag"},
                    "status": {"type": "string", "enum": ["in_progress", "done"]},
                }),
            ]),
            &[],
        ),
        tool(
            "get_project",
            "Get a project",
            "One project with its steps, linked yarn ids, pictures and attachments.",
            Effect::Read,
            project_id(),
            &["id"],
        ),
        tool(
            "create_project",
            "Create a project",
            "Create a knitting project.",
            Effect::Create,
            merged(&[project_fields(), image_urls()]),
            &["name"],
        ),
        tool(
            "update_project",
            "Update a project",
            "Change a project. Fields you leave out keep their value, null clears one. \
Lists (tags, yarn_ids, steps) are replaced as a whole.",
            Effect::Change,
            merged(&[project_id(), project_fields(), expected()]),
            &["id"],
        ),
        tool(
            "delete_project",
            "Delete a project",
            "Move a project to the trash. It can be restored until the trash is emptied.",
            Effect::Change,
            project_id(),
            &["id"],
        ),
        tool(
            "list_yarns",
            "List yarns",
            "Search and list yarns, one page at a time (see meta.has_more).",
            Effect::Read,
            list_filters(),
            &[],
        ),
        tool(
            "get_yarn",
            "Get a yarn",
            "One yarn with its photos and the ids of the projects that use it.",
            Effect::Read,
            yarn_id(),
            &["id"],
        ),
        tool(
            "create_yarn",
            "Create a yarn",
            "Add a yarn. Link it to a project with the yarn_ids of update_project.",
            Effect::Create,
            merged(&[yarn_fields(), image_urls()]),
            &["name"],
        ),
        tool(
            "update_yarn",
            "Update a yarn",
            "Change a yarn. Fields you leave out keep their value, null clears one.",
            Effect::Change,
            merged(&[yarn_id(), yarn_fields(), expected()]),
            &["id"],
        ),
        tool(
            "delete_yarn",
            "Delete a yarn",
            "Move a yarn to the trash. It can be restored until the trash is emptied.",
            Effect::Change,
            yarn_id(),
            &["id"],
        ),
        tool(
            "set_favorite",
            "Set favorite",
            "Mark a project or yarn as a favorite, or remove the mark.",
            Effect::Set,
            json!({
                "kind": {"type": "string", "enum": ["project", "yarn"]},
                "id": id("Project or yarn id"),
                "favorite": {"type": "boolean"},
            }),
            &["kind", "id", "favorite"],
        ),
        tool(
            "list_categories",
            "List categories",
            "The project categories.",
            Effect::Read,
            json!({}),
            &[],
        ),
        tool(
            "list_project_tags",
            "List project tags",
            "The tags in use, with how many projects carry each.",
            Effect::Read,
            json!({"scope": scope()}),
            &[],
        ),
        tool(
            "list_trash",
            "List the trash",
            "Deleted items that can still be restored.",
            Effect::Read,
            json!({"scope": scope()}),
            &[],
        ),
        tool(
            "restore_from_trash",
            "Restore from the trash",
            "Bring back a deleted project or yarn.",
            Effect::Set,
            json!({
                "kind": {"type": "string", "enum": ["project", "yarn"]},
                "id": id("Project or yarn id"),
            }),
            &["kind", "id"],
        ),
        tool(
            "calculate_gauge",
            "Calculate gauge",
            "Convert a pattern's cast-on stitches and rows to your own gauge.",
            Effect::Read,
            json!({
                "pattern_gauge_stitches": id("Stitches in the pattern's swatch"),
                "pattern_gauge_rows": id("Rows in the pattern's swatch"),
                "user_gauge_stitches": id("Stitches in your swatch"),
                "user_gauge_rows": id("Rows in your swatch"),
                "pattern_cast_on_stitches": id("Stitches the pattern casts on"),
                "pattern_row_count": id("Rows the pattern knits"),
                "pattern_swatch_width_cm": {"type": "number", "description": "Default 10"},
                "pattern_swatch_height_cm": {"type": "number", "description": "Default 10"},
                "user_swatch_width_cm": {"type": "number", "description": "Default 10"},
                "user_swatch_height_cm": {"type": "number", "description": "Default 10"},
            }),
            &[
                "pattern_gauge_stitches",
                "pattern_gauge_rows",
                "user_gauge_stitches",
                "user_gauge_rows",
                "pattern_cast_on_stitches",
            ],
        ),
    ]
}

/// Refuse unknown and missing arguments. The API ignores unknown fields, so a
/// misspelled one would otherwise be lost while the call reports success.
pub(super) fn check_arguments(tool: &Tool, arguments: &Map<String, Value>) -> Result<(), String> {
    if let Some(name) = tool
        .required
        .iter()
        .find(|name| arguments.get(**name).is_none_or(Value::is_null))
    {
        return Err(format!("{name} is required"));
    }
    known_fields(&tool.properties, arguments, "")?;
    if let Some(steps) = arguments.get("steps") {
        let steps = steps.as_array().ok_or("steps must be an array")?;
        for step in steps {
            let step = step.as_object().ok_or("Each step must be an object")?;
            known_fields(
                &tool.properties["steps"]["items"]["properties"],
                step,
                "steps.",
            )?;
        }
    }
    if let Some(symbols) = arguments.get("washing_symbols").and_then(Value::as_object) {
        known_fields(
            &tool.properties["washing_symbols"]["properties"],
            symbols,
            "washing_symbols.",
        )?;
    }
    Ok(())
}

fn known_fields(
    properties: &Value,
    arguments: &Map<String, Value>,
    prefix: &str,
) -> Result<(), String> {
    match arguments
        .keys()
        .find(|name| properties.get(name.as_str()).is_none())
    {
        Some(name) => Err(format!(
            "Unknown argument: {prefix}{}",
            super::preview(name)
        )),
        None => Ok(()),
    }
}

pub(super) async fn run(
    api: &Api<'_>,
    name: &str,
    arguments: &Map<String, Value>,
) -> Result<Value, ToolError> {
    match name {
        "list_projects" => list(api, "/projects", arguments).await,
        "list_yarns" => list(api, "/yarns", arguments).await,
        "list_project_tags" => list(api, "/projects/tags", arguments).await,
        "list_trash" => list(api, "/trash", arguments).await,
        "list_categories" => api.send(Method::GET, "/categories", None).await,
        "get_project" => get(api, "projects", item_id(arguments)?).await,
        "get_yarn" => get(api, "yarns", item_id(arguments)?).await,
        "create_project" => create(api, "projects", arguments).await,
        "create_yarn" => create(api, "yarns", arguments).await,
        "update_project" => update(api, "projects", PROJECT_FIELDS, arguments).await,
        "update_yarn" => update(api, "yarns", YARN_FIELDS, arguments).await,
        "delete_project" => delete(api, "projects", item_id(arguments)?).await,
        "delete_yarn" => delete(api, "yarns", item_id(arguments)?).await,
        "set_favorite" => {
            let (kind, id) = (item_kind(arguments)?, item_id(arguments)?);
            let method = match arguments["favorite"].as_bool() {
                Some(true) => Method::PUT,
                Some(false) => Method::DELETE,
                None => return Err(ToolError::message("favorite must be true or false")),
            };
            let item = api
                .send(method, &format!("/{kind}/{id}/favorite"), None)
                .await?;
            Ok(with_url(api, kind, item))
        }
        "restore_from_trash" => {
            let (kind, id) = (item_kind(arguments)?, item_id(arguments)?);
            api.send(Method::POST, &format!("/trash/{kind}/{id}/restore"), None)
                .await?;
            get(api, kind, id).await
        }
        "calculate_gauge" => {
            let body = Value::Object(arguments.clone());
            api.send(Method::POST, "/tools/gauge", Some(body)).await
        }
        _ => Err(ToolError::message("Unknown tool")),
    }
}

fn item_id(arguments: &Map<String, Value>) -> Result<i64, ToolError> {
    arguments
        .get("id")
        .and_then(Value::as_i64)
        .filter(|id| *id > 0)
        .ok_or_else(|| ToolError::message("id must be a positive integer"))
}

/// The plural path segment of a `kind` argument.
fn item_kind(arguments: &Map<String, Value>) -> Result<&'static str, ToolError> {
    match arguments.get("kind").and_then(Value::as_str) {
        Some("project") => Ok("projects"),
        Some("yarn") => Ok("yarns"),
        _ => Err(ToolError::message("kind must be project or yarn")),
    }
}

async fn list(
    api: &Api<'_>,
    path: &str,
    arguments: &Map<String, Value>,
) -> Result<Value, ToolError> {
    let path = list_path(path, arguments)?;
    api.send(Method::GET, &path, None).await
}

/// A list route with its filters. Administrators get their own library unless
/// they ask for everybody's: the API's own default for them is `all`.
fn list_path(path: &str, arguments: &Map<String, Value>) -> Result<String, ToolError> {
    let mut query = url::form_urlencoded::Serializer::new(String::new());
    if arguments.get("scope").is_none_or(Value::is_null) {
        query.append_pair("scope", "mine");
    }
    for (name, value) in arguments {
        match value {
            Value::Null => {}
            Value::String(text) => {
                query.append_pair(name, text);
            }
            Value::Bool(_) | Value::Number(_) => {
                query.append_pair(name, &value.to_string());
            }
            _ => return Err(ToolError::message(format!("{name} must be a single value"))),
        }
    }
    Ok(format!("{path}?{}", query.finish()))
}

fn with_url(api: &Api<'_>, kind: &str, mut item: Value) -> Value {
    if let Some(url) = item["data"]["id"]
        .as_i64()
        .and_then(|id| api.page_url(kind, id))
    {
        item["data"]["url"] = url.into();
    }
    item
}

async fn get(api: &Api<'_>, kind: &str, id: i64) -> Result<Value, ToolError> {
    let item = api
        .send(Method::GET, &format!("/{kind}/{id}"), None)
        .await?;
    Ok(with_url(api, kind, item))
}

async fn create(
    api: &Api<'_>,
    kind: &str,
    arguments: &Map<String, Value>,
) -> Result<Value, ToolError> {
    // Null means "nothing" here, which the API spells as an absent field.
    let mut body = arguments.clone();
    body.retain(|_, value| !value.is_null());
    number_steps(&mut body);
    let item = api
        .send(Method::POST, &format!("/{kind}"), Some(Value::Object(body)))
        .await?;
    Ok(with_url(api, kind, item))
}

/// Change only the given fields: read the item, overlay them and write it back.
/// The write carries the version that was read, so a change made in between
/// is reported as a conflict instead of being overwritten.
async fn update(
    api: &Api<'_>,
    kind: &str,
    fields: &[&str],
    arguments: &Map<String, Value>,
) -> Result<Value, ToolError> {
    let path = format!("/{kind}/{}", item_id(arguments)?);
    let current = api.send(Method::GET, &path, None).await?;
    let mut body = Map::new();
    for field in fields {
        let value = match (*field, arguments.get(*field)) {
            // Null keeps these two in the API; here it clears, as for any other field.
            ("washing_instructions", Some(Value::Null)) => json!(""),
            ("washing_symbols", Some(Value::Null)) => json!({"temperature": null, "drying": null}),
            ("name" | "status" | "tags" | "yarn_ids" | "steps", Some(Value::Null)) => {
                return Err(ToolError::message(format!("{field} cannot be null")));
            }
            (_, Some(value)) => value.clone(),
            (_, None) => current["data"][*field].clone(),
        };
        body.insert((*field).to_owned(), value);
    }
    let version = arguments
        .get("expected_updated_at")
        .filter(|value| !value.is_null())
        .unwrap_or(&current["data"]["updated_at"]);
    body.insert("expected_updated_at".into(), version.clone());
    number_steps(&mut body);
    let item = api
        .send(Method::PUT, &path, Some(Value::Object(body)))
        .await?;
    Ok(with_url(api, kind, item))
}

/// Steps are ordered by their position in the list.
fn number_steps(body: &mut Map<String, Value>) {
    if let Some(steps) = body.get_mut("steps").and_then(Value::as_array_mut) {
        for (step, number) in steps.iter_mut().zip(1_i64..) {
            if let Some(step) = step.as_object_mut() {
                step.insert("step_number".into(), number.into());
            }
        }
    }
}

async fn delete(api: &Api<'_>, kind: &str, id: i64) -> Result<Value, ToolError> {
    api.send(Method::DELETE, &format!("/{kind}/{id}"), None)
        .await?;
    Ok(json!({"data": {"id": id, "trashed": true}}))
}
