# session-compass

<!-- Plugin description -->
Session Compass (description pending).
<!-- Plugin description end -->

Find any Claude Code session by **Jira ticket key**, title, repo or branch, and jump
straight to it in JetBrains **Air**. The repo ships two front ends over one engine:

| Piece | What it gives you |
|---|---|
| IDE plugin (add-on to Air) | **Tools → Find Claude Session…**: a filterable list of every session, Enter opens it in Air |
| Claude Code skill `jira-sessions` | `/jira-sessions ABC-123` inside Claude Code: list, choose, resume, tag |

Both run [`skill/jira-sessions/scripts/jira_sessions.py`](skill/jira-sessions/scripts/jira_sessions.py),
which derives the ticket → session map from the transcripts Claude Code already writes
(`~/.claude/projects/*/*.jsonl`). No map has to be maintained by hand.

## How sessions are linked to tickets

| Tier | Evidence |
|---|---|
| 1 · worked on it | manual tag, session title, worktree dir, a prompt mentioning the key, or switching to the ticket's branch mid-session |
| 2 · may be unrelated | the session merely *started* while the ticket's branch was checked out |
| 3 · weak (skill `--all` only) | only Claude's replies mention the key |

Headless runs (`claude -p`, Agent SDK; `entrypoint: sdk-*`) are excluded. Injected
`<system-reminder>` text (e.g. git status listing recent commits) is ignored so it cannot
tie every session to every recent ticket. The parse is cached per transcript by
mtime + size in `~/.claude/jira-sessions/index.json`.

## Install

**Plugin.** Download the zip from Releases (or `./gradlew buildPlugin` →
`build/distributions/`), then *Settings → Plugins → ⚙ → Install Plugin from Disk…*. The
plugin only registers actions, so it loads without an IDE restart.

Optional: bind a key under *Settings → Keymap → Plugins → Session Compass*, or reach it
through Search Everywhere (⇧⇧ → "Find Claude Session").

**Skill.** Either *Tools → Install jira-sessions Claude Skill* in the IDE, or
`scripts/install-skill.sh`. Then in Claude Code: `/jira-sessions ABC-123`.

Optional `~/.claude/jira-sessions/config.json`:

```json
{
  "projects": ["ABC"],
  "colors": {"purple": "PR review", "green": "Feature", "red": "Hotfix"}
}
```

- `projects` limits ticket lists to your Jira project prefixes. Branch names such as
  `qa-ship-123` otherwise show up as `SHIP-123`.
- `colors` names what each `/color` means. The popup's legend shows these names, and the
  skill's `find` prints them.

## The popup

- Sessions are grouped by repo: the open project's repo first (its `.worktrees/*`
  included), then other repos by name. Within a repo, active sessions come before
  archived ones, newest first.
- Each row shows the color dot, ticket keys in the session color, and the title, with the
  worktree, branch and age right-aligned. Hovering shows the color's meaning, the first
  prompt and the session id.
- Search matches every typed word in any order (`9228 pr`).
- The footer legend shows each color's meaning and count; clicking one filters by that
  color. "Show archived" reveals `[archived] ` sessions, which are hidden by default.
- Enter opens the session in Air; ⌥Enter copies `claude --resume`.

Python 3.9+ is required; the plugin probes Homebrew, `/usr/local` and `/usr/bin`. Override
with `AIR_JIRA_SESSIONS_PYTHON`.

## How it opens a session in Air without depending on Air

[`AirBridge.kt`](src/main/kotlin/io/github/mohitgoel188/sessioncompass/AirBridge.kt) is the
only Air-aware file. It invokes Air's registered action `AgentThreads.OpenThreadByRef` by
id and fills its data keys by name:

| Data key | Value |
|---|---|
| `AgentThreads.openThreadByRef.agentId` | `claude` |
| `AgentThreads.openThreadByRef.threadId` | Claude session id |
| `AgentThreads.openThreadByRef.launchTargetId` | `terminal.claude` |
| `AgentThreads.openThreadByRef.projectPath` | the session's cwd |

It never links against Air classes and declares no dependency on the Air plugin, so Air
updates independently. If Air renames any of these, opening a session falls back to
copying `cd <dir> && claude --resume <id>` to the clipboard, with a notification. Values
were taken from Air 263.7307.330's own saved thread state.

## Build

```bash
export JAVA_HOME=/Applications/PyCharm.app/Contents/jbr/Contents/Home   # any JDK 25
./gradlew check buildPlugin verifyPluginStructure
```

`check` runs the Kotlin tests and the skill's Python tests. By default the build compiles
against the local IDE at `platformLocalPath` (see `gradle.properties`) and downloads
`platformType`/`platformVersion` when that path does not exist, as on CI.

## Local auto-update channel

GitHub release assets of a private repo need auth, which the IDE updater does not send,
so the IDE follows a local folder instead:

1. Once per clone: `scripts/install-git-hooks.sh`. After every commit or merge (e.g. `git
   pull`), a background `./gradlew publishLocal -PlocalChannel=true` rebuilds into `dist/`
   (log: `dist/publish.log`). Local builds are versioned `<pluginVersion>.<commit count>`,
   so each commit is newer to the IDE.
2. Once per IDE: *Settings → Plugins → ⚙ → Manage Plugin Repositories → +* and add
   `file:///<path-to-clone>/dist/updatePlugins.xml`. Install "Session Compass" from the
   Marketplace tab (it now lists the local repo too).
3. The IDE offers updates on its periodic check, or immediately via *⚙ → Check for Updates*.
   To skip the prompt, enable *Settings → Appearance & Behavior → System Settings → Updates →
   Update plugins automatically*.

## Release

Push a `vX.Y.Z` tag (after bumping `pluginVersion`). CI builds and attaches the plugin zip
to a GitHub release.
