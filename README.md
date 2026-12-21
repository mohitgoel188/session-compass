# <picture><source media="(prefers-color-scheme: dark)" srcset="src/main/resources/META-INF/pluginIcon_dark.svg"><img src="src/main/resources/META-INF/pluginIcon.svg" width="36" height="36" alt=""></picture> Session Compass

Find any **Claude Code** or **Codex** AI agent session by ticket, title, repository, branch,
prompt or the file it edited, and reopen it in **JetBrains Air** or the IDE terminal.

<!-- Plugin description -->
Session Compass finds your **Claude Code** and **Codex CLI** AI agent sessions by **Jira ticket**,
title, repository, branch, prompt or the file they edited, and reopens them in **JetBrains Air**
or the IDE terminal (`claude --resume`, `codex resume`).

- **Sessions linked to tickets automatically**: Jira, Linear, YouTrack, GitHub and GitLab
  issues, or your own pattern. Keys are read from prompts, session titles, worktree folders and
  branch names. Nothing to tag by hand.
- **Which agent sessions edited this file?** Right-click a file to list the coding agent
  sessions that changed it.
- **Agent Sessions tool window**: every ticket with its sessions and token usage, plus a details
  pane with recent prompts and the files each session edited.
- **Search Everywhere tab** and a **status bar** count for the current ticket, taken from Tasks
  &amp; Contexts or the branch name.
- **Session colors with a legend**: say what each Claude Code `/color` means, filter by it,
  recolor, rename or archive sessions.
- **JetBrains Air integration**: opens the session thread in Air when it is installed, and
  falls back to the terminal otherwise.
- **Bundled Claude Code skill**: `/session-compass ABC-123` lists the same sessions inside
  Claude Code.

Private by design: transcripts are read on your machine (`~/.claude/projects`,
`~/.codex/sessions`) and nothing is sent over the network.

Not affiliated with Anthropic, OpenAI or JetBrains. Claude is a trademark of Anthropic.
<!-- Plugin description end -->

![Find sessions by ticket](docs/media/find-by-ticket.gif)

| Group by ticket or day | Color legend and "edited this file" |
|---|---|
| ![Group by ticket and day](docs/media/group-by-ticket-and-day.gif) | ![Legend and file sessions](docs/media/legend-and-file-sessions.gif) |

## Install

- **Marketplace**: *Settings → Plugins → Marketplace*, search for **Session Compass**.
- **From disk**: download the zip from [Releases](https://github.com/mohitgoel188/session-compass/releases),
  then *Settings → Plugins → ⚙ → Install Plugin from Disk…*.

Requires IntelliJ-based IDEs 2026.3 or later (PyCharm, IntelliJ IDEA, WebStorm, GoLand…).
JetBrains Air is optional.

## Use

| Where | What |
|---|---|
| *Tools → Find Agent Session…* | Every session, grouped by repository (the open project first), ticket, color or day. Type words in any order. |
| *Tools → Agent Sessions for Current Ticket* | Sessions linked to the active task or the ticket in the branch name. |
| Right-click a file → *Agent Sessions That Edited This File* | Sessions whose agent edited that file. |
| *Agent Sessions* tool window | Tickets → sessions, with token totals and a details pane. |
| Search Everywhere (⇧⇧) → *Sessions* tab | Quick jump by ticket or title. |
| Status bar | `ABC-123 · 3 sessions`; click to list them. |

In a session list: **Enter** opens the session (Air, else the terminal), **⌥Enter** copies the
resume command, right-click to resume in the terminal, open the ticket, set a color, rename or
archive. Clicking a color in the legend shows only those sessions.

## How sessions are linked to tickets

| Tier | Evidence |
|---|---|
| Worked on it | manual tag, session title, worktree folder, a prompt mentioning the key, or switching to the ticket's branch during the session |
| Related | the session only *started* while the ticket's branch was checked out (often unrelated work) |
| Mentioned | only the agent's replies mention the key (skill `--all` only) |

Injected `<system-reminder>` text (for example git status listing recent commits), meta
messages, tool results and subagent messages never count. Headless runs (`claude -p`, Agent
SDK, `codex exec`) are hidden unless enabled in Settings.

## Settings

*Settings → Tools → Session Compass*:

- **Tracker preset**: Jira, Linear, YouTrack, GitHub/GitLab issues, None (plain session browser)
  or Custom. Each fills an editable key pattern, branch pattern and key template; a *Try it*
  box shows what a prompt or branch name yields.
- **Project prefixes** to keep (e.g. `ABC, OPS`) and a **ticket URL** template (`{key}` or
  `{number}`) for *Open Ticket in Browser*.
- **Session colors**: what each `/color` means; shown in the legend and details.
- **List**: default grouping, open project first, archived title prefix, headless runs, status
  bar widget.
- **Transcripts**: Claude Code projects folder, Codex CLI sessions (experimental).

Apply also writes `~/.claude/session-compass/config.json`, so the bundled skill matches.

## Claude Code skill

*Tools → Install Session Compass Skill for Claude Code* copies [`skill/session-compass`](skill/session-compass)
to `~/.claude/skills/session-compass` (or run [`scripts/install-skill.sh`](scripts/install-skill.sh)). Then:

```text
/session-compass ABC-123      sessions for a ticket; pick one to resume
/session-compass tag ABC-123  link the current session to a ticket
/session-compass list         tickets with sessions in the last 30 days
```

The skill's Python script and the plugin's Kotlin indexer are tested against the same
transcript fixtures ([`skill/session-compass/tests/fixtures`](skill/session-compass/tests/fixtures)),
so both link sessions identically.

## JetBrains Air

[`AirBridge.kt`](src/main/kotlin/io/github/mohitgoel188/sessioncompass/open/AirBridge.kt) opens a
session through Air's registered action `AgentThreads.OpenThreadByRef`, by action id and data-key
names only. It never links against Air classes, so Air updates independently and the plugin
works without Air. After asking Air, the plugin checks that a session tab appeared; if not, it
offers to resume in the terminal or copy the command.

## Build

```bash
export JAVA_HOME=/path/to/jdk-25          # e.g. the IDE's bundled JBR
./gradlew check buildPlugin verifyPluginStructure
./gradlew verifyPlugin -PverifyIde=/Applications/PyCharm.app   # Plugin Verifier, local IDE
```

`check` runs the Kotlin tests and the skill's Python tests. The build compiles against the IDE at
`platformLocalPath` (`gradle.properties`) and downloads `platformType`/`platformVersion` when that
path does not exist, as on CI.

### Screenshots and demo video

`scripts/make-media.sh` opens a sandbox IDE on an invented demo project
([`docs/demo/make_demo.py`](docs/demo/make_demo.py)), walks through the main views and writes the
Marketplace screenshots and video to `docs/media/marketplace/` and the README GIFs to `docs/media/`.
The capture code lives in `src/demo` and is only compiled with `-Pdemo`; release builds never
contain it.

### Local auto-update channel

`scripts/install-git-hooks.sh` makes every commit or merge rebuild the plugin into `dist/`
(version `<pluginVersion>.<commit count>`). Add
`file:///<path-to-clone>/dist/updatePlugins.xml` under *Settings → Plugins → ⚙ → Manage Plugin
Repositories* and the IDE offers each build as an update.

## Release

Bump `pluginVersion`, move the *Unreleased* notes in [`CHANGELOG.md`](CHANGELOG.md) under the
version, and publish a GitHub release `vX.Y.Z`. The *Release* workflow signs the plugin,
publishes it to the JetBrains Marketplace and attaches the zip. It needs the repository secrets
`PUBLISH_TOKEN`, `CERTIFICATE_CHAIN`, `PRIVATE_KEY` and `PRIVATE_KEY_PASSWORD`.

## License

[MIT](LICENSE)
