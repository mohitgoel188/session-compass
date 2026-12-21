---
name: session-compass
description: Find every Claude Code session that worked on a Jira-style ticket (ABC-123) and pick one to resume; project prefixes and color meanings come from the Session Compass IDE plugin's settings when it is installed. The ticket → session map is derived automatically from session transcripts (git branch, worktree dir, session title, prompts that mention the key), cached, and topped up by manual tags. Use when the user invokes it with a ticket key ("/session-compass ABC-1234"), asks "which session was I working on X in", "show sessions for <ticket>", "resume my <ticket> session", "where did I do <ticket>", or wants to tag the current session with a ticket ("tag this session as ABC-1234"), or to list which tickets have sessions.
---

# session-compass

Resolve a ticket key to the Claude Code sessions that touched it, let the user choose one,
and hand back the exact resume command. Nothing has to be maintained by hand. The map
is rebuilt from `~/.claude/projects/*/*.jsonl` on every call, and only changed
transcripts are re-parsed.

Script: `scripts/sessions.py` in this skill's directory (stdlib Python 3). Run it
with `python3 <skill-dir>/scripts/sessions.py`, where `<skill-dir>` is the
directory this SKILL.md was loaded from.

## Arguments

| Invocation | Action |
|---|---|
| `KEY` (e.g. `ABC-1234`, case-insensitive) | find + select flow below |
| `KEY --all` | also include sessions where only Claude's replies mention the key |
| `KEY --headless` | also include `claude -p` / Agent SDK runs (`entrypoint: sdk-*`), excluded by default |
| `tag KEY` / `untag KEY` | tag/untag **this** session (uses `$CLAUDE_CODE_SESSION_ID`) |
| `list` | tickets with sessions in the last 30 days (`--days N`) |
| nothing | run `list`, then ask which ticket |

## Find + select flow

1. Run `find KEY --json` (add `--all` if asked). The current session is excluded
   automatically.
2. **No rows**: say so. Offer `find KEY --all`, and offer to `tag KEY` this
   session if it is the one for that ticket.
3. **Rows**: each row has `tier`, `title`, `last_ts`, `cwd`, `branches`, `prompts`,
   `first_prompt`, `evidence`, `cwd_exists`, and `resume`. Show a compact numbered
   list, grouped by tier:
   - **Tier 1 (worked on it)**: matched on a tag, the session title, the worktree dir,
     a prompt that mentions the key, or a switch to the ticket's branch during the
     session.
   - **Tier 2 (may be unrelated)**: the session only *started* while the ticket's branch
     was checked out. These are often unrelated work in the main checkout.
   - **Tier 3**: shown only with `--all`.
   Per row, show: number, local date/time, title, repo dir @ branches, prompt count,
   evidence, and the first prompt truncated to about 80 chars. Flag `cwd_exists: false`.
4. Ask which one with `AskUserQuestion`. Use one option per session for the 4 most
   relevant rows (tier 1 first, newest first). The label is the title plus a short
   date, and the description is evidence plus the first prompt. With more than 4 rows,
   tell the user they can type a number from the list under "Other". With exactly
   one tier-1 row, still ask; never pick for the user.
5. On selection:
   - Print the `resume` command (`cd <cwd> && claude --resume <id>`) in a code block.
   - Copy it to the clipboard when `pbcopy` (macOS) or `wl-copy`/`xclip` exists, and
     say that it was copied.
   - Explain the handoff in one line: a running session cannot switch itself to
     another, so the user exits this session (or opens a new terminal tab) and pastes
     the command. Other ways in: `claude --resume` with no id opens the picker, `/resume`
     inside Claude Code searches by title, and IDE session panels list sessions by the
     title shown.
   - If `cwd_exists` is false (a removed worktree), warn that `--resume` must run from
     that exact directory. To continue, recreate the worktree at the same path, or
     resume from another dir with `claude --resume <id>` and accept that the repo
     context differs.
6. If the user then says the chosen session is the right one but it only matched on
   tier 2, offer `tag KEY --session <id>`. Tagged sessions always rank in tier 1.

## Making matches reliable

Suggest these when results are noisy or empty. They are not required:
- Name sessions after the ticket with `/rename ABC-1234 short-subject`. A title match is
  tier 1, and the name also shows in every session picker.
- Branch or worktree per ticket (`ABC-1234-...`). Switching to it inside the session is
  tier 1.
- `tag KEY` for sessions that never mention the key.

## State

`$SESSION_COMPASS_HOME` (default `~/.claude/session-compass/`, shared with the Session Compass IDE
plugin; files still in the pre-1.0 `~/.claude/jira-sessions/` are read until the new folder has them):
- `index.json` is the parse cache and is safe to delete. Bump `INDEX_VERSION` in the
  script whenever parsing changes.
- `tags.json` holds manual tags, `{"KEY": [session ids]}`.
- `config.json` may also hold `"colors": {"purple": "PR review", ...}`, the meaning of each
  `/color`. `find` shows it per session, and the IDE plugin shows it as a legend.
- `config.json` is optional, `{"projects": ["ABC"]}`, and limits `list` to those
  project prefixes. Branch names like `qa-ship-1234` otherwise show up as `SHIP-1234`.
  When `list` is noisy and no config exists, offer to write it with the prefixes the
  user names.

## Matching rules (in the script)

- Keys match `[A-Z]{2}[A-Z0-9]{0,8}-\d+`, case-sensitive in text and upper-cased only
  for branch names. Prefixes like UTF/SHA/ISO/RFC/CVE/PR are ignored.
- `<system-reminder>` blocks, meta/injected user messages, tool results, and sidechain
  (subagent) lines are not counted. The git-status reminder lists recent commits and
  would tie every session to unrelated tickets.
- A session's title is its `/rename` custom title when set, otherwise the AI title.
