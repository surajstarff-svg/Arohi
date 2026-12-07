from pathlib import Path
import unittest

HTML = Path("index.html").read_text(encoding="utf-8")

class VisionConsentContract(unittest.TestCase):
    def test_no_in_app_vision_buttons(self):
        for button_id in ('id="visionCamera"', 'id="visionScreen"', 'id="visionStop"'):
            self.assertNotIn(button_id, HTML)

    def test_yes_no_consent_state_exists(self):
        self.assertIn("let pendingVisionKind = null", HTML)
        self.assertIn("if(pendingVisionKind)", HTML)
        self.assertIn('pendingVisionKind = "camera"', HTML)
        self.assertIn('pendingVisionKind = "screen"', HTML)
        self.assertIn("अनुमति रद्द कर दी", HTML)

    def test_camera_and_screen_use_native_browser_apis(self):
        self.assertIn("navigator.mediaDevices.getUserMedia", HTML)
        self.assertIn("navigator.mediaDevices.getDisplayMedia", HTML)

    def test_voice_stop_and_track_end_cleanup(self):
        self.assertIn("stopVision();", HTML)
        self.assertIn('addEventListener("ended",stopVision', HTML)
        self.assertIn('addEventListener("pagehide",stopVision)', HTML)

if __name__ == "__main__":
    unittest.main(verbosity=2)
