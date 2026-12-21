#!/usr/bin/env python3
"""Build the invented demo used for Marketplace screenshots and the demo video.

Writes, under the output folder (default build/demo):
  acme-shop/            a small git repo on branch SHOP-142-checkout-rounding (the opened project)
  acme-api/, acme-web/  two more repos the sessions ran in
  claude/projects/...   Claude Code transcripts for those sessions (fictional prompts and titles)
  state/config.json     Session Compass shared config: project prefixes and color meanings

Timestamps are relative to now, so the lists show "Today" and "Yesterday". Stdlib only.
"""

from __future__ import annotations

import json
import shutil
import subprocess
import sys
import uuid
from datetime import datetime, timedelta, timezone
from pathlib import Path

NOW = datetime.now(timezone.utc).replace(microsecond=0)

FILES = {
    "README.md": "# Acme Shop\n\nCheckout, cart and pricing for the Acme demo store.\n",
    "src/checkout.py": "from decimal import Decimal, ROUND_HALF_UP\n\n\ndef order_total(lines):\n"
    "    total = sum(Decimal(str(l.price)) * l.qty for l in lines)\n"
    "    return total.quantize(Decimal('0.01'), rounding=ROUND_HALF_UP)\n",
    "src/cart.py": "class Cart:\n    def __init__(self):\n        self.lines = []\n\n"
    "    def add(self, item, qty=1):\n        self.lines.append((item, qty))\n",
    "src/pricing.py": "def discount(total, code):\n    return total * 0.9 if code == 'WELCOME10' else total\n",
    "tests/test_checkout.py": "def test_rounding():\n    assert True\n",
}

# (repo, branch(es), title, color, days ago, hours ago, prompts, files edited, tokens, archived)
SESSIONS = [
    ("acme-shop", ["SHOP-142-checkout-rounding"], "Checkout total rounds half-cents wrong", "green", 0, 4,
     ["SHOP-142: order totals are off by a cent for 3+ items, fix the rounding",
      "add a regression test with three 0.335 items", "run the tests and explain the change"],
     ["src/checkout.py", "tests/test_checkout.py"], 182_000, False),
    ("acme-shop", ["main", "SHOP-142-checkout-rounding"], "Review rounding fix before merge", "purple", 0, 1,
     ["/pr-review the SHOP-142 rounding fix", "is Decimal quantize safe for negative refunds?"],
     [], 64_000, False),
    ("acme-shop", ["SHOP-139-cart-merge"], "Merge guest cart into account cart", "green", 1, 2,
     ["SHOP-139: when a guest logs in, merge their cart into the saved one",
      "keep the higher quantity on duplicates"], ["src/cart.py"], 141_000, False),
    ("acme-shop", ["main"], "Why did WELCOME10 apply twice?", "yellow", 1, 6,
     ["customers report WELCOME10 applied twice on SHOP-131 orders, find the root cause"],
     ["src/pricing.py"], 97_000, False),
    ("acme-shop", ["SHOP-128-receipt-pdf"], "Receipt PDF layout", None, 4, 1,
     ["SHOP-128: receipts should show the discount line"], ["src/checkout.py"], 58_000, True),
    ("acme-api", ["API-77-rate-limit"], "Rate limit the orders endpoint", "green", 0, 5,
     ["API-77: add a per-token rate limit to POST /orders", "return Retry-After on 429"],
     ["app/limits.py", "app/routes/orders.py"], 120_000, False),
    ("acme-api", ["main"], "Export last month's refunds", "orange", 2, 3,
     ["pull last month's refunds grouped by reason for finance"], [], 33_000, False),
    ("acme-api", ["main", "API-70-webhooks"], "Plan webhook retries", "blue", 3, 2,
     ["API-70: plan retries for failed webhooks, no code yet"], [], 41_000, False),
    ("acme-web", ["SHOP-142-checkout-rounding"], "Show rounded total in checkout UI", "cyan", 0, 2,
     ["SHOP-142: the checkout page must show the same rounded total as the API"],
     ["src/CheckoutSummary.tsx"], 76_000, False),
    ("acme-web", ["main"], "Hotfix broken coupon field", "red", 5, 1,
     ["coupon field crashes on empty input in production, hotfix it"], ["src/Coupon.tsx"], 29_000, False),
    ("acme-web", ["main"], "Update contributor docs", "pink", 6, 4,
     ["rewrite CONTRIBUTING.md for the new release process"], ["CONTRIBUTING.md"], 22_000, False),
]


def ts(days: int, hours: int, minute: int = 0) -> str:
    return (NOW - timedelta(days=days, hours=hours, minutes=-minute)).strftime("%Y-%m-%dT%H:%M:%S.000Z")


def make_repo(root: Path) -> None:
    shop = root / "acme-shop"
    for rel, text in FILES.items():
        path = shop / rel
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text)
    git = ["git", "-C", str(shop), "-c", "user.name=Demo", "-c", "user.email=demo@example.com"]
    subprocess.run(["git", "init", "-q", "-b", "main", str(shop)], check=True)
    subprocess.run([*git, "add", "-A"], check=True)
    subprocess.run([*git, "commit", "-q", "-m", "Acme Shop demo"], check=True)
    subprocess.run([*git, "checkout", "-q", "-b", "SHOP-142-checkout-rounding"], check=True)
    for name in ("acme-api", "acme-web"):
        (root / name).mkdir(parents=True, exist_ok=True)


def transcript(root: Path, spec: tuple) -> tuple[str, Path]:
    repo, branches, title, color, days, hours, prompts, files, tokens, archived = spec
    cwd = str(root / repo)
    sid = str(uuid.uuid5(uuid.NAMESPACE_URL, f"session-compass-demo/{title}"))
    lines = []
    minute = 0
    for i, prompt in enumerate(prompts):
        branch = branches[min(i, len(branches) - 1)]
        lines.append({"type": "user", "cwd": cwd, "gitBranch": branch, "entrypoint": "cli", "sessionId": sid,
                      "timestamp": ts(days, hours, minute), "message": {"role": "user", "content": prompt}})
        minute += 4
        blocks = [{"type": "text", "text": "Done. Summary of the change follows."}]
        if i == 0:
            blocks += [{"type": "tool_use", "name": "Edit", "input": {"file_path": f"{cwd}/{f}"}} for f in files]
        lines.append({"type": "assistant", "cwd": cwd, "gitBranch": branch, "sessionId": sid,
                      "timestamp": ts(days, hours, minute),
                      "message": {"role": "assistant", "id": f"{sid}-{i}", "model": "claude-demo", "content": blocks,
                                  "usage": {"input_tokens": tokens // 10, "output_tokens": tokens // 10,
                                            "cache_read_input_tokens": tokens * 7 // 10,
                                            "cache_creation_input_tokens": tokens // 10}}})
        minute += 3
    lines.append({"type": "ai-title", "aiTitle": title, "sessionId": sid})
    if archived:
        lines.append({"type": "custom-title", "customTitle": f"[archived] {title}", "sessionId": sid})
    if color:
        lines.append({"type": "agent-color", "agentColor": color, "sessionId": sid})
    folder = root / "claude" / "projects" / cwd.replace("/", "-")
    folder.mkdir(parents=True, exist_ok=True)
    path = folder / f"{sid}.jsonl"
    path.write_text("\n".join(json.dumps(line) for line in lines) + "\n")
    return sid, path


def main() -> int:
    root = Path(sys.argv[1] if len(sys.argv) > 1 else "build/demo").resolve()
    shutil.rmtree(root, ignore_errors=True)
    make_repo(root)
    for spec in SESSIONS:
        transcript(root, spec)
    state = root / "state"
    state.mkdir(parents=True, exist_ok=True)
    (state / "config.json").write_text(json.dumps({
        "projects": ["SHOP", "API"],
        "colors": {"green": "Feature", "purple": "Review", "yellow": "Bug hunt", "orange": "Data pull",
                   "blue": "Planning", "cyan": "Frontend", "red": "Hotfix", "pink": "Docs"},
    }, indent=2) + "\n")
    print(f"demo written to {root}: {len(SESSIONS)} sessions")
    return 0


if __name__ == "__main__":
    sys.exit(main())
