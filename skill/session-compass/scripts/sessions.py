#!/usr/bin/env python3
"""Map Jira ticket keys to Claude Code sessions, derived from session transcripts.

Every transcript (~/.claude/projects/<encoded-cwd>/<session-id>.jsonl) records the git
branch, cwd, title and prompts of a session. This script indexes the ticket keys found in
those fields (cached per file by mtime+size) so a key can be resolved to the sessions that
worked on it. Manual tags cover sessions that never mention their ticket.

Usage:
  sessions.py find KEY [--all] [--json] [--include-current]
  sessions.py list [--days N] [--json]
  sessions.py sessions [--headless]       # every session + its tickets, JSON (IDE plugin)
  sessions.py tag KEY [--session ID]      # default: current session
  sessions.py untag KEY [--session ID]

Stdlib only. State lives in $SESSION_COMPASS_HOME (default ~/.claude/session-compass), shared
with the Session Compass IDE plugin, which writes config.json from its Settings page:
  index.json  - cache, safe to delete
  tags.json   - {"KEY": ["session-id", ...]} manual tags
  config.json - optional {"projects": ["ABC", ...]} to restrict `list` to these prefixes,
                "colors": {"purple": "PR review", ...} legend for session colors
"""

from __future__ import annotations

import argparse
import json
import os
import re
import shlex
import sys
from datetime import datetime, timedelta, timezone
from pathlib import Path

INDEX_VERSION = 5
CLAUDE_HOME = Path(os.environ.get("CLAUDE_CONFIG_DIR", Path.home() / ".claude"))
PROJECTS_DIR = CLAUDE_HOME / "projects"
STATE_DIR = Path(os.environ.get("SESSION_COMPASS_HOME", CLAUDE_HOME / "session-compass"))
LEGACY_STATE_DIR = CLAUDE_HOME / "jira-sessions"  # pre-1.0 skill name

# Jira project keys start with a letter; requiring two keeps UUID fragments (e.g. "C5FB-4") out.
KEY_RE = re.compile(r"(?<![A-Za-z0-9])([A-Z]{2}[A-Z0-9]{0,8})-(\d{1,6})(?![0-9])")
# Prefixes that look like ticket keys but never are.
NOT_PROJECTS = frozenset(
    {
        "UTF",
        "SHA",
        "ISO",
        "RFC",
        "CVE",
        "TLS",
        "SSL",
        "HTTP",
        "PEP",
        "AES",
        "RSA",
        "MD",
        "GPT",
        "IPV",
        "DDR",
        "USB",
        "COVID",
        "ES",
        "AWS",
        "UTC",
        "GMT",
        "IST",
        "X",
        "PR",
    }
)
REMINDER_RE = re.compile(r"<system-reminder>.*?</system-reminder>", re.DOTALL)
CMD_NAME_RE = re.compile(r"<command-name>(.*?)</command-name>", re.DOTALL)
CMD_ARGS_RE = re.compile(r"<command-args>(.*?)</command-args>", re.DOTALL)
SKIP_LINE_TYPES = ('"type":"api-request', '"type":"file-history', '"type":"attachment"')
SNIPPET_LEN = 140


# --------------------------------------------------------------------------- parsing


def find_keys(text: str) -> list[str]:
    """Ticket keys in text. Case-sensitive: callers upper-case only branch names."""
    return [f"{p}-{n}" for p, n in KEY_RE.findall(text or "") if p not in NOT_PROJECTS]


def _message_text(message: dict, block_type: str = "text") -> str:
    content = message.get("content")
    if isinstance(content, str):
        return content
    if isinstance(content, list):
        return "\n".join(
            b.get("text", "") for b in content if isinstance(b, dict) and b.get("type") == block_type
        )
    return ""


def _clean_prompt(text: str) -> str:
    """Drop injected reminders; render slash commands as `/name args`."""
    name = CMD_NAME_RE.search(text)
    if name:
        args = CMD_ARGS_RE.search(text)
        return f"{name.group(1).strip()} {args.group(1).strip() if args else ''}".strip()
    return REMINDER_RE.sub("", text).strip()


def empty_evidence() -> dict:
    # branch: 0 = never on it, 1 = inherited (session started there), 2 = switched to it
    return {"tag": False, "branch": 0, "cwd": False, "title": False, "prompt": 0, "reply": 0}


def _bump(keys: dict, key: str, field: str, by: int | bool = 1) -> None:
    entry = keys.setdefault(key, empty_evidence())
    entry[field] = True if by is True else entry[field] + by


def parse_session(path: Path) -> dict:
    """Extract session metadata and per-key evidence from one transcript."""
    data = {
        "session_id": path.stem,
        "cwd": None,
        "branches": [],
        "title": None,
        "first_prompt": None,
        "first_ts": None,
        "last_ts": None,
        "prompts": 0,
        "entrypoint": None,
        "color": None,
        "keys": {},
    }
    custom_title = ai_title = None
    branches: dict[str, None] = {}
    keys: dict = {}
    with path.open(encoding="utf-8", errors="replace") as fh:
        for line in fh:
            if any(t in line[:60] for t in SKIP_LINE_TYPES):
                continue
            try:
                rec = json.loads(line)
            except json.JSONDecodeError:
                continue
            kind = rec.get("type")
            if kind == "custom-title":
                custom_title = rec.get("customTitle") or custom_title
                continue
            if kind == "agent-color":
                data["color"] = rec.get("agentColor") or data["color"]
                continue
            if kind == "ai-title":
                ai_title = rec.get("aiTitle") or ai_title
                continue
            if kind not in ("user", "assistant") or rec.get("isSidechain"):
                continue
            ts = rec.get("timestamp")
            if ts:
                data["first_ts"] = data["first_ts"] or ts
                data["last_ts"] = ts
            data["cwd"] = rec.get("cwd") or data["cwd"]
            data["entrypoint"] = data["entrypoint"] or rec.get("entrypoint")
            if rec.get("gitBranch") and rec["gitBranch"] != "HEAD":
                branches[rec["gitBranch"]] = None
            message = rec.get("message") or {}
            if kind == "assistant":
                for key in find_keys(_message_text(message)):
                    _bump(keys, key, "reply")
                continue
            if rec.get("isMeta"):
                continue
            prompt = _clean_prompt(_message_text(message))
            if not prompt:
                continue  # tool results only
            field = "reply" if rec.get("isCompactSummary") else "prompt"
            if field == "prompt":
                data["prompts"] += 1
                data["first_prompt"] = data["first_prompt"] or prompt[:SNIPPET_LEN]
            for key in find_keys(prompt):
                _bump(keys, key, field)

    data["branches"] = list(branches)
    data["title"] = custom_title or ai_title
    for position, branch in enumerate(branches):
        for key in set(find_keys(branch.upper())):
            entry = keys.setdefault(key, empty_evidence())
            entry["branch"] = max(entry["branch"], 1 if position == 0 else 2)
    for key in set(find_keys(data["cwd"] or "")):
        _bump(keys, key, "cwd", True)
    for key in set(find_keys(data["title"] or "")):
        _bump(keys, key, "title", True)
    data["keys"] = keys
    return data


# --------------------------------------------------------------------------- index


def _read_json(path: Path, default):
    try:
        return json.loads(path.read_text())
    except (OSError, json.JSONDecodeError):
        return default


def _write_json(path: Path, payload) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    tmp = path.with_suffix(".tmp")
    tmp.write_text(json.dumps(payload))
    tmp.replace(path)


def load_index() -> dict[str, dict]:
    """Return {session_id: session data}, re-parsing only transcripts that changed."""
    cache_path = STATE_DIR / "index.json"
    cache = _read_json(cache_path, {})
    files = cache.get("files", {}) if cache.get("version") == INDEX_VERSION else {}
    fresh: dict[str, dict] = {}
    changed = False
    for path in PROJECTS_DIR.glob("*/*.jsonl"):
        try:
            st = path.stat()
        except OSError:
            continue
        sig = [st.st_mtime_ns, st.st_size]
        hit = files.get(str(path))
        if hit and hit["sig"] == sig:
            fresh[str(path)] = hit
            continue
        try:
            fresh[str(path)] = {"sig": sig, "data": parse_session(path)}
        except OSError as exc:
            print(f"warning: cannot read {path}: {exc}", file=sys.stderr)
            continue
        changed = True
    if changed or len(fresh) != len(files):
        _write_json(cache_path, {"version": INDEX_VERSION, "files": fresh})
    return {v["data"]["session_id"]: v["data"] for v in fresh.values()}


def _state_file(name: str) -> Path:
    """A state file, read from the pre-1.0 folder until the new one has it."""
    path = STATE_DIR / name
    legacy = LEGACY_STATE_DIR / name
    return legacy if not path.exists() and legacy.exists() else path


def load_tags() -> dict[str, list[str]]:
    return _read_json(_state_file("tags.json"), {})


# --------------------------------------------------------------------------- queries


def evidence(session: dict, key: str, tags: dict) -> dict | None:
    """Evidence linking a session to key, with tier 1 (worked on it), 2 (ran while its
    branch was checked out), 3 (only mentioned in replies); None if unrelated."""
    ev = {**(session["keys"].get(key) or empty_evidence()), "tag": session["session_id"] in tags.get(key, [])}
    if not any(ev.values()):
        return None
    worked = ev["tag"] or ev["cwd"] or ev["title"] or ev["prompt"] or ev["branch"] == 2
    ev["tier"] = 1 if worked else 2 if ev["branch"] else 3
    return ev


def evidence_label(ev: dict) -> str:
    parts = [name for name in ("tag", "cwd", "title") if ev[name]]
    parts += {2: ["switched to branch"], 1: ["started on branch"]}.get(ev["branch"], [])
    parts += [f"{name}x{ev[name]}" for name in ("prompt", "reply") if ev[name]]
    return ", ".join(parts)


def resume_command(session: dict) -> str:
    cmd = f"claude --resume {session['session_id']}"
    return f"cd {shlex.quote(session['cwd'])} && {cmd}" if session.get("cwd") else cmd


def is_headless(session: dict) -> bool:
    """`claude -p` / Agent SDK runs (entrypoint sdk-*): scripted, not sessions to resume."""
    return (session.get("entrypoint") or "").startswith("sdk")


def find(key: str, include_weak: bool, include_current: bool, include_headless: bool = False) -> list[dict]:
    key = key.upper()
    index, tags = load_index(), load_tags()
    current = os.environ.get("CLAUDE_CODE_SESSION_ID")
    rows = []
    for sid, session in index.items():
        if (sid == current and not include_current) or (is_headless(session) and not include_headless):
            continue
        ev = evidence(session, key, tags)
        if ev is None or (ev["tier"] == 3 and not include_weak):
            continue
        rows.append(
            {
                **{k: v for k, v in session.items() if k != "keys"},
                "evidence": evidence_label(ev),
                "tier": ev["tier"],
                "cwd_exists": bool(session.get("cwd")) and Path(session["cwd"]).is_dir(),
                "resume": resume_command(session),
            }
        )
    rows.sort(key=lambda r: r["last_ts"] or "", reverse=True)
    rows.sort(key=lambda r: r["tier"])
    return rows


def list_keys(days: int) -> list[dict]:
    index, tags = load_index(), load_tags()
    projects = set(_read_json(_state_file("config.json"), {}).get("projects") or [])
    since = (datetime.now(timezone.utc) - timedelta(days=days)).isoformat()
    summary: dict[str, dict] = {}
    for session in index.values():
        if (session["last_ts"] or "") < since or is_headless(session):
            continue
        candidate_keys = set(session["keys"]) | {k for k, ids in tags.items() if session["session_id"] in ids}
        for key in candidate_keys:
            if projects and key.split("-")[0] not in projects:
                continue
            ev = evidence(session, key, tags)
            if not ev or ev["tier"] != 1:
                continue
            row = summary.setdefault(key, {"key": key, "sessions": 0, "last_ts": ""})
            row["sessions"] += 1
            row["last_ts"] = max(row["last_ts"], session["last_ts"] or "")
    return sorted(summary.values(), key=lambda r: r["last_ts"], reverse=True)


def all_sessions(include_headless: bool = False) -> list[dict]:
    """Every session, newest first, with linked tickets (tier 1) and related ones (tier 2).

    Feeds the IDE plugin, which filters this list as the user types.
    """
    index, tags = load_index(), load_tags()
    projects = set(_read_json(_state_file("config.json"), {}).get("projects") or [])
    rows = []
    for sid, session in index.items():
        if is_headless(session) and not include_headless:
            continue
        candidate_keys = set(session["keys"]) | {k for k, ids in tags.items() if sid in ids}
        linked: dict[int, list[str]] = {1: [], 2: [], 3: []}
        for key in sorted(candidate_keys):
            ev = evidence(session, key, tags)
            if ev and ev["tier"] in linked and not (projects and key.split("-")[0] not in projects):
                linked[ev["tier"]].append(key)
        rows.append(
            {
                **{k: v for k, v in session.items() if k != "keys"},
                "tickets": linked[1],
                "related": linked[2],
                "mentions": linked[3],
                "cwd_exists": bool(session.get("cwd")) and Path(session["cwd"]).is_dir(),
                "resume": resume_command(session),
            }
        )
    return sorted(rows, key=lambda r: r["last_ts"] or "", reverse=True)


def set_tag(key: str, session_id: str | None, add: bool) -> str:
    session_id = session_id or os.environ.get("CLAUDE_CODE_SESSION_ID")
    if not session_id:
        raise SystemExit("no session id: pass --session or run inside Claude Code")
    key = key.upper()
    tags = load_tags()
    ids = [s for s in tags.get(key, []) if s != session_id] + ([session_id] if add else [])
    updated = {**tags, key: ids} if ids else {k: v for k, v in tags.items() if k != key}
    _write_json(STATE_DIR / "tags.json", updated)
    return f"{'tagged' if add else 'untagged'} {session_id} {'->' if add else 'from'} {key}"


# --------------------------------------------------------------------------- output


def color_label(color: str | None) -> str | None:
    """Meaning of a session's /color from config.json "colors" (falls back to the name)."""
    if not color or color == "default":
        return None
    return (_read_json(_state_file("config.json"), {}).get("colors") or {}).get(color, color)


def _local(ts: str | None) -> str:
    if not ts:
        return "?"
    return datetime.fromisoformat(ts.replace("Z", "+00:00")).astimezone().strftime("%Y-%m-%d %H:%M")


TIER_HEADINGS = {
    1: "Worked on it (tag / title / worktree / prompt / switched to its branch)",
    2: "Ran while its branch was checked out (may be unrelated)",
    3: "Only mentioned in Claude's replies",
}


def print_find(key: str, rows: list[dict]) -> None:
    if not rows:
        print(f"No sessions found for {key.upper()}.")
        return
    print(f"{key.upper()} - {len(rows)} session(s)")
    tier = None
    for i, r in enumerate(rows, 1):
        if r["tier"] != tier:
            tier = r["tier"]
            print(f"\n== {TIER_HEADINGS[tier]}\n")
        where = Path(r["cwd"]).name if r.get("cwd") else "?"
        gone = "" if r["cwd_exists"] else "  [cwd no longer exists]"
        label = color_label(r.get("color"))
        suffix = f"  [{label}]" if label else ""
        print(f"{i:>2}. {_local(r['last_ts'])}  {r['title'] or '(untitled)'}{suffix}")
        print(
            f"    {where} @ {', '.join(r['branches']) or '?'} · {r['prompts']} prompts"
            f" · {r['evidence']}{gone}"
        )
        if r["first_prompt"]:
            print(f"    first: {r['first_prompt']!r}")
        print(f"    {r['resume']}\n")


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    sub = parser.add_subparsers(dest="cmd", required=True)
    p_find = sub.add_parser("find")
    p_find.add_argument("key")
    p_find.add_argument("--all", action="store_true", help="include tier 3 (reply-only mentions)")
    p_find.add_argument("--json", action="store_true")
    p_find.add_argument("--include-current", action="store_true")
    p_find.add_argument("--headless", action="store_true", help="include `claude -p` / SDK runs")
    p_list = sub.add_parser("list")
    p_list.add_argument("--days", type=int, default=30)
    p_list.add_argument("--json", action="store_true")
    p_all = sub.add_parser("sessions", help="all sessions with their tickets, as JSON")
    p_all.add_argument("--headless", action="store_true")
    for name in ("tag", "untag"):
        p = sub.add_parser(name)
        p.add_argument("key")
        p.add_argument("--session")
    args = parser.parse_args(argv)

    if args.cmd in ("find", "tag", "untag"):
        if not find_keys(args.key.upper()):
            parser.error(f"not a ticket key: {args.key!r}")
        args.key = args.key.upper()
    if args.cmd == "find":
        rows = find(args.key, args.all, args.include_current, args.headless)
        print(json.dumps(rows, indent=1)) if args.json else print_find(args.key, rows)
    elif args.cmd == "list":
        rows = list_keys(args.days)
        if args.json:
            print(json.dumps(rows, indent=1))
        for r in [] if args.json else rows:
            print(f"{r['key']:<12} {r['sessions']:>3} session(s)  last {_local(r['last_ts'])}")
    elif args.cmd == "sessions":
        print(json.dumps(all_sessions(args.headless)))
    else:
        print(set_tag(args.key, args.session, add=args.cmd == "tag"))
    return 0


if __name__ == "__main__":
    sys.exit(main())
