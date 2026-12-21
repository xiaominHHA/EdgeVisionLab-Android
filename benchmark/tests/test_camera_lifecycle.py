from pathlib import Path
import sys
import unittest
from unittest.mock import Mock, patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "scripts"))
from check_camera_lifecycle import (CAMERA, PACKAGE, camera_sessions, check_permission, check_rotation,
                                    check_sustained_preview, permission_granted)


class CameraLifecycleTests(unittest.TestCase):
    def test_permission_is_read_for_active_user(self):
        device = Mock()
        device.shell.return_value = Mock(exit_code=0, output="""
    User 0: some flags
      runtime permissions:
        android.permission.CAMERA: granted=true, flags=[]
    User 10: another profile
      runtime permissions:
        android.permission.CAMERA: granted=false, flags=[]
    User 10:
""")
        self.assertTrue(permission_granted(device, 0))
        self.assertFalse(permission_granted(device, 10))

    def test_restores_permission_if_denial_guard_is_missing(self):
        device = Mock()
        with (
            patch("check_camera_lifecycle.checked_shell", side_effect=["0", "", ""]) as shell,
            patch("check_camera_lifecycle.permission_granted", return_value=True),
            patch("check_camera_lifecycle.camera_sessions", return_value=(set(), {})),
            patch("check_camera_lifecycle.open_live"),
            patch("check_camera_lifecycle.expect", side_effect=RuntimeError("guard missing")),
        ):
            with self.assertRaisesRegex(RuntimeError, "guard missing"):
                check_permission(device)
        shell.assert_called_with(device, "pm", "grant", "--user", "0", PACKAGE, CAMERA)

    def test_restores_rotation_if_rebind_fails(self):
        device = Mock(info={"displayRotation": 0})

        def shell_call(_, *args):
            if args[-1] == "user-rotation":
                return "free"
            if args[-2:] == ("lock", "1"):
                device.info["displayRotation"] = 1
            return ""

        with (
            patch("check_camera_lifecycle.checked_shell", side_effect=shell_call) as shell,
            patch("check_camera_lifecycle.open_live"),
            patch("check_camera_lifecycle.expect"),
            patch("check_camera_lifecycle.camera_sessions", return_value=(set(), {})),
            patch("check_camera_lifecycle.expect_fresh_preview", side_effect=RuntimeError("rebind failed")),
        ):
            with self.assertRaisesRegex(RuntimeError, "rebind failed"):
                check_rotation(device)
        shell.assert_called_with(device, "cmd", "window", "user-rotation", "free")

    def test_preview_sessions_require_bind_and_positive_callback_count(self):
        device = Mock()
        device.shell.return_value = Mock(exit_code=0, output="""
event=camera_bound pid=100 camera_session=1 status=READY
event=camera_bound pid=100 camera_session=2 status=FAILED
event=camera_summary pid=100 camera_session=1 callbacks=1
event=camera_summary pid=100 camera_session=1 callbacks=60
event=camera_summary pid=100 camera_session=2 callbacks=1
""")
        self.assertEqual(camera_sessions(device), ({("100", "1")}, {("100", "1"): 60}))

    def test_soak_cannot_count_progress_from_a_different_camera_session(self):
        device = Mock()
        device.app_current.return_value = {"package": PACKAGE}
        session = ("100", "1")
        with (
            patch("check_camera_lifecycle.open_live"),
            patch("check_camera_lifecycle.expect_fresh_preview", return_value=(session, 1)),
            patch("check_camera_lifecycle.camera_sessions", return_value=(set(), {("100", "2"): 60})),
            patch("check_camera_lifecycle.time.sleep"),
            patch("check_camera_lifecycle.time.monotonic", side_effect=[0, 22, 26]),
        ):
            with self.assertRaisesRegex(RuntimeError, "stopped advancing"):
                check_sustained_preview(device, 60)
