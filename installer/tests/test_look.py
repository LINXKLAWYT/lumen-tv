import base64
import os
import sys
import unittest
from unittest import mock

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))

from lumentv import core, look  # noqa: E402

JPG = base64.b64encode(b"\xff\xd8\xff\xe0" + b"x" * 50).decode()


class FakeTV:
    def __init__(self, photos="0"):
        self.cmds, self.pushed, self.photos = [], [], photos

    def sh(self, cmd, timeout=0):
        self.cmds.append(cmd)
        return self.photos if "wc -l" in cmd else ""

    def push(self, local, remote, progress=None):
        self.pushed.append(remote)


class Look(unittest.TestCase):
    def setUp(self):
        p = mock.patch.object(core, "installed_version", lambda tv, pkg=None: self.version)
        self.version = "1.6.0"
        p.start()
        self.addCleanup(p.stop)

    def test_only_pictures_are_sent(self):
        tv = FakeTV()
        for bad in (base64.b64encode(b"MZ not a picture").decode(), "%%%"):
            with self.assertRaises(look.TvError):
                look.set_wallpaper(tv, bad)
        self.assertEqual((tv.cmds, tv.pushed), ([], []))
        look.set_wallpaper(tv, "data:image/jpeg;base64," + JPG)
        self.assertEqual(tv.pushed, [look.WALLPAPER + ".new"])
        self.assertIn("picture true", tv.cmds[-1])

    def test_a_gif_goes_as_it_is_with_its_darkening_beside_it(self):
        tv = FakeTV()
        gif = base64.b64encode(b"GIF89a" + b"x" * 50).decode()
        look.set_wallpaper(tv, gif, None, 500)
        self.assertTrue([c for c in tv.cmds if "echo 80 > " in c])
        look.add_photo(tv, 4, gif)
        self.assertEqual(tv.pushed[-1], look.SAVER_NEW + "/04.gif")

    def test_an_old_launcher_is_told_to_update(self):
        self.version = "1.5.0"
        tv = FakeTV()
        for call in (lambda: look.set_wallpaper(tv, JPG), lambda: look.set_home(tv, "esfera"), lambda: look.begin_photos(tv)):
            with self.assertRaisesRegex(look.TvError, "Actual"):
                call()
        self.assertEqual(tv.cmds, [])

    def test_home_takes_only_known_names(self):
        tv = FakeTV()
        with self.assertRaises(look.TvError):
            look.set_home(tv, "rail; reboot")
        self.assertEqual(tv.cmds, [])

    def test_saver_settings_are_checked(self):
        out = look.saver_config({"template": "agujas", "color": "red; rm", "seconds": 1, "dim": 500})
        self.assertEqual((out["color"], out["seconds"], out["dim"]), ("#ff3b5c", 5, 80))
        for bad in ({"template": "x"}, {}, {"template": "mensaje", "text": " "}):
            with self.assertRaises(look.TvError):
                look.saver_config(bad)

    def test_photos_replace_the_old_ones_only_when_new_ones_arrived(self):
        with self.assertRaises(look.TvError):
            look.set_saver(FakeTV("0"), {"template": "fotos"}, True, print)
        tv = FakeTV("3")
        look.set_saver(tv, {"template": "fotos"}, False, lambda t: None)
        self.assertFalse([c for c in tv.cmds if "rm " in c])
        look.set_saver(tv, {"template": "fotos"}, True, lambda t: None)
        self.assertTrue([c for c in tv.cmds if c.startswith(f"rm -rf {look.SAVER_DIR};")])
        with self.assertRaises(look.TvError):
            look.add_photo(tv, look.MAX_PHOTOS, JPG)


if __name__ == "__main__":
    unittest.main()
