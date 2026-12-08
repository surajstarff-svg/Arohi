package com.suraj.solidai;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;

import java.util.ArrayList;
import java.util.Locale;

public class WakeListeningService extends Service {
    public static final String ACTION_START = "com.suraj.solidai.voice.START";
    public static final String ACTION_LISTEN_BACKGROUND = "com.suraj.solidai.voice.BACKGROUND";
    public static final String ACTION_PAUSE_BACKGROUND = "com.suraj.solidai.voice.PAUSE";
    public static final String ACTION_STOP = "com.suraj.solidai.voice.STOP";

    private static final String CHANNEL_ID = "jarvis_voice_session";
    private static final int NOTIFICATION_ID = 4102;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private SpeechRecognizer recognizer;
    private boolean backgroundListening = false;
    private boolean recognitionRunning = false;
    private boolean wakeNotificationShown = false;
    private boolean assistantSessionRequested = false;
    private Runnable restartRunnable;

    @Override public void onCreate() {
        super.onCreate();
        createChannel();
        startForeground(NOTIFICATION_ID, buildNotification(false));
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "JARVIS voice session", NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("जब JARVIS का माइक्रोफोन मोड चालू हो, यह सूचना दिखती है");
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) manager.createNotificationChannel(channel);
        }
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? ACTION_START : intent.getAction();
        if (ACTION_STOP.equals(action)) {
            getSharedPreferences("solid_memory", MODE_PRIVATE).edit()
                    .putBoolean("voice_enabled", false)
                    .putBoolean("continuous_command_mode", false).apply();
            stopBackgroundRecognition();
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        }
        if (ACTION_PAUSE_BACKGROUND.equals(action)) {
            backgroundListening = false;
            stopBackgroundRecognition();
            updateNotification(false);
        } else if (ACTION_LISTEN_BACKGROUND.equals(action)) {
            if (hasMicrophonePermission() && SpeechRecognizer.isRecognitionAvailable(this)) {
                backgroundListening = true;
                wakeNotificationShown = false;
                assistantSessionRequested = false;
                updateNotification(false);
                scheduleRecognition(350);
            } else {
                backgroundListening = false;
                updateNotification(false);
            }
        } else if (intent == null) {
            // Android may recreate a sticky foreground service after process reclaim.
            // Resume wake-word listening only after the user previously granted mic access.
            if (hasMicrophonePermission() && SpeechRecognizer.isRecognitionAvailable(this)) {
                backgroundListening = true;
                wakeNotificationShown = false;
                assistantSessionRequested = false;
                updateNotification(false);
                scheduleRecognition(900);
            } else {
                updateNotification(false);
            }
        } else {
            updateNotification(false);
        }
        return START_STICKY;
    }

    private boolean hasMicrophonePermission() {
        return checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
    }

    private Notification buildNotification(boolean woke) {
        Intent openApp = new Intent(this, MainActivity.class);
        openApp.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        if (woke) openApp.putExtra("jarvis_wake_detected", true);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent contentIntent = PendingIntent.getActivity(this, 4102, openApp, flags);

        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL_ID) : new Notification.Builder(this);
        builder.setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle(woke ? "JARVIS ने आपको सुन लिया" : "JARVIS voice mode active")
                .setContentText(woke
                        ? (assistantSessionRequested ? "JARVIS कमांड लेने के लिए खुल रहा है" : "Default Assistant अनुमति दें या टैप करके खोलें")
                        : (backgroundListening
                            ? (getSharedPreferences("solid_memory", MODE_PRIVATE)
                                .getBoolean("continuous_command_mode", false)
                                ? "बैकग्राउंड में अगली कमांड सुन रहा है"
                                : "बैकग्राउंड में केवल wake word सुन रहा है")
                            : "ऐप खुला होने पर आवाज़ सुनता है"))
                .setContentIntent(contentIntent)
                .setOngoing(true)
                .setCategory(Notification.CATEGORY_SERVICE);
        // No in-app off button: listening stops only on the spoken sleep command.
        return builder.build();
    }

    private void updateNotification(boolean woke) {
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager != null) manager.notify(NOTIFICATION_ID, buildNotification(woke));
    }

    private void scheduleRecognition(long delay) {
        if (!backgroundListening || wakeNotificationShown) return;
        if (restartRunnable != null) handler.removeCallbacks(restartRunnable);
        restartRunnable = () -> {
            restartRunnable = null;
            beginRecognition();
        };
        handler.postDelayed(restartRunnable, delay);
    }

    private void beginRecognition() {
        if (!backgroundListening || recognitionRunning || !hasMicrophonePermission()) return;
        if (!SpeechRecognizer.isRecognitionAvailable(this)) return;
        try {
            if (recognizer == null) {
                recognizer = SpeechRecognizer.createSpeechRecognizer(this);
                recognizer.setRecognitionListener(new RecognitionListener() {
                    @Override public void onReadyForSpeech(android.os.Bundle params) {
                        recognitionRunning = true;
                    }
                    @Override public void onBeginningOfSpeech() {}
                    @Override public void onRmsChanged(float rmsdB) {}
                    @Override public void onBufferReceived(byte[] buffer) {}
                    // Keep the recognizer busy until a final result or error arrives.
                    // Some engines call onEndOfSpeech before onResults; clearing the flag
                    // there can trigger a second listen request while the first is finalizing.
                    @Override public void onEndOfSpeech() {}
                    @Override public void onError(int error) {
                        recognitionRunning = false;
                        resetRecognizerAfterError();
                        scheduleRecognition(error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ? 1800 : 1100);
                    }
                    @Override public void onResults(android.os.Bundle results) {
                        recognitionRunning = false;
                        // Recreate the recognizer after each completed phrase. This avoids
                        // stale microphone sessions on some Xiaomi/MIUI speech engines.
                        resetRecognizerAfterError();
                        ArrayList<String> matches = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                        String spoken = matches == null || matches.isEmpty() ? ""
                                : matches.get(0).trim().toLowerCase(Locale.ROOT);
                        SharedPreferences prefs = getSharedPreferences("solid_memory", MODE_PRIVATE);
                        boolean continuousCommands = prefs.getBoolean("continuous_command_mode", false);
                        boolean wake = spoken.contains("jarvis") || spoken.contains("जार्विस")
                                || spoken.contains("जारविस") || spoken.contains("जर्विस")
                                || spoken.contains("हे जार्विस");
                        boolean sleepCommand = spoken.contains("बंद हो जाओ")
                                || spoken.contains("सुनना बंद") || spoken.contains("सो जाओ")
                                || spoken.contains("stop listening") || spoken.contains("go to sleep");
                        // Once JARVIS has been woken, accept the sleep command by itself
                        // while another app is in the foreground; do not require the wake
                        // word to be repeated in the same recognition result.
                        if (backgroundListening && sleepCommand && (continuousCommands || wake)) {
                            // Sleep means command mode off, NOT microphone service shutdown.
                            // Keep the foreground service in wake-word-only mode so the user
                            // can say "JARVIS चालू हो जाओ" from any foreground app.
                            prefs.edit().putBoolean("voice_enabled", true)
                                    .putBoolean("continuous_command_mode", false).apply();
                            assistantSessionRequested = false;
                            wakeNotificationShown = false;
                            updateNotification(false);
                            scheduleRecognition(700);
                            return;
                        }

                        boolean activatePhrase = spoken.contains("चालू हो जाओ")
                                || spoken.contains("चालू हो")
                                || spoken.contains("start listening")
                                || spoken.contains("wake up");
                        boolean wakeOnlyWord = spoken.trim().equals("jarvis")
                                || spoken.trim().equals("जार्विस")
                                || spoken.trim().equals("जारविस")
                                || spoken.trim().equals("जर्विस");
                        if (backgroundListening && wake && !continuousCommands
                                && (activatePhrase || wakeOnlyWord)) {
                            // Wake JARVIS in place. Do not launch MainActivity or show a
                            // VoiceInteraction session over WhatsApp/another foreground app.
                            prefs.edit().putBoolean("voice_enabled", true)
                                    .putBoolean("continuous_command_mode", true).apply();
                            assistantSessionRequested = false;
                            wakeNotificationShown = false;
                            updateNotification(false);
                            scheduleRecognition(500);
                            return;
                        }
                        // Execute simple screen-scroll gestures directly through the enabled
                        // Accessibility service. Do not open MainActivity for these commands:
                        // doing so would cover WhatsApp and make its screen unavailable to swipe.
                        String gesture = detectSwipeDirection(spoken);
                        if (backgroundListening && gesture != null && (continuousCommands || wake)) {
                            boolean performed = JarvisAccessibilityService.scrollOrSwipe(gesture);
                            wakeNotificationShown = false;
                            updateNotification(false);
                            scheduleRecognition(performed ? 650 : 1100);
                        } else if (backgroundListening && !spoken.isEmpty() && (continuousCommands || wake)) {
                            wakeNotificationShown = true;
                            stopBackgroundRecognition();
                            assistantSessionRequested = JarvisVoiceInteractionService.requestSession(spoken);
                            updateNotification(true);
                            if (!assistantSessionRequested) {
                                // Keep listening safely; the notification remains available
                                // as a manual fallback when Android has not selected JARVIS.
                                wakeNotificationShown = false;
                                scheduleRecognition(1200);
                            }
                        } else {
                            scheduleRecognition(700);
                        }
                    }
                    @Override public void onPartialResults(android.os.Bundle partialResults) {}
                    @Override public void onEvent(int eventType, android.os.Bundle params) {}
                });
            }
            SharedPreferences prefs = getSharedPreferences("solid_memory", MODE_PRIVATE);
            String language = prefs.getString("voice_language", "hi-IN");
            Intent speech = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            speech.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            speech.putExtra(RecognizerIntent.EXTRA_LANGUAGE, language);
            speech.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, language);
            speech.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false);
            speech.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
            recognitionRunning = true;
            recognizer.startListening(speech);
        } catch (Exception ignored) {
            recognitionRunning = false;
            scheduleRecognition(1500);
        }
    }

    // Match direction and swipe words in either order, including common Hindi speech variants.
    private String detectSwipeDirection(String spoken) {
        if (spoken == null || spoken.isEmpty()) return null;
        boolean scrollCommand = spoken.contains("स्वाइप") || spoken.contains("स्क्रॉल")
                || spoken.contains("स्क्रोल") || spoken.contains("scroll")
                || spoken.contains("swipe");
        if (!scrollCommand) return null;

        // Direction may be spoken before or after "scroll". If omitted, scroll down.
        if (spoken.contains("ऊपर") || spoken.contains("up")) return "up";
        if (spoken.contains("नीचे") || spoken.contains("down")) return "down";
        if (spoken.contains("बाएँ") || spoken.contains("बायें")
                || spoken.contains("बाएं") || spoken.contains("left")) return "left";
        if (spoken.contains("दाएँ") || spoken.contains("दायें")
                || spoken.contains("दाएं") || spoken.contains("right")) return "right";
        return "down";
    }

    private void resetRecognizerAfterError() {
        // Xiaomi/Android speech engines can leave a recognizer stuck after an error.
        // Recreate it before retrying instead of repeatedly restarting the same instance.
        if (recognizer != null) {
            try { recognizer.cancel(); } catch (Exception ignored) {}
            try { recognizer.destroy(); } catch (Exception ignored) {}
            recognizer = null;
        }
    }

    private void stopBackgroundRecognition() {
        if (restartRunnable != null) handler.removeCallbacks(restartRunnable);
        restartRunnable = null;
        recognitionRunning = false;
        if (recognizer != null) {
            try { recognizer.cancel(); } catch (Exception ignored) {}
            try { recognizer.destroy(); } catch (Exception ignored) {}
            recognizer = null;
        }
    }

    @Override public void onTaskRemoved(Intent rootIntent) {
        // Do not try to defeat Android's task/force-stop controls.
        super.onTaskRemoved(rootIntent);
    }

    @Override public void onDestroy() {
        backgroundListening = false;
        stopBackgroundRecognition();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
