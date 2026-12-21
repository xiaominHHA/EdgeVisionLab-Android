"""Check camera permission recovery and rotation on an explicitly selected test device."""

import argparse
import re
import subprocess
import time

from record_device_run import PACKAGE


CAMERA = "android.permission.CAMERA"
LIVE_TAB = "^(Live vision analysis|实时视觉分析页面)$"
PERMISSION_REQUIRED = "^(Camera Access Required|需要摄像头权限)$"
PREVIEW_READY = "^(CAM LIVE|相机运行)$"


def checked_shell(device, *args):
    result = device.shell(list(args))
    if result.exit_code:
        raise RuntimeError(f"{' '.join(args)} failed: {result.output.strip()}")
    return result.output.strip("\r\n")


def permission_granted(device, user):
    package = checked_shell(device, "dumpsys", "package", PACKAGE)
    users = re.split(r"(?m)^ {4}User (\d+):[^\n]*$", package)
    grants = [state for index in range(1, len(users), 2) if users[index] == str(user)
              for state in re.findall(r"(?m)^\s+android\.permission\.CAMERA: granted=(true|false)\b", users[index + 1])]
    if len(grants) != 1:
        raise RuntimeError(f"Cannot determine camera permission for Android user {user}")
    return grants[0] == "true"


def open_live(device, stop=False):
    device.app_start(PACKAGE, stop=stop)
    device(descriptionMatches=LIVE_TAB).click(timeout=20)


def expect(device, pattern, message):
    if not device(textMatches=pattern).wait(timeout=20):
        raise RuntimeError(message)


def camera_sessions(device):
    log = checked_shell(device, "logcat", "-d", "-s", "EdgeVisionDiag:I")
    bound = set(re.findall(r"event=camera_bound pid=(\d+) camera_session=(\d+) status=READY\b", log))
    delivered = {}
    for pid, session, count in re.findall(
            r"event=camera_summary pid=(\d+) camera_session=(\d+) callbacks=([1-9]\d*)\b", log):
        key = (pid, session)
        if key in bound:
            delivered[key] = max(delivered.get(key, 0), int(count))
    return bound, delivered


def expect_fresh_preview(device, prior, message):
    expect(device, PREVIEW_READY, message)
    deadline = time.monotonic() + 25
    while time.monotonic() < deadline:
        _, delivered = camera_sessions(device)
        recovered = delivered.keys() - prior
        if len(recovered) == 1:
            session, = recovered
            return session, delivered[session]
        if recovered:
            raise RuntimeError(f"{message}: multiple new camera sessions observed")
        time.sleep(.5)
    raise RuntimeError(f"{message}: no frames from a new camera session")


def check_permission(device):
    user = int(checked_shell(device, "am", "get-current-user"))
    if not permission_granted(device, user):
        raise RuntimeError("Grant Camera to EdgeVisionLab before running this test")
    prior, _ = camera_sessions(device)
    try:
        checked_shell(device, "pm", "revoke", "--user", str(user), PACKAGE, CAMERA)
        open_live(device, stop=True)
        expect(device, PERMISSION_REQUIRED, "Camera permission guard did not appear after revocation")
    finally:
        checked_shell(device, "pm", "grant", "--user", str(user), PACKAGE, CAMERA)
    open_live(device, stop=True)
    expect_fresh_preview(device, prior, "Camera did not recover after restoring permission")


def check_rotation(device):
    original = checked_shell(device, "cmd", "window", "user-rotation").split()
    if original != ["free"] and not (len(original) == 2 and original[0] == "lock" and original[1] in {"0", "1", "2", "3"}):
        raise RuntimeError(f"Unsupported rotation state: {original}")
    open_live(device)
    expect(device, PREVIEW_READY, "Camera preview did not start")
    starting = device.info["displayRotation"]
    rotated = (starting + 1) % 4
    try:
        for angle in (rotated, starting):
            prior, _ = camera_sessions(device)
            checked_shell(device, "cmd", "window", "user-rotation", "lock", str(angle))
            deadline = time.monotonic() + 15
            while device.info["displayRotation"] != angle:
                if time.monotonic() >= deadline:
                    raise RuntimeError(f"Device did not reach display rotation {angle}")
                time.sleep(.25)
            expect_fresh_preview(device, prior, f"Camera preview did not recover at rotation {angle}")
    finally:
        checked_shell(device, "cmd", "window", "user-rotation", *original)


def check_sustained_preview(device, seconds):
    prior, _ = camera_sessions(device)
    open_live(device, stop=True)
    session, previous = expect_fresh_preview(device, prior, "Camera preview did not start")
    start = last_progress = time.monotonic()
    deadline = start + seconds
    while True:
        time.sleep(max(0, min(4, deadline - time.monotonic())))
        if device.app_current().get("package") != PACKAGE:
            raise RuntimeError("EdgeVisionLab left the foreground during the preview check")
        _, current = camera_sessions(device)
        now = time.monotonic()
        if current.get(session, 0) > previous:
            previous = current[session]
            last_progress = now
        if now - last_progress >= 25:
            raise RuntimeError("Camera callback count stopped advancing")
        if now >= deadline:
            if last_progress == start:
                raise RuntimeError("No periodic camera callback progress during the preview check")
            return


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", required=True)
    parser.add_argument("--adb", default="adb")
    parser.add_argument("--check", choices=("permission", "rotation", "soak", "all"), default="all")
    parser.add_argument("--soak-seconds", type=int, default=60, help="Duration for --check soak")
    args = parser.parse_args()
    if args.soak_seconds < 20:
        parser.error("--soak-seconds must be at least 20")
    try:
        import uiautomator2

        subprocess.run([args.adb, "-s", args.serial, "get-state"], check=True, capture_output=True, timeout=10)
        device = uiautomator2.connect(args.serial)
        for name, check in (("permission", check_permission), ("rotation", check_rotation)):
            if args.check in {name, "all"}:
                check(device)
                print(f"PASS camera {name}", flush=True)
        if args.check == "soak":
            check_sustained_preview(device, args.soak_seconds)
            print(f"PASS camera preview for {args.soak_seconds}s", flush=True)
    except (ImportError, OSError, RuntimeError, ValueError, KeyError, subprocess.SubprocessError) as error:
        parser.exit(2, f"Camera lifecycle check failed: {error}\n")


if __name__ == "__main__":
    main()
