# MCP server

Stricknani can serve the [Model Context Protocol](https://modelcontextprotocol.io),
so an AI assistant such as Claude Code can look up, add and change your projects
and yarns. The endpoint is `/mcp` on the normal server address.

## Turn it on

It is off by default. Set `MCP_ENABLED=true`, or on NixOS:

```nix
services.stricknani.mcp.enable = true;
```

## Connect an assistant

1. Create an API token in the app under **Account**.
2. Put it in an environment variable and add the server. For Claude Code, in
   `.mcp.json`:

   ```json
   {
     "mcpServers": {
       "stricknani": {
         "type": "http",
         "url": "https://knit.example.com/mcp",
         "headers": { "Authorization": "Bearer ${STRICKNANI_TOKEN}" }
       }
     }
   }
   ```

Any client that speaks Streamable HTTP and can send a fixed `Authorization`
header works. Clients that only support OAuth sign-in, such as custom connectors
on claude.ai, do not work yet.

## Tools

| Area | Tools |
| --- | --- |
| Projects | `list_projects`, `get_project`, `create_project`, `update_project`, `delete_project` |
| Yarns | `list_yarns`, `get_yarn`, `create_yarn`, `update_yarn`, `delete_yarn` |
| Both | `set_favorite`, `list_trash`, `restore_from_trash` |
| Lookup | `list_categories`, `list_project_tags`, `calculate_gauge` |

- An update changes only the fields it is given; `null` clears a field. Tags,
  linked yarns and steps are replaced as a whole.
- An update fails with `conflict` when the item changed in the meantime. Pass
  `expected_updated_at` to check against the version the assistant read earlier.
- Deleting moves an item to the trash. Nothing can be deleted for good.
- Administrators see their own library; `scope: "all"` lists everybody's.
- Photos can be added by link while creating an item (needs
  `EXTERNAL_IMPORTS_ENABLED`). Uploading files, sharing, account and
  administration functions are not available.

## Security

- Only API tokens are accepted, never a browser session. A token has the full
  rights of its account, here as in the API: give each assistant its own token
  and revoke it under **Account** when it is no longer needed.
- Each tool runs the matching API v2 route with the caller's token
  (`src/mcp.rs`, `src/mcp/tools.rs`), so sharing roles, quotas, validation and
  the audit log are the same as in the apps.
- An account can send 600 requests in five minutes.

## Protocol

The endpoint is stateless and answers with plain JSON: no sessions and no event
streams. It supports revision `2026-07-28` and, for clients that start with
`initialize`, `2025-11-25` and `2025-06-18`.

When you add or rename a project or yarn field, update the field lists and
schemas in `src/mcp/tools.rs` too. An update writes the whole item back, so a
field missing there is cleared by every `update_project` or `update_yarn` call.
