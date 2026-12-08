from pathlib import Path
import unittest

HTML = Path("index.html").read_text(encoding="utf-8")
ACCOUNT = Path("account.html").read_text(encoding="utf-8")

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

    def test_browser_vision_uploads_one_explicitly_consented_frame(self):
        self.assertIn('AROHI_API+"/api/vision"', HTML)
        self.assertIn('consent:true', HTML)
        self.assertIn('imageBase64', HTML)
        self.assertIn('canvas.toDataURL("image/jpeg",0.72)', HTML)
        self.assertIn('display("अरोही: "+answer)', HTML)

    def test_screen_picker_is_opened_only_from_visible_continue_button(self):
        self.assertIn('id="visionContinue"', HTML)
        self.assertIn('visionContinue.addEventListener("click",()=>startVision("screen"))', HTML)
        self.assertIn('getDisplayMedia({video:true,audio:false})', HTML)

    def test_owner_can_enable_or_disable_vision_feature(self):
        self.assertIn('vision:"कैमरा और स्क्रीन Vision"', ACCOUNT)
        self.assertIn('vision:0', ACCOUNT)
        self.assertIn('["voice","memory","employee_beta","app_control","vision"].includes(k)', ACCOUNT)

if __name__ == "__main__":
    unittest.main(verbosity=2)
