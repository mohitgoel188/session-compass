#!/usr/bin/env bash
# Link the repo's hooks into .git/hooks (keeps any other hooks, e.g. a pre-push guard).
set -euo pipefail
repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
for hook in post-commit post-merge; do
  ln -sf "../../.githooks/${hook}" "${repo_root}/.git/hooks/${hook}"
  echo "linked .git/hooks/${hook}"
done
