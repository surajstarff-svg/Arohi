package com.suraj.solidai;

import android.content.Intent;
import android.os.Bundle;
import android.service.voice.VoiceInteractionSession;
import android.service.voice.VoiceInteractionSessionService;

/** Opens the existing JARVIS screen when Android explicitly invokes the assistant. */
public class JarvisVoiceInteractionSessionService extends VoiceInteractionSessionService {
    @Override
    public VoiceInteractionSession onNewSession(Bundle args) {
        return new JarvisSession(this);
    }

    private static final class JarvisSession extends VoiceInteractionSession {
        JarvisSession(JarvisVoiceInteractionSessionService service) {
            super(service);
        }

        @Override
        public void onShow(Bundle args, int showFlags) {
            super.onShow(args, showFlags);
            Intent launch = new Intent(getContext(), MainActivity.class);
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            if (args != null) {
                if (args.getBoolean("jarvis_wake_detected", false)) {
                    launch.putExtra("jarvis_wake_detected", true);
                }
                String command = args.getString("jarvis_initial_command", "");
                if (!command.trim().isEmpty()) launch.putExtra("jarvis_initial_command", command);
            }
            startAssistantActivity(launch);
            finish();
        }
    }
}
