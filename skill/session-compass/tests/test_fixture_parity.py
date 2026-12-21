"""The skill and the IDE plugin must link sessions to tickets identically: both parse
tests/fixtures and compare against fixtures/expected.json (see FixtureParityTest.kt)."""

import importlib.util
import json
import os
import tempfile
import unittest
from pathlib import Path

HERE = Path(__file__).resolve().parent
FIXTURES = HERE / "fixtures"
SCRIPT = HERE.parent / "scripts" / "sessions.py"


class FixtureParityTest(unittest.TestCase):
    def setUp(self):
        self.state = tempfile.TemporaryDirectory()
        os.environ["CLAUDE_CONFIG_DIR"] = str(FIXTURES)
        os.environ["SESSION_COMPASS_HOME"] = self.state.name
        os.environ.pop("CLAUDE_CODE_SESSION_ID", None)
        spec = importlib.util.spec_from_file_location("sessions_parity", SCRIPT)
        self.js = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(self.js)

    def tearDown(self):
        self.state.cleanup()

    def test_fixtures_match_expected(self):
        expected = json.loads((FIXTURES / "expected.json").read_text())
        rows = {r["session_id"]: r for r in self.js.all_sessions(include_headless=True)}
        self.assertEqual(set(expected), set(rows))
        for sid, want in expected.items():
            row = rows[sid]
            with self.subTest(sid):
                self.assertEqual(want["tickets"], row["tickets"])
                self.assertEqual(want["related"], row["related"])
                self.assertEqual(want["mentions"], row["mentions"])
                self.assertEqual(want["title"], row["title"])
                self.assertEqual(want["color"], row["color"])
                self.assertEqual(want["first_prompt"], row["first_prompt"])

    def test_headless_runs_excluded_by_default(self):
        expected = json.loads((FIXTURES / "expected.json").read_text())
        headless = {sid for sid, w in expected.items() if w["headless"]}
        ids = {r["session_id"] for r in self.js.all_sessions()}
        self.assertFalse(headless & ids)


if __name__ == "__main__":
    unittest.main()
