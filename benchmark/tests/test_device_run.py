from pathlib import Path
import sys
from tempfile import gettempdir
import unittest
from unittest.mock import Mock, patch
from uuid import uuid4

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "scripts"))
from record_device_run import PACKAGE, capture, check_benchmark_resume


class DeviceRunTests(unittest.TestCase):
    def test_capture_ignores_preview_totals_that_finish_after_start(self):
        device = Mock()
        selector = device.return_value
        selector.wait_gone.return_value = True
        selector.wait.return_value = True
        preview = f"{uuid4()}-local"
        timed = f"{uuid4()}-local"
        files = {
            f"{preview}.totals.csv": b"capture_kind\npreview\n",
            f"{timed}.totals.csv": b"capture_kind\ntimed\n",
            f"{timed}.csv": b"example-frame-data",
        }
        empty = Mock(output="", exit_code=0)
        completed = Mock(output="\n".join(files), exit_code=0)
        device.shell.side_effect = [empty, completed, completed]
        target = Path(gettempdir()) / f"edgevision-device-test-{uuid4().hex}"
        with (
            patch("record_device_run.subprocess.check_output",
                  side_effect=lambda args, **_: files[args[-1].rsplit("/", 1)[-1]]),
            patch("record_device_run.analyze", return_value={"runs": [{"run_id": timed, "samples": 1}]}) as analyze,
        ):
            try:
                self.assertEqual(capture(device, ["adb"], target), timed)
                analyze.assert_called_once_with([target / f"{timed}.csv"])
                self.assertFalse((target / f"{preview}.totals.csv").exists())
            finally:
                if target.is_dir():
                    for path in target.iterdir():
                        path.unlink()
                    target.rmdir()

    def test_resume_requires_background_and_visible_benchmark_controls(self):
        device = Mock()
        device.app_current.side_effect = [{"package": "launcher"}, {"package": PACKAGE}]
        device.return_value.wait.return_value = True
        check_benchmark_resume(device)
        device.press.assert_called_once_with("home")
        device.app_start.assert_called_once_with(PACKAGE)
