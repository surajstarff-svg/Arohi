from pathlib import Path
import re
import unittest

HTML = Path("index.html").read_text(encoding="utf-8")

class VisionConsentContract(unittest.TestCase):
    def test_no_in_app_vision_start_or_stop_buttons(self):
        self.assertNotIn('id="visionCamera"', HTML)
        self.assertNotIn('id="visionScreen"', HTML)
        self.assertNotIn('id="visionStop"', HTML)

    def test_voice_yes_no_confirmation_is_required(self):
        self.assertIn("let pendingVisionKind = null", HTML)
        self.assertRegex(HTML, r"if\s*\(pendingVisionKind\)")
        self.assertIn("pendingVisionKind = \"camera\"", HTML)
        self.assertIn("pendingVisionKind = \"screen\"", HTML)
        self.assertRegex(HTML, r"हाँ अनुमति है")
        self.assertRegex(HTML, r"नहीं\|ना\|मत करो")

    def test_camera_and_screen_requests_use_browser_permission_apis(self):
        self.assertIn("navigator.mediaDevices.getUserMedia", HTML)
        self.assertIn("navigator.mediaDevices.getDisplayMedia", HTML)

    def test_voice_stop_and_browser_track_end_stop_media(self):
        self.assertIn("stopVision();", HTML)
        self.assertIn('addEventListener("ended",stopVision', HTML)
        self.assertIn('addEventListener("pagehide",stopVision)', HTML)

if __name__ == "__main__":
    unittest.main(verbosity=2)
