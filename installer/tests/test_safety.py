import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))

from lumentv import catalog, safety  # noqa: E402


class FakeTV:
    """Answers the queries guard() makes, from a dict of command prefix -> output."""

    def __init__(self, answers):
        self.answers = answers

    def sh(self, cmd, timeout=None):
        for k, v in self.answers.items():
            if cmd.startswith(k):
                return v
        return ""

    def prop(self, name):
        return "28" if name == "ro.build.version.sdk" else ""


class Safety(unittest.TestCase):
    def test_core_packages_are_never_disabled(self):
        for p in ["android", "com.android.systemui", "com.android.shell", "com.android.settings",
                  "com.android.tv.settings", "com.google.android.permissioncontroller", "com.android.packageinstaller",
                  "com.google.android.ext.services", "android.ext.shared", "com.android.providers.settings",
                  "com.android.providers.tv", "com.google.android.overlay.modules.ext", "com.cltv.mal",
                  "com.mediatek.tv.agent", "com.google.android.modulemetadata"]:
            self.assertIsNotNone(safety.never(p), p)

    def test_core_exceptions_can_be_disabled(self):
        for p in ["com.android.providers.calendar", "com.android.providers.contacts",
                  "com.android.providers.userdictionary"]:
            self.assertIsNone(safety.never(p), p)

    def test_factory_and_needed(self):
        for p in ["com.cvte.tv.hkcfac", "com.cvte.tv.fac.menu", "mediatek.factorymenu.ui", "com.at.factory.x",
                  "com.android.vending", "com.google.android.gms", "com.android.bluetooth",
                  "com.google.android.inputmethod.latin", "com.sony.dtv.tvx", "com.sony.dtv.tvinput.external"]:
            self.assertIsNotNone(safety.never(p), p)

    def test_bloat_is_allowed(self):
        for p in ["tv.samba.ssm", "com.sony.dtv.promos", "com.google.android.tvrecommendations"]:
            self.assertIsNone(safety.never(p), p)

    def test_guard_keeps_home_input_handlers_and_drivers(self):
        tv = FakeTV({
            "pm list packages -d": "",
            "pm list packages": "package:com.google.android.tvlauncher\npackage:tv.samba.ssm\npackage:com.x.input\n"
                                "package:com.x.settingsapp\n",
            "cmd package query-activities --brief -a android.intent.action.VIEW": "  com.x.input/.Live\n",
            "cmd package query-activities --brief -a android.settings.SETTINGS": "  com.x.settingsapp/.Main\n",
            "dumpsys package tv.samba.ssm": "Package [tv.samba.ssm]\n requested permissions:\n  android.permission.INTERNET\n",
            "dumpsys package com.google.android.tvlauncher": "Package [com.google.android.tvlauncher]\n",
            safety.HOME_QUERY: "com.google.android.tvlauncher/.MainActivity\n",
            safety.CLAIM_QUERY: "  com.google.android.tvlauncher/.MainActivity\n",
        })
        todo, kept = safety.guard(tv, ["tv.samba.ssm", "com.google.android.tvlauncher", "com.x.input",
                                       "com.x.settingsapp", "com.android.systemui"], "io.lumen", lambda m: None)
        self.assertEqual(todo, ["tv.samba.ssm"])
        for p in ["com.google.android.tvlauncher", "com.x.input", "com.x.settingsapp", "com.android.systemui"]:
            self.assertIn(p, kept)

    def test_guard_drops_tv_input_hardware(self):
        tv = FakeTV({
            "pm list packages": "package:com.vendor.hdmi\n",
            "dumpsys package com.vendor.hdmi": "Package [com.vendor.hdmi]\n requested permissions:\n"
                                               "  android.permission.TV_INPUT_HARDWARE\n install permissions:\n",
            safety.HOME_QUERY: "com.l/.M\n",
        })
        todo, kept = safety.guard(tv, ["com.vendor.hdmi"], "io.lumen", lambda m: None)
        self.assertEqual(todo, [])
        self.assertIn("com.vendor.hdmi", kept)

    def test_stock_launcher_may_go_once_lumen_is_home(self):
        tv = FakeTV({
            "pm list packages": "package:com.google.android.tvlauncher\npackage:io.lumen\n",
            "dumpsys package com.google.android.tvlauncher": "Package [com.google.android.tvlauncher]\n",
            safety.HOME_QUERY: "io.lumen/com.gathin.tvhome.MainActivity\n",
            safety.CLAIM_QUERY: "  io.lumen/com.gathin.tvhome.MainActivity\n  com.google.android.tvlauncher/.MainActivity\n",
        })
        todo, kept = safety.guard(tv, ["com.google.android.tvlauncher"], "io.lumen", lambda m: None)
        self.assertEqual(todo, ["com.google.android.tvlauncher"])


    def test_higher_priority_stock_launcher_may_go_when_lumen_answers_home(self):
        # Sony Android TV 9: tvlauncher (priority 2) still owns Home although Lumen is installed and preferred.
        tv = FakeTV({
            "pm list packages": "package:com.google.android.tvlauncher\npackage:io.lumen\n",
            "dumpsys package com.google.android.tvlauncher": "Package [com.google.android.tvlauncher]\n",
            safety.HOME_QUERY: "com.google.android.tvlauncher/.MainActivity\n",
            safety.CLAIM_QUERY: "  com.google.android.tvlauncher/.MainActivity\n  io.lumen/com.gathin.tvhome.MainActivity\n",
        })
        todo, kept = safety.guard(tv, ["com.google.android.tvlauncher"], "io.lumen", lambda m: None)
        self.assertEqual(todo, ["com.google.android.tvlauncher"])

    def test_stock_launcher_kept_without_lumen(self):
        tv = FakeTV({
            "pm list packages": "package:com.google.android.tvlauncher\n",
            "dumpsys package com.google.android.tvlauncher": "Package [com.google.android.tvlauncher]\n",
            safety.HOME_QUERY: "com.google.android.tvlauncher/.MainActivity\n",
            safety.CLAIM_QUERY: "  com.google.android.tvlauncher/.MainActivity\n",
        })
        todo, kept = safety.guard(tv, ["com.google.android.tvlauncher"], "io.lumen", lambda m: None)
        self.assertEqual(todo, [])


class Catalog(unittest.TestCase):
    def test_lists_load_and_parse(self):
        ls = catalog.lists()
        self.assertGreater(len(ls), 100)
        for tl in ls:
            for p in tl.active:
                self.assertRegex(p, safety.PKG_RE.pattern)

    def test_no_tested_list_disables_core(self):
        for tl in catalog.lists():
            for p in tl.active:
                self.assertFalse(safety.is_core(p), f"{tl.name}: {p}")

    def test_sony_atv2_matches_its_own_list(self):
        p = {"ro.product.device": "BRAVIA_ATV2", "ro.product.model": "BRAVIA 4K GB",
             "ro.product.name": "BRAVIA_ATV2_EU", "ro.build.product": "BRAVIA_ATV2", "ro.product.manufacturer": "Sony",
             "ro.build.display.id": "BRAVIA_ATV2_EU-user 9 PTT1.190515.001.S54 672201 release-keys"}
        self.assertEqual(catalog.match(p)[0][1].name, "sony-bravia-4k-gb")

    def test_family_apps_are_never_ticked(self):
        rows = catalog.suggest({"com.netflix.ninja", "com.google.android.katniss", "tv.samba.ssm",
                                "com.google.android.apps.mediashell"}, set(), None)
        ticked = {r["pkg"] for r in rows if r["checked"]}
        self.assertEqual(ticked, {"tv.samba.ssm"})

    def test_user_apps_never_listed(self):
        rows = catalog.suggest({"tv.samba.ssm"}, {"tv.samba.ssm"}, None)
        self.assertEqual(rows, [])


if __name__ == "__main__":
    unittest.main()
