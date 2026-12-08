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
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import org.json.JSONObject;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.BufferedReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import com.openwakeword.OpenWakeWord;

import java.util.ArrayList;
import java.util.Locale;

/**
 * Background voice owner. While asleep, a local on-device Hey Jarvis detector
 * owns the microphone. After activation, SpeechRecognizer handles user commands.
 */
public class WakeListeningService extends Service {
    public static final String ACTION_START = "com.suraj.solidai.voice.START";
    public static final String ACTION_LISTEN_BACKGROUND = "com.suraj.solidai.voice.BACKGROUND";
    public static final String ACTION_PAUSE_BACKGROUND = "com.suraj.solidai.voice.PAUSE";
    public static final String ACTION_STOP = "com.suraj.solidai.voice.STOP";

    private static final String CHANNEL_ID = "jarvis_voice_session";
    private static final int NOTIFICATION_ID = 4102;
    private static final float WAKE_THRESHOLD = 0.45f;
    private static final String AI_API_URL = "https://solid-ai-api.surajstarff.workers.dev/api/chat";
    private final ExecutorService answerExecutor = Executors.newSingleThreadExecutor();
    private TextToSpeech backgroundTts;
    private boolean ttsReady = false;
    private volatile String latestReply = "";

    private final Handler handler = new Handler(Looper.getMainLooper());
    private SpeechRecognizer recognizer;
    private OpenWakeWord wakeWordDetector;
    private boolean backgroundListening = false;
    private boolean commandMode = false;
    private boolean recognitionRunning = false;
    private boolean wakeNotificationShown = false;
    private boolean assistantSessionRequested = false;
    private boolean wakeDetectorReady = false;
    private Runnable restartRunnable;

    @Override public void onCreate() {
        super.onCreate();
        backgroundTts = new TextToSpeech(getApplicationContext(), status -> {
            if (status == TextToSpeech.SUCCESS) {
                int result = backgroundTts.setLanguage(new Locale("hi", "IN"));
                ttsReady = result != TextToSpeech.LANG_MISSING_DATA && result != TextToSpeech.LANG_NOT_SUPPORTED;
            }
        });
        if (backgroundTts != null) {
            backgroundTts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override public void onStart(String utteranceId) {}
                @Override public void onDone(String utteranceId) {
                    handler.post(() -> {
                        if (backgroundListening && commandMode && !wakeNotificationShown) {
                            scheduleRecognition(350);
                        }
                    });
                }
                @Override public void onError(String utteranceId) {
                    handler.post(() -> {
                        if (backgroundListening && commandMode && !wakeNotificationShown) {
                            scheduleRecognition(700);
                        }
                    });
                }
            });
        }
        createChannel();
        startForeground(NOTIFICATION_ID, buildNotification(false));
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "JARVIS voice session", NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("JARVIS का माइक्रोफोन मोड चालू होने पर यह सूचना दिखती है");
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
            backgroundListening = false;
            commandMode = false;
            stopAllAudio();
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        }

        if (ACTION_PAUSE_BACKGROUND.equals(action)) {
            backgroundListening = false;
            commandMode = false;
            stopAllAudio();
            updateNotification(false);
            return START_STICKY;
        }

        if (ACTION_LISTEN_BACKGROUND.equals(action) || intent == null) {
            if (!hasMicrophonePermission()) {
                backgroundListening = false;
                commandMode = false;
                stopAllAudio();
                updateNotification(false);
                return START_STICKY;
            }
            backgroundListening = true;
            wakeNotificationShown = false;
            assistantSessionRequested = false;
            boolean continueCommands = getSharedPreferences("solid_memory", MODE_PRIVATE)
                    .getBoolean("continuous_command_mode", false);
            if (continueCommands) {
                commandMode = true;
                stopWakeWordDetection();
                scheduleRecognition(350);
            } else {
                commandMode = false;
                startWakeWordDetection();
            }
            updateNotification(false);
            return START_STICKY;
        }

        // ACTION_START only creates the foreground service while the Activity is
        // visible. MainActivity owns the microphone until it moves to background.
        updateNotification(false);
        return START_STICKY;
    }

    private boolean hasMicrophonePermission() {
        return checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED;
    }

    private Notification buildNotification(boolean woke) {
        Intent openApp = new Intent(this, MainActivity.class);
        openApp.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent contentIntent = PendingIntent.getActivity(this, 4102, openApp, flags);

        String state = !backgroundListening
                ? "ऐप खुला होने पर JARVIS सुनता है"
                : (commandMode
                    ? "JARVIS चालू है — अगली कमांड सुन रहा है"
                    : (wakeDetectorReady
                        ? "Hey JARVIS wake word सुन रहा है"
                        : "Wake-word engine शुरू नहीं हुआ — माइक्रोफोन/सेवा जाँचें"));

        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL_ID) : new Notification.Builder(this);
        builder.setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle(woke ? "JARVIS सक्रिय हो गया" : "JARVIS voice mode")
                .setContentText(latestReply.isEmpty() ? state : latestReply)
                .setContentIntent(contentIntent)
                .setOngoing(true)
                .setCategory(Notification.CATEGORY_SERVICE);
        return builder.build();
    }

    private void updateNotification(boolean woke) {
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager != null) manager.notify(NOTIFICATION_ID, buildNotification(woke));
    }

    /** Starts local wake detection; no network speech service is used in sleep mode. */
    private void startWakeWordDetection() {
        if (!backgroundListening || !hasMicrophonePermission() || commandMode) return;
        stopBackgroundRecognition();
        stopWakeWordDetection();
        wakeDetectorReady = false;
        try {
            wakeWordDetector = new OpenWakeWord.Builder(getApplicationContext())
                    .setModel(OpenWakeWord.BuiltInModel.HEY_JARVIS)
                    .setThreshold(WAKE_THRESHOLD)
                    .setDebounceMs(1800L)
                    .build();
            wakeWordDetector.start(score -> {
                if (score >= WAKE_THRESHOLD && backgroundListening && !commandMode) {
                    onWakeWordDetected();
                }
            });
            wakeDetectorReady = true;
            updateNotification(false);
        } catch (Exception e) {
            stopWakeWordDetection();
            wakeDetectorReady = false;
            updateNotification(false);
            // Do not silently fall back to continuous SpeechRecognizer wake detection.
            // The notification now reports that local wake detection did not start.
        }
    }

    private void onWakeWordDetected() {
        if (!backgroundListening || commandMode) return;
        commandMode = true;
        wakeNotificationShown = false;
        getSharedPreferences("solid_memory", MODE_PRIVATE).edit()
                .putBoolean("voice_enabled", true)
                .putBoolean("continuous_command_mode", true).apply();
        stopWakeWordDetection();
        updateNotification(true);
        scheduleRecognition(300);
    }

    private void stopWakeWordDetection() {
        wakeDetectorReady = false;
        if (wakeWordDetector != null) {
            try { wakeWordDetector.stop(); } catch (Exception ignored) {}
            try { wakeWordDetector.release(); } catch (Exception ignored) {}
            wakeWordDetector = null;
        }
    }

    private void stopAllAudio() {
        if (restartRunnable != null) handler.removeCallbacks(restartRunnable);
        restartRunnable = null;
        stopBackgroundRecognition();
        stopWakeWordDetection();
    }

    private void scheduleRecognition(long delay) {
        if (!backgroundListening || !commandMode || wakeNotificationShown) return;
        if (restartRunnable != null) handler.removeCallbacks(restartRunnable);
        restartRunnable = () -> {
            restartRunnable = null;
            beginRecognition();
        };
        handler.postDelayed(restartRunnable, delay);
    }

    private void beginRecognition() {
        if (!backgroundListening || !commandMode || recognitionRunning
                || !hasMicrophonePermission()) return;
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            scheduleRecognition(1800);
            return;
        }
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
                    @Override public void onEndOfSpeech() {}
                    @Override public void onError(int error) {
                        recognitionRunning = false;
                        // SpeechRecognizer ends this utterance itself. Keep the recognizer
                        // instance alive and reuse it; destroying/recreating it on every
                        // result/error caused unnecessary microphone hand-off churn.
                        if (commandMode) {
                            scheduleRecognition(error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY
                                    ? 1800 : 1100);
                        }
                    }
                    @Override public void onResults(android.os.Bundle results) {
                        recognitionRunning = false;
                        // Reuse the same recognizer for the next utterance instead of
                        // repeatedly tearing down and recreating the microphone client.
                        ArrayList<String> matches = results.getStringArrayList(
                                SpeechRecognizer.RESULTS_RECOGNITION);
                        String spoken = matches == null || matches.isEmpty() ? ""
                                : matches.get(0).trim().toLowerCase(Locale.ROOT);

                        SharedPreferences prefs = getSharedPreferences("solid_memory", MODE_PRIVATE);
                        boolean sleepCommand = spoken.contains("बंद हो जाओ")
                                || spoken.contains("अब बंद हो")
                                || spoken.contains("सुनना बंद")
                                || spoken.contains("सो जाओ")
                                || spoken.contains("stop listening")
                                || spoken.contains("go to sleep")
                                || spoken.equals("sleep");

                        if (backgroundListening && commandMode && sleepCommand) {
                            prefs.edit().putBoolean("voice_enabled", true)
                                    .putBoolean("continuous_command_mode", false).apply();
                            commandMode = false;
                            wakeNotificationShown = false;
                            assistantSessionRequested = false;
                            stopBackgroundRecognition();
                            updateNotification(false);
                            startWakeWordDetection();
                            return;
                        }

                        String gesture = detectSwipeDirection(spoken);
                        String clickTarget = extractClickTarget(spoken);
                        if (backgroundListening && commandMode && gesture != null) {
                            boolean performed = JarvisAccessibilityService.scrollOrSwipe(gesture);
                            deliverReply(performed ? "स्क्रॉल कमांड भेज दी है।" : "स्क्रॉल नहीं हो सका। सक्रिय ऐप की स्क्रीन या Accessibility अनुमति जाँचें।");
                        } else if (backgroundListening && commandMode && clickTarget != null) {
                            // Tap the currently visible app directly. Do not open JARVIS
                            // over WhatsApp first, or the accessibility target would change.
                            boolean performed = JarvisAccessibilityService.clickVisibleText(clickTarget);
                            wakeNotificationShown = false;
                            deliverReply(performed ? clickTarget + " पर टैप कमांड भेज दी है।" : clickTarget + " नाम का क्लिक करने योग्य विकल्प स्क्रीन पर नहीं मिला।");
                        } else if (backgroundListening && commandMode && !spoken.isEmpty()) {
                            // Keep the current app in front: answer questions from this service.
                            wakeNotificationShown = true;
                            stopBackgroundRecognition();
                            answerInBackground(spoken);
                        } else if (backgroundListening && commandMode) {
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
            speech.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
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

    private void deliverReply(String message) {
        latestReply = message;
        updateNotification(false);
        if (ttsReady && backgroundTts != null) {
            String utteranceId = "jarvis_reply_" + System.currentTimeMillis();
            int result = backgroundTts.speak(message, TextToSpeech.QUEUE_FLUSH, null, utteranceId);
            if (result == TextToSpeech.ERROR && backgroundListening && commandMode) {
                scheduleRecognition(700);
            }
        } else if (backgroundListening && commandMode) {
            scheduleRecognition(700);
        }
    }

    private void answerInBackground(String question) {
        latestReply = "JARVIS जवाब तैयार कर रहा है…";
        updateNotification(true);
        answerExecutor.execute(() -> {
            String answer;
            HttpURLConnection connection = null;
            try {
                connection = (HttpURLConnection) new URL(AI_API_URL).openConnection();
                connection.setRequestMethod("POST");
                connection.setConnectTimeout(15000);
                connection.setReadTimeout(30000);
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
                JSONObject payload = new JSONObject();
                payload.put("message", "आप JARVIS हैं। उपयोगकर्ता के सवाल का सीधा, संक्षिप्त और हिंदी-प्रथम जवाब दें: " + question);
                try (OutputStream output = connection.getOutputStream()) {
                    output.write(payload.toString().getBytes("UTF-8"));
                }
                int code = connection.getResponseCode();
                InputStream stream = code >= 200 && code < 300 ? connection.getInputStream() : connection.getErrorStream();
                if (stream == null) throw new Exception("सर्वर से जवाब नहीं मिला");
                StringBuilder response = new StringBuilder();
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, "UTF-8"))) {
                    String line;
                    while ((line = reader.readLine()) != null) response.append(line);
                }
                JSONObject result = new JSONObject(response.toString());
                answer = code >= 200 && code < 300 && result.optBoolean("ok", false)
                        ? result.optString("reply", "").trim()
                        : "अभी जवाब नहीं मिल पाया। इंटरनेट या AI सर्वर जाँचें।";
                if (answer.isEmpty()) answer = "मुझे अभी कोई जवाब नहीं मिला।";
            } catch (Exception error) {
                answer = "अभी AI से जवाब नहीं मिल पाया। इंटरनेट कनेक्शन जाँचें।";
            } finally {
                if (connection != null) connection.disconnect();
            }
            final String finalAnswer = answer;
            handler.post(() -> {
                wakeNotificationShown = false;
                deliverReply(finalAnswer);
            });
        });
    }

    private String detectSwipeDirection(String spoken) {
        if (spoken == null || spoken.isEmpty()) return null;
        boolean scrollCommand = spoken.contains("स्वाइप") || spoken.contains("स्क्रॉल")
                || spoken.contains("स्क्रोल") || spoken.contains("scroll")
                || spoken.contains("swipe");
        if (!scrollCommand) return null;
        if (spoken.contains("ऊपर") || spoken.contains("up")) return "up";
        if (spoken.contains("नीचे") || spoken.contains("down")) return "down";
        if (spoken.contains("बाएँ") || spoken.contains("बायें")
                || spoken.contains("बाएं") || spoken.contains("left")) return "left";
        if (spoken.contains("दाएँ") || spoken.contains("दायें")
                || spoken.contains("दाएं") || spoken.contains("right")) return "right";
        return "down";
    }

    private String extractClickTarget(String spoken) {
        if (spoken == null || spoken.trim().isEmpty()) return null;
        String value = spoken.trim();
        java.util.regex.Matcher suffix = java.util.regex.Pattern.compile(
                "^(?:इस स्क्रीन पर\\s*)?(.+?)\\s*(?:पर\\s*)?(?:क्लिक करो|क्लिक करें|क्लिक|दबाओ|दबा दो|दबाएँ|दबाइए|प्रेस करो|प्रेस|click|tap|press)(?:\\s*करो|\\s*करें)?$",
                java.util.regex.Pattern.CASE_INSENSITIVE).matcher(value);
        java.util.regex.Matcher prefix = java.util.regex.Pattern.compile(
                "^(?:click|tap|press)\\s+(.+?)$", java.util.regex.Pattern.CASE_INSENSITIVE).matcher(value);
        if (suffix.matches()) return suffix.group(1).trim();
        if (prefix.matches()) return prefix.group(1).trim();
        return null;
    }

    private void resetRecognizerAfterError() {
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
        // Android task and force-stop controls remain under the user's control.
        super.onTaskRemoved(rootIntent);
    }

    @Override public void onDestroy() {
        backgroundListening = false;
        commandMode = false;
        stopAllAudio();
        answerExecutor.shutdownNow();
        if (backgroundTts != null) {
            backgroundTts.stop();
            backgroundTts.shutdown();
            backgroundTts = null;
        }
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
