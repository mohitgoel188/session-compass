#!/usr/bin/env bash
# Install (or update) the bundled jira-sessions Claude Code skill into ~/.claude/skills.
# Same result as the IDE action "Tools | Install jira-sessions Claude Skill".
set -euo pipefail

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
src="${repo_root}/skill/jira-sessions/"
dest="${CLAUDE_CONFIG_DIR:-${HOME}/.claude}/skills/jira-sessions/"

mkdir -p "${dest}"
rsync -a --delete --exclude '__pycache__' --exclude '.ruff_cache' "${src}" "${dest}"
echo "installed jira-sessions skill -> ${dest}"
