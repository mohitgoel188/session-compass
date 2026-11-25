"""Run: python3 -m unittest discover -s <skill-dir>/tests"""

import importlib.util
import json
import os
import tempfile
import unittest
from pathlib import Path

SCRIPT = Path(__file__).resolve().parent.parent / "scripts" / "jira_sessions.py"


def load_module(home: Path):
    os.environ["CLAUDE_CONFIG_DIR"] = str(home)
    os.environ["JIRA_SESSIONS_HOME"] = str(home / "state")
    os.environ.pop("CLAUDE_CODE_SESSION_ID", None)
    spec = importlib.util.spec_from_file_location("jira_sessions", SCRIPT)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def user(text, branch="main", **extra):
    return {
        "type": "user",
        "gitBranch": branch,
        "cwd": "/repo",
        "timestamp": "2026-11-01T10:00:00Z",
        "message": {"role": "user", "content": text},
        **extra,
    }


def assistant(text, branch="main"):
    return {
        "type": "assistant",
        "gitBranch": branch,
        "cwd": "/repo",
        "timestamp": "2026-11-01T11:00:00Z",
        "message": {"role": "assistant", "content": [{"type": "text", "text": text}]},
    }


class JiraSessionsTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.home = Path(self.tmp.name)
        self.project = self.home / "projects" / "-repo"
        self.project.mkdir(parents=True)
        self.js = load_module(self.home)

    def tearDown(self):
        self.tmp.cleanup()

    def write(self, sid, records):
        (self.project / f"{sid}.jsonl").write_text("\n".join(json.dumps(r) for r in records))

    def tiers(self, key, include_weak=False):
        return {r["session_id"]: r["tier"] for r in self.js.find(key, include_weak, False)}

    def test_tiers(self):
        self.write("prompted", [user("please fix ABC-12 now")])
        self.write("switched", [user("hi"), user("go", branch="abc-12-fix")])
        self.write("inherited", [user("unrelated", branch="ABC-12")])
        self.write("titled", [user("hi"), {"type": "custom-title", "customTitle": "ABC-12 work"}])
        self.write("replied", [user("hi"), assistant("see ABC-12")])
        self.assertEqual(self.tiers("ABC-12"), {"prompted": 1, "switched": 1, "titled": 1, "inherited": 2})
        self.assertEqual(self.tiers("ABC-12", include_weak=True)["replied"], 3)

    def test_ignores_reminders_meta_and_noise(self):
        self.write(
            "s",
            [
                user("<system-reminder>recent commit ABC-12</system-reminder>real prompt"),
                user("injected ABC-12", isMeta=True),
                user("uuid c5fb-4 and /tmp/claude-501 and UTF-8"),
            ],
        )
        self.assertEqual(self.tiers("ABC-12", include_weak=True), {})
        self.assertEqual(self.js.parse_session(self.project / "s.jsonl")["keys"], {})

    def test_slash_command_args_count_as_prompt(self):
        self.write("s", [user("<command-name>/pr-review</command-name><command-args>ABC-7</command-args>")])
        data = self.js.parse_session(self.project / "s.jsonl")
        self.assertEqual(data["first_prompt"], "/pr-review ABC-7")
        self.assertEqual(self.tiers("ABC-7"), {"s": 1})

    def test_tag_promotes_and_untag_removes(self):
        self.write("s", [user("nothing here")])
        self.js.set_tag("ABC-5", "s", add=True)
        self.assertEqual(self.tiers("ABC-5"), {"s": 1})
        self.js.set_tag("ABC-5", "s", add=False)
        self.assertEqual(self.tiers("ABC-5"), {})

    def test_headless_runs_excluded_by_default(self):
        self.write("sdk", [user("about ABC-3", entrypoint="sdk-cli")])
        self.write("cli", [user("about ABC-3", entrypoint="cli")])
        self.assertEqual(self.tiers("ABC-3"), {"cli": 1})
        rows = self.js.find("ABC-3", False, False, include_headless=True)
        self.assertEqual({r["session_id"] for r in rows}, {"sdk", "cli"})

    def test_all_sessions_lists_linked_and_related_tickets(self):
        self.write("a", [user("fix ABC-1", branch="ABC-2"), user("more")])
        self.write("b", [user("nothing")])
        rows = {r["session_id"]: r for r in self.js.all_sessions()}
        self.assertEqual((rows["a"]["tickets"], rows["a"]["related"]), (["ABC-1"], ["ABC-2"]))
        self.assertEqual((rows["b"]["tickets"], rows["b"]["related"]), ([], []))

    def test_latest_session_color_wins(self):
        self.write(
            "s",
            [
                user("hi"),
                {"type": "agent-color", "agentColor": "green"},
                {"type": "agent-color", "agentColor": "cyan"},
            ],
        )
        self.assertEqual(self.js.parse_session(self.project / "s.jsonl")["color"], "cyan")

    def test_cache_refreshes_on_change(self):
        self.write("s", [user("hi")])
        self.assertEqual(self.tiers("ABC-9"), {})
        self.write("s", [user("now about ABC-9, longer line")])
        self.assertEqual(self.tiers("ABC-9"), {"s": 1})


if __name__ == "__main__":
    unittest.main()
