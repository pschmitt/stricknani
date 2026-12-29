# TODO

Execution-oriented backlog for Stricknani.

## Status Legend

- `todo`: not started
- `wip`: in progress
- `blocked`: waiting on a dependency/decision
- `done`: completed and merged

## Priority Rubric

- `P0`: bug or production risk, do first
- `P1`: high product impact
- `P2`: medium impact / tech debt
- `P3`: quality-of-life or cleanup

## Rules

- If a task is actively being worked on, mark it `wip` immediately.
- When marking `wip`, add agent identifier: `(PID: <pid>, AGENT: <name>)`
  - Example: `T3 | P2 | wip (PID: 12345, AGENT: explorer) | ux | ...`
- Keep only actionable, implementation-ready tasks here.
- Unknown changes may indicate another agent is running; check PID before proceeding.

## Now

| ID | Priority | Status | Area | Category | Summary |
| -- | -------- | ------ | ---- | -------- | ------- |

## Next

| ID | Priority | Status | Area | Category | Summary |
| -- | -------- | ------ | ---- | -------- | ------- |

## Done

| ID | Priority | Status | Area | Category | Summary |
| -- | -------- | ------ | ---- | -------- | ------- |

## Task Details

### T99: Overhaul the web UI look and feel further

- **Area**: web/ux
- **Priority**: P3
- **Status**: todo
- **Category**: refactor
- **Description**:
  - User flagged that the web UI should get another visual pass beyond the T88 Material 3 migration.
  - No concrete specifics given yet beyond the two items split out as T100 and T101 — this ticket
    is a placeholder for whatever else the user wants once they scope it further (e.g. spacing
    rhythm, color/elevation tuning, typography).
  - Blocked on user input before implementation starts.

## T-122: Register tagged versions with Sentry

- **Priority**: P3
- **Status**: done
- **Category**: ci
- **Scope**: `sentry-release.yaml` registers each tagged version of the Android app
  (`stricknani-android@<version>+<tag>`), so that an issue can be resolved in it before its first
  report arrives. The server is not covered: its name ends in the commit of the deployed build,
  which the tag does not determine.

## T-121: Web Home reports sync through the greeting like Android

- **Priority**: P3
- **Status**: not started
- **Category**: feat
- **Scope**: Android Home dropped its sync status card: the greeting subtitle shows "Checking for news…" while refreshing and "All caught up!" for about 3 seconds afterwards, the mascot plays a busy loop and a happy or sad reaction, and only a failed refresh adds an error card with Retry. Web Home has no sync card, so mirror the subtitle and mascot states there (parity rule in AGENTS.md).
