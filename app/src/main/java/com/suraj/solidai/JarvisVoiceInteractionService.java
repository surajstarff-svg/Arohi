package com.suraj.solidai;

import android.os.Bundle;
import android.service.voice.VoiceInteractionService;

/** Lightweight Android-managed entry point for the selected JARVIS assistant. */
public class JarvisVoiceInteractionService extends VoiceInteractionService {
    private static volatile JarvisVoiceInteractionService activeInstance;

    @Override
    public void onReady() {
        super.onReady();
        activeInstance = this;
    }

    @Override
    public void onDestroy() {
        if (activeInstance == this) activeInstance = null;
        super.onDestroy();
    }

    public static boolean requestSession(String transcript) {
        JarvisVoiceInteractionService service = activeInstance;
        if (service == null) return false;

        Bundle args = new Bundle();
        args.putBoolean("jarvis_wake_detected", true);
        String command = transcript == null ? "" : transcript;
        command = command.replaceAll("(?i)hey\\s+jarvis|jarvis|hey\\s+arohi|arohi", " ");
        command = command.replace("हे जार्विस", " ")
                .replace("जार्विस", " ")
                .replace("जर्विस", " ")
                .replace("हे आरोही", " ")
                .replace("आरोही", " ")
                .replace("अरोही", " ")
                .replaceAll("^[\\s,，:;.!?।-]+|[\\s,，:;.!?।-]+$", "")
                .trim();
        if (!command.isEmpty()) args.putString("jarvis_initial_command", command);

        try {
            service.showSession(args, 0);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }
}
