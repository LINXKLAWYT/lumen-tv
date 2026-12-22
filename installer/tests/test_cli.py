import io
import json
import os
import re
import sys
import tempfile
import unittest
from contextlib import redirect_stderr, redirect_stdout
from unittest import mock

HERE = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
sys.path.insert(0, HERE)

from lumentv import cli, core, webapp  # noqa: E402


def run(*argv):
    out, err = io.StringIO(), io.StringIO()
    with redirect_stdout(out), redirect_stderr(err):
        code = cli.main(list(argv))
    return code, out.getvalue(), err.getvalue()


def connect(api, host, port):
    api._tv, api._probe = mock.Mock(), {"sdk": 28}
    api._emit({"type": "log", "text": "Conectado"})
    return {"ok": True, "data": {}}


class Cli(unittest.TestCase):
    def call(self, *argv, **methods):
        patches = [mock.patch.object(webapp.Api, "connect", connect),
                   mock.patch.object(core, "home_dir", lambda: tempfile.gettempdir())]   # never the owner's own log
        patches += [mock.patch.object(webapp.Api, k, v) for k, v in methods.items()]
        for p in patches:
            p.start()
        try:
            return run("--json", "--host", "192.0.2.1", *argv)
        finally:
            mock.patch.stopall()

    def test_json_goes_alone_to_stdout(self):
        code, out, err = self.call("backup", backup=lambda s: {"ok": True, "data": {"path": "x"}})
        self.assertEqual((code, json.loads(out)["data"]["path"]), (0, "x"))
        self.assertIn("Conectado", err)

    def test_clean_needs_a_backup(self):
        code, out, _ = self.call("clean", "tv.samba.ssm")
        self.assertEqual(code, 1)
        self.assertIn("copia de seguridad", json.loads(out)["error"])

    def test_enable_forgets_the_package_and_takes_only_names(self):
        rec = {"before": {"a.b": "enabled", "c.d": "enabled"}, "disabled": ["a.b", "c.d"], "settings": {}, "home_before": ""}
        tv = mock.Mock()
        tv.sh.return_value = "Package a.b new state: enabled"
        with mock.patch.object(core, "load_record", lambda p: rec), mock.patch.object(core, "save_record") as save:
            core.enable(tv, "a.b", {"x": 1})
            save.assert_called_once()
            self.assertEqual((rec["disabled"], list(rec["before"])), (["c.d"], ["c.d"]))
            tv.sh.reset_mock()
            with self.assertRaises(core.TvError):
                core.enable(tv, "a.b; reboot", {})
            tv.sh.assert_not_called()

    def test_stock_home_goes_only_when_asked(self):
        take = mock.Mock(return_value={"ok": True, "data": {"disabled": ["stock"]}})
        make = lambda s: {"ok": True, "data": {"ok": False, "stock": ["stock"]}}   # noqa: E731
        _, out, _ = self.call("home", make_home=make, take_home=lambda s: take())
        self.assertFalse(json.loads(out)["data"]["ok"])
        take.assert_not_called()
        _, out, _ = self.call("home", "--retire-stock", make_home=make, take_home=lambda s: take())
        self.assertEqual(json.loads(out)["data"]["disabled"], ["stock"])

    def test_bad_arguments_change_nothing(self):
        push = mock.Mock()
        self.assertEqual(self.call("dock", "a", "b", push_dock=push)[0], 1)
        self.assertEqual(self.call("dns", "maybe", dns=push)[0], 1)
        self.assertEqual(self.call("key", "explode", key=push)[0], 1)
        push.assert_not_called()

    def test_prompts_only_name_real_commands(self):
        known = set(cli.COMMANDS) | set(cli.ALONE)
        for lang in ("es", "en"):
            with open(os.path.join(HERE, "..", "site", "prompts", lang + ".txt"), encoding="utf-8") as f:
                steps = re.split(r"\n(?:PASOS|STEPS)\n", f.read())[1]
            named = {q.split()[0] for q in re.findall(r'"([a-z][a-z-]+(?: [a-z-]+)?)"', steps)} - {"group", "closed"}
            self.assertLessEqual(named, known, lang)
            for must in ("find", "probe", "backup", "suggest", "clean", "install", "home", "dock", "portcheck", "screen"):
                self.assertIn(must, named, lang)


if __name__ == "__main__":
    unittest.main()
