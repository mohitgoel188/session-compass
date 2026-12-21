# Changelog

## [Unreleased]

## [1.0.1]

### Fixed

- Open sessions in JetBrains Air 263.9005 and later, which opens a session by its Air session id: the id is read from Air's own session registry. Older Air versions keep working.

## [1.0.0]

### Added

- Find Claude Code and Codex CLI (experimental) sessions by ticket, title, repository, branch or prompt; open them in JetBrains Air or resume them in the IDE terminal.
- Ticket presets: Jira, Linear, YouTrack, GitHub/GitLab issues, plain session browser, or a custom pattern, with a live tester.
- Agent Sessions tool window grouped by ticket, with token totals and a details pane (recent prompts, files edited).
- "Agent Sessions That Edited This File" in the editor, editor tab and Project view menus.
- Search Everywhere "Sessions" tab and a status bar count for the current ticket (Tasks & Contexts or branch name).
- Session colors with an editable legend; set color, rename and archive sessions.
- Air integration that confirms a session tab opened, with terminal and copy fallbacks.
- Bundled Claude Code skill `/session-compass`, sharing settings and transcript fixtures with the plugin.
