import os
import re
import subprocess
import unittest

SERIAL = os.environ.get("ANDROID_SERIAL")
SESSION = "VoiceInteractionSession"
TALK = "app.alamos.agent/.TalkActivity"
SERVICE = "app.alamos.agent/.AlamosVoiceInteractionService"
ENTERING = "Focus entering .* " + SESSION
LEAVING = "Focus leaving .* " + SESSION
DEADLINE = 30
HEARING = "Recording"
DUMP = "/data/local/tmp/alamos-window.xml"


def adb(*args, binary=False):
    command = ["adb"] + (["-s", SERIAL] if SERIAL else []) + list(args)
    result = subprocess.run(command, capture_output=True, timeout=DEADLINE, check=True)
    return result.stdout if binary else result.stdout.decode()


def shell(command):
    return adb("shell", command)


def mark():
    return shell("date +'%m-%d %H:%M:%S.000'").strip()


def seen(since, pattern):
    try:
        return bool(shell(f"logcat -b events -T '{since}' -m 1 -e '{pattern}'").strip())
    except subprocess.TimeoutExpired:
        return False


def size():
    width, height = re.search(r"(\d+)x(\d+)", shell("wm size")).groups()
    return int(width), int(height)


def described():
    shell("uiautomator dump " + DUMP)
    return re.findall(r'content-desc="([^"]+)"', shell("cat " + DUMP))


class AlamosWindowTest(unittest.TestCase):
    def setUp(self):
        shell("input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard; input keyevent KEYCODE_HOME")

    def tearDown(self):
        shell("input keyevent KEYCODE_HOME")

    def test_swipe_up_over_home_closes_alamos(self):
        opened = mark()
        shell("am start -n " + TALK)
        self.assertTrue(seen(opened, ENTERING), "The Alamos screen did not open")
        width, height = size()
        swiped = mark()
        shell(f"input swipe {width // 2} {height - 5} {width // 2} {height // 2} 250")
        self.assertTrue(seen(swiped, LEAVING), "The swipe up did not close the Alamos screen")

    def test_wake_opens_alamos_with_the_hearing_row(self):
        opened = mark()
        shell(f"dumpsys activity service {SERVICE} turn listening 0.5")
        self.assertTrue(seen(opened, ENTERING), "The listening turn did not open the session")
        try:
            self.assertIn(HEARING, described(), "The Alamos screen does not show the hearing row")
        finally:
            shell(f"dumpsys activity service {SERVICE} turn no-speech")


if __name__ == "__main__":
    unittest.main()
