import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "tools"))
from check_distribution import check


class DistributionTest(unittest.TestCase):
    def test_private_files_are_blocked_even_in_apks(self):
        for name in ("models/face.ONNX", "record.sqlite3-wal", "db/store.db-shm",
                     ".local/frames.json", "backup.bundle", ".env.prod", "photo.HEIF",
                     "export.CSV", "frames.f32", "assets/person.png", "debug.hprof"):
            with self.subTest(name=name):
                self.assertFalse(check(name))
                self.assertFalse(check(name, apk=True))

    def test_only_compiled_resources_allow_png_and_webp(self):
        for name in ("res/drawable/icon.png", "res/drawable/image.webp"):
            self.assertFalse(check(name))
            self.assertTrue(check(name, apk=True))
        self.assertFalse(check("app/src/main/res/drawable-nodpi/launcher_icon_art.png"))
        self.assertTrue(check("app/src/main/res/drawable/launcher_icon_foreground.xml"))
