#!/usr/bin/env bash
# Install (or update) the bundled session-compass Claude Code skill into ~/.claude/skills.
# Same result as the IDE action "Tools | Install Session Compass Skill for Claude Code".
set -euo pipefail

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
src="${repo_root}/skill/session-compass/"
dest="${CLAUDE_CONFIG_DIR:-${HOME}/.claude}/skills/session-compass/"

mkdir -p "${dest}"
rsync -a --delete --exclude '__pycache__' --exclude '.ruff_cache' "${src}" "${dest}"
echo "installed session-compass skill -> ${dest}"
