package com.suraj.solidai;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.media.AudioManager;
import android.hardware.camera2.CameraManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** The only JARVIS microphone owner. One AudioRecord feeds VAD and Whisper. */
public class WakeListeningService extends Service {
    public static final String ACTION_START = "com.suraj.solidai.voice.START";
    public static final String ACTION_LISTEN_BACKGROUND = "com.suraj.solidai.voice.BACKGROUND";
    public static final String ACTION_PAUSE_BACKGROUND = "com.suraj.solidai.voice.PAUSE";
    public static final String ACTION_STOP = "com.suraj.solidai.voice.STOP";
    public static final String ACTION_TRANSCRIPT = "com.suraj.solidai.voice.TRANSCRIPT";
    public static final String ACTION_REPLY = "com.suraj.solidai.voice.REPLY";
    public static final String ACTION_STATUS = "com.suraj.solidai.voice.STATUS";
    public static final String ACTION_SPEECH_START = "com.suraj.solidai.voice.SPEECH_START";
    public static final String ACTION_SPEECH_END = "com.suraj.solidai.voice.SPEECH_END";

    private static final String CHANNEL_ID = "jarvis_voice_session";
    private static final int NOTIFICATION_ID = 4102;
    private static final String AI_API_URL =
            "https://solid-ai-api.surajstarff.workers.dev/api/chat";

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService answerExecutor = Executors.newSingleThreadExecutor();
    private ContinuousAudioEngine audioEngine;
    private PowerManager.WakeLock cpuWakeLock;
    private TextToSpeech backgroundTts;
    private boolean ttsReady = false;
    private volatile boolean backgroundListening = false;
    private volatile boolean commandMode = false;
    private volatile boolean replySpeaking = false;
    private volatile String latestReply = "";
    private Runnable engineRetry;

    @Override public void onCreate() {
        super.onCreate();
        createChannel();
        startVoiceForeground();
        backgroundTts = new TextToSpeech(getApplicationContext(), status -> {
            if (status == TextToSpeech.SUCCESS && backgroundTts != null) {
                int result = backgroundTts.setLanguage(new Locale("hi", "IN"));
                ttsReady = result != TextToSpeech.LANG_MISSING_DATA
                        && result != TextToSpeech.LANG_NOT_SUPPORTED;
            }
        });
        if (backgroundTts != null) {
            backgroundTts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override public void onStart(String utteranceId) {
                    replySpeaking = true;
                    ContinuousAudioEngine engine = audioEngine;
                    if (engine != null) engine.setSpeaking(true);
                }
                @Override public void onDone(String utteranceId) {
                    handler.post(() -> {
                        replySpeaking = false;
                        ContinuousAudioEngine engine = audioEngine;
                        if (engine != null) engine.setSpeaking(false);
                        updateNotification(false);
                    });
                }
                @Override public void onError(String utteranceId) {
                    handler.post(() -> {
                        replySpeaking = false;
                        ContinuousAudioEngine engine = audioEngine;
                        if (engine != null) engine.setSpeaking(false);
                        updateNotification(false);
                    });
                }
            });
        }
    }

    private void startVoiceForeground() {
        Notification notification = buildNotification(false);
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "JARVIS voice session", NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("JARVIS माइक्रोफोन सेवा की स्थिति");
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
            stopAudioEngine();
            releaseCpuWakeLock();
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        }
        if (ACTION_SPEECH_START.equals(action)) {
            replySpeaking = true;
            if (audioEngine != null) audioEngine.setSpeaking(true);
            return START_STICKY;
        }
        if (ACTION_SPEECH_END.equals(action)) {
            replySpeaking = false;
            if (audioEngine != null) audioEngine.setSpeaking(false);
            return START_STICKY;
        }
        if (ACTION_PAUSE_BACKGROUND.equals(action)) {
            backgroundListening = false;
            commandMode = false;
            getSharedPreferences("solid_memory", MODE_PRIVATE).edit()
                    .putBoolean("continuous_command_mode", false).apply();
            stopAudioEngine();
            releaseCpuWakeLock();
            updateNotification(false);
            return START_NOT_STICKY;
        }
        if (ACTION_START.equals(action) || ACTION_LISTEN_BACKGROUND.equals(action) || intent == null) {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                    != PackageManager.PERMISSION_GRANTED) {
                backgroundListening = false;
                stopAudioEngine();
                releaseCpuWakeLock();
                reportError("JAR-006", "MIC_PERMISSION", "माइक्रोफोन अनुमति बंद है। Android Settings में JARVIS को माइक्रोफोन अनुमति दें।", "");
                return START_NOT_STICKY;
            }
            backgroundListening = true;
            commandMode = getSharedPreferences("solid_memory", MODE_PRIVATE)
                    .getBoolean("continuous_command_mode", false);
            acquireCpuWakeLock();
            startAudioEngine();
            updateNotification(false);
            return START_STICKY;
        }
        updateNotification(false);
        return START_STICKY;
    }

    private void acquireCpuWakeLock() {
        try {
            PowerManager power = (PowerManager) getSystemService(POWER_SERVICE);
            if (power == null) return;
            if (cpuWakeLock == null) {
                cpuWakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,
                        "JARVIS:ContinuousVoice");
                cpuWakeLock.setReferenceCounted(false);
            }
            if (!cpuWakeLock.isHeld()) cpuWakeLock.acquire();
        } catch (Exception ignored) {}
    }

    private void releaseCpuWakeLock() {
        try {
            if (cpuWakeLock != null && cpuWakeLock.isHeld()) cpuWakeLock.release();
        } catch (Exception ignored) {}
    }

    private void startAudioEngine() {
        if (!backgroundListening) return;
        if (audioEngine != null && audioEngine.isRunning()) return;
        if (engineRetry != null) handler.removeCallbacks(engineRetry);
        audioEngine = new ContinuousAudioEngine(this, new ContinuousAudioEngine.Listener() {
            @Override public void onReady() {
                if (!backgroundListening) return;
                ContinuousAudioEngine readyEngine = audioEngine;
                if (replySpeaking && readyEngine != null) readyEngine.setSpeaking(true);
                updateNotification(false);
                latestReply = "JARVIS तैयार है — “Hey JARVIS” कहें";
                broadcast(ACTION_STATUS, "सुन रहा हूँ — “Hey JARVIS” कहें");
                updateNotification(false);
            }
            @Override public void onModelDownload(String message) {
                latestReply = message;
                broadcast(ACTION_STATUS, message);
                updateNotification(false);
            }
            @Override public void onTranscript(String text) {
                handleTranscript(text);
            }
            @Override public void onError(String message) {
                String visible = message == null || message.trim().isEmpty()
                        ? "JARVIS शुरू नहीं हो पाया।" : message;
                reportError("JAR-001", "VOICE_ENGINE", visible, "");
                updateNotification(false);
                if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                        != PackageManager.PERMISSION_GRANTED) {
                    backgroundListening = false;
                    stopAudioEngine();
                    releaseCpuWakeLock();
                } else if (audioEngine == null || !audioEngine.isCapturing()) {
                    scheduleEngineRetry(visible);
                }
            }
        });
        audioEngine.start();
    }

    private void scheduleEngineRetry(String cause) {
        if (!backgroundListening || engineRetry != null) return;
        String detail = (cause == null || cause.trim().isEmpty())
                ? "शुरू होने का कारण उपलब्ध नहीं है।" : cause.trim();
        latestReply = detail + " — 5 सेकंड में दोबारा कोशिश होगी…";
        broadcast(ACTION_STATUS, latestReply);
        updateNotification(false);
        engineRetry = () -> {
            engineRetry = null;
            stopAudioEngine();
            if (backgroundListening) startAudioEngine();
        };
        handler.postDelayed(engineRetry, 5000);
    }

    private void stopAudioEngine() {
        if (engineRetry != null) handler.removeCallbacks(engineRetry);
        engineRetry = null;
        ContinuousAudioEngine engine = audioEngine;
        audioEngine = null;
        if (engine != null) engine.shutdown();
    }

    private void handleTranscript(String rawText) {
        if (!backgroundListening || rawText == null) return;
        String spoken = normalizeKnownSpeechTerms(rawText.trim());
        if (spoken.isEmpty()) return;
        String normalized = spoken.toLowerCase(Locale.ROOT);
        if (!commandMode) {
            if (!containsWakeWord(normalized)) return;
            broadcast(ACTION_TRANSCRIPT, spoken);
            commandMode = true;
            getSharedPreferences("solid_memory", MODE_PRIVATE).edit()
                    .putBoolean("voice_enabled", true)
                    .putBoolean("continuous_command_mode", true).apply();
            String firstCommand = removeWakeWord(spoken).trim();
            latestReply = "जी, सुन रहा हूँ।";
            updateNotification(true);
            if (firstCommand.isEmpty()) {
                deliverReply("जी, बताइए।");
                return;
            }
            spoken = firstCommand;
            normalized = spoken.toLowerCase(Locale.ROOT);
        }

        // Hindi-first mode: do not send unrelated Latin-script ASR hallucinations
        // to the AI as if they were the user's actual question.
        if (!looksLikeHindiOrKnownVoiceCommand(normalized)) {
            broadcast(ACTION_TRANSCRIPT, spoken);
            deliverReply("माफ़ कीजिए, आवाज़ साफ़ समझ नहीं आई। कृपया वही बात एक बार फिर बोलिए।");
            return;
        }

        // Do not turn every VAD/Whisper fragment into an AI question. Background
        // noise can be decoded as a fluent but unrelated sentence (for example,
        // an English phrase while the user spoke a Hindi app command). Only
        // forward a transcript after it resembles a supported command or request.
        if (!isLikelyUserRequest(normalized)) {
            if (looksLikeUnimplementedFeature(normalized)) {
                reportError("JAR-404", "COMMAND_ROUTER", "इस फोन-कंट्रोल फीचर का कोड अभी ऐप में लागू नहीं है।", spoken);
            } else {
                // Do not reject a non-empty recognized utterance just because it
                // is not in the small Hindi/English keyword list. Send ordinary
                // questions and unfamiliar phrasing to the AI fallback.
                broadcast(ACTION_TRANSCRIPT, spoken);
                answerInBackground(spoken);
            }
            return;
        }
        broadcast(ACTION_TRANSCRIPT, spoken);

        if (dispatchPhoneFeature(spoken, normalized)) return;

        if (JarvisIntentClassifier.classify(normalized) == JarvisIntentClassifier.Intent.SLEEP) {
            commandMode = false;
            getSharedPreferences("solid_memory", MODE_PRIVATE).edit()
                    .putBoolean("voice_enabled", true)
                    .putBoolean("continuous_command_mode", false).apply();
            deliverReply("ठीक है। कमांड मोड बंद है। “Hey JARVIS” कहकर फिर बुलाइए।");
            updateNotification(false);
            return;
        }

        if (JarvisIntentClassifier.classify(normalized) == JarvisIntentClassifier.Intent.READ_SCREEN) {
            if (!JarvisAccessibilityService.isConnected()) {
                reportError("JAR-009", "ACCESSIBILITY", "स्क्रीन पढ़ने की Accessibility अनुमति बंद है।", spoken);
            } else {
                String visibleText = JarvisAccessibilityService.readVisibleScreenText();
                if (visibleText.isEmpty()) reportError("JAR-011", "READ_SCREEN", "इस स्क्रीन से पढ़ने योग्य टेक्स्ट नहीं मिला।", spoken);
                else deliverReply("स्क्रीन पर लिखा है: " + visibleText);
            }
            return;
        }

        if (JarvisIntentClassifier.classify(normalized) == JarvisIntentClassifier.Intent.BLUETOOTH_SETTINGS) {
            openBluetoothSettings();
            return;
        }

        String gesture = JarvisIntentClassifier.classify(normalized) == JarvisIntentClassifier.Intent.SCROLL
                ? detectSwipeDirection(normalized) : null;
        if (gesture != null) {
            if (!JarvisAccessibilityService.isConnected()) {
                reportError("JAR-009", "ACCESSIBILITY", "फोन स्क्रॉल करने की Accessibility अनुमति बंद है।", spoken);
            } else {
                boolean sent = JarvisAccessibilityService.scrollOrSwipe(gesture);
                if (sent) deliverReply("स्क्रॉल कमांड भेज दी है।");
                else reportError("JAR-011", "SCROLL", "इस स्क्रीन पर स्क्रॉल क्रिया पूरी नहीं हुई।", spoken);
            }
            return;
        }

        String clickTarget = JarvisIntentClassifier.classify(normalized) == JarvisIntentClassifier.Intent.CLICK
                ? extractClickTarget(spoken) : null;
        if (clickTarget != null) {
            if (!JarvisAccessibilityService.isConnected()) {
                reportError("JAR-009", "ACCESSIBILITY", "स्क्रीन पर टैप करने की Accessibility अनुमति बंद है।", spoken);
            } else {
                boolean sent = JarvisAccessibilityService.clickVisibleText(clickTarget);
                if (sent) deliverReply(clickTarget + " पर टैप कर दिया।");
                else reportError("JAR-011", "CLICK", "माँगा गया स्पष्ट और सुरक्षित बटन स्क्रीन पर नहीं मिला।", spoken);
            }
            return;
        }

        boolean looksLikeAppLaunch = normalized.matches("(?s).*(खोल|ओपन|open|launch|start|run|चलाओ|चला\\s*दो|चालू|शुरू|स्टार्ट).*");
        if ((JarvisIntentClassifier.classify(normalized) == JarvisIntentClassifier.Intent.OPEN_APP
                || looksLikeAppLaunch) && tryOpenApp(spoken)) return;
        answerInBackground(spoken);
    }

    /**
     * Direct, permission-aware Android actions. Actions that Android restricts
     * (notably Wi-Fi toggling) open the relevant system panel instead.
     * Messaging and calling only open the system composer/dialer; they never
     * send or place a call silently.
     */
    private boolean dispatchPhoneFeature(String spoken, String normalized) {
        String q = normalized == null ? "" : normalized.toLowerCase(Locale.ROOT);
        boolean torch = q.matches("(?s).*(टॉर्च|torch|flashlight|फ्लैशलाइट).*");
        if (torch) {
            boolean turnOn = q.matches("(?s).*(चालू|ऑन|on|जला).*");
            boolean turnOff = q.matches("(?s).*(बंद|ऑफ|off).*");
            if (!turnOn && !turnOff) {
                deliverReply("टॉर्च चालू या बंद—क्या करना है?");
                return true;
            }
            if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                reportError("JAR-006", "TORCH_PERMISSION", "टॉर्च के लिए JARVIS को कैमरा अनुमति चाहिए।", spoken);
                return true;
            }
            try {
                CameraManager camera = (CameraManager) getSystemService(CAMERA_SERVICE);
                if (camera == null) throw new IllegalStateException("Camera सेवा उपलब्ध नहीं है");
                String selected = null;
                for (String id : camera.getCameraIdList()) {
                    android.hardware.camera2.CameraCharacteristics chars =
                            camera.getCameraCharacteristics(id);
                    Boolean flash = chars.get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE);
                    Integer facing = chars.get(android.hardware.camera2.CameraCharacteristics.LENS_FACING);
                    if (Boolean.TRUE.equals(flash)
                            && (facing == null || facing == android.hardware.camera2.CameraCharacteristics.LENS_FACING_BACK)) {
                        selected = id; break;
                    }
                }
                if (selected == null) {
                    reportError("JAR-011", "TORCH", "इस फोन के कैमरे में टॉर्च उपलब्ध नहीं मिली।", spoken);
                } else {
                    camera.setTorchMode(selected, turnOn);
                    deliverReply(turnOn ? "टॉर्च चालू कर दी।" : "टॉर्च बंद कर दी।");
                }
            } catch (Exception e) {
                reportError("JAR-011", "TORCH", "Android टॉर्च नियंत्रित नहीं कर पाया: " + safeMessage(e), spoken);
            }
            return true;
        }

        boolean volume = q.matches("(?s).*(आवाज़|आवाज|वॉल्यूम|volume|ध्वनि|साउंड|sound).*");
        if (volume) {
            AudioManager audio = (AudioManager) getSystemService(AUDIO_SERVICE);
            if (audio == null) {
                reportError("JAR-011", "VOLUME", "Android की ऑडियो सेवा उपलब्ध नहीं है।", spoken);
                return true;
            }
            if (q.matches("(?s).*(बढ़ा|बढ़ा|तेज|ऊपर|increase|up|raise).*")) {
                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI);
                deliverReply("मीडिया आवाज़ बढ़ा दी।");
            } else if (q.matches("(?s).*(कम|घटा|नीचे|धीमा|decrease|down|lower).*")) {
                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI);
                deliverReply("मीडिया आवाज़ कम कर दी।");
            } else if (q.matches("(?s).*(म्यूट|mute|बंद).*")) {
                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI);
                deliverReply("मीडिया आवाज़ म्यूट कर दी।");
            } else if (q.matches("(?s).*(अनम्यूट|unmute|चालू).*")) {
                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, AudioManager.FLAG_SHOW_UI);
                deliverReply("मीडिया आवाज़ अनम्यूट कर दी।");
            } else {
                deliverReply("आवाज़ बढ़ाने, कम करने या म्यूट करने के लिए कहिए।");
            }
            return true;
        }

        if (q.matches("(?s).*(वाई.?फाई|wi.?fi|wifi).*")
                && q.matches("(?s).*(खोल|सेटिंग|चालू|बंद|ऑन|ऑफ|open|on|off|enable|disable).*")) {
            try {
                Intent settings = new Intent(android.provider.Settings.ACTION_WIFI_SETTINGS);
                settings.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(settings);
                deliverReply("Wi-Fi सेटिंग खोल दी है। Android सुरक्षा के कारण यहाँ से स्विच खुद नहीं बदल सकता; आप वहाँ चालू या बंद कर सकते हैं।");
            } catch (Exception e) {
                reportError("JAR-011", "WIFI_SETTINGS", "Wi-Fi सेटिंग नहीं खुल सकी: " + safeMessage(e), spoken);
            }
            return true;
        }

        if (q.matches("(?s).*(कैमरा|camera|फोटो खींच|तस्वीर खींच).*")
                && q.matches("(?s).*(खोल|ओपन|open|शुरू|चालू|खींच|ले लो|take).*")) {
            try {
                Intent camera = new Intent("android.media.action.IMAGE_CAPTURE");
                camera.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                if (camera.resolveActivity(getPackageManager()) == null) {
                    reportError("JAR-004", "CAMERA_APP", "इस फोन में कैमरा ऐप उपलब्ध नहीं मिला।", spoken);
                } else {
                    startActivity(camera);
                    deliverReply("कैमरा खोल रहा हूँ। फोटो लेने से पहले आप स्क्रीन पर पुष्टि करें।");
                }
            } catch (Exception e) {
                reportError("JAR-005", "CAMERA_APP", "कैमरा ऐप नहीं खुल सका: " + safeMessage(e), spoken);
            }
            return true;
        }

        if (q.matches("(?s).*(कॉल|फोन लगाओ|call|dial).*")) {
            try {
                Intent dial = new Intent(Intent.ACTION_DIAL);
                dial.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(dial);
                deliverReply("फोन डायलर खोल दिया है। नंबर जाँचकर कॉल आप स्वयं शुरू करें।");
            } catch (Exception e) {
                reportError("JAR-005", "DIALER", "फोन डायलर नहीं खुल सका: " + safeMessage(e), spoken);
            }
            return true;
        }

        if (q.matches("(?s).*(मैसेज|संदेश|एसएमएस|sms|message).*")
                && q.matches("(?s).*(खोल|भेज|लिख|करो|open|send|write|compose).*")) {
            try {
                Intent sms = new Intent(Intent.ACTION_SENDTO, android.net.Uri.parse("smsto:"));
                sms.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(sms);
                deliverReply("मैसेज ऐप खोल दिया है। संदेश जाँचकर भेजने का बटन आप दबाएँ।");
            } catch (Exception e) {
                reportError("JAR-005", "MESSAGES", "मैसेज ऐप नहीं खुल सका: " + safeMessage(e), spoken);
            }
            return true;
        }
        return false;
    }

    private String safeMessage(Exception error) {
        String message = error == null ? "" : error.getMessage();
        if (message == null || message.trim().isEmpty()) return "विवरण उपलब्ध नहीं है";
        return message.length() > 180 ? message.substring(0, 180) : message;
    }

    private boolean looksLikeHindiOrKnownVoiceCommand(String text) {
        if (text == null || text.trim().isEmpty()) return false;
        String value = text.toLowerCase(Locale.ROOT);
        if (value.matches("(?s).*[\\u0900-\\u097F].*")) return true;
        String known = " whatsapp youtube instagram facebook chrome jarvis open launch start stop turn on off what who where when why how tell please hello hi volume camera torch bluetooth wifi scroll swipe click tap press read screen time date weather search calculate translate ";
        String padded = " " + value.replaceAll("[^\\p{L}\\p{N}]+", " ") + " ";
        if (known.contains(" " + padded.trim() + " ")) return true;
        if (padded.matches("(?s).*( kya | kaun | kaise | kahan | kab | kyun | kyu | batao | bataiye | samjhao | khol | kholo | kholna | kholiye | chalao | karo | kar | hai | hain | ho | mera | meri | mujhe | tum | aap | naam | bhasha | upar | neeche | band | awaaz | samay | kitna | kitni | kitne | suno | dikhao ).*")) return true;
        for (String word : known.trim().split(" ")) {
            if (padded.contains(" " + word + " ")) return true;
        }
        return false;
    }

    private boolean isLikelyUserRequest(String text) {
        if (text == null) return false;
        String value = text.trim().toLowerCase(Locale.ROOT);
        if (value.isEmpty()) return false;

        // Known direct phone-control verbs and common short greetings.
        if (value.matches("(?s).*(खोल|ओपन|open|launch|start|run|चलाओ|चला\\s*दो|चालू|शुरू|स्टार्ट|बंद हो|सो जाओ|स्क्रीन पढ़|स्क्रीन पढ़|ब्लूटूथ|क्लिक|दबाओ|स्क्रॉल|स्वाइप).*")) return true;
        if (value.matches("(?s).*(नमस्ते|नमस्कार|हैलो|हेलो|hello|hi jarvis|hey jarvis|कैसे हो|how are you).*")) return true;

        // Only send likely questions/requests to the general AI endpoint.
        // This rejects fluent ASR hallucinations that are not user requests.
        return value.matches("(?s).*(क्या|क्यों|कैसे|कहाँ|कहां|कब|कौन|किसने|कितना|कितनी|कितने|बताओ|बताइए|समझाओ|समझाइए|खोजो|ढूँढो|ढूंढो|सर्च|गणना|जोड़ो|घटाओ|अनुवाद|मतलब|जानकारी|समाचार|मौसम|समय|तारीख|कौन सा|कौनसी|कौन-सा|मुझे बताओ|मुझे समझाओ|कर सकते हो|कर दो|करना है|चाहिए).*")
                || value.matches("(?s).*(\\b(what|who|where|when|why|how|which|whose|whom|tell me|explain|search|find|look up|calculate|translate|summarize|please|can you|could you|show me|open|launch|start|hello|hi)\\b).*")
                // Whisper may return Hindi speech in Latin letters, e.g. "tum kya-kya kar sakte ho".
                || value.matches("(?s).*(\\b(kya|kyun|kyu|kaise|kahan|kab|kaun|kisne|kitna|kitni|kitne|batao|bataiye|samjhao|samjhaiye|dhundo|dhoondo|suno|kar|sakte|sakta|sakti|ho|hai|hain)\\b).*")
                || value.endsWith("?");
    }

    /**
     * Correct common Hindi/English ASR spellings for app names before command
     * routing. This is a lightweight command vocabulary layer, not a claim that
     * the Whisper acoustic model itself has been retrained.
     */
    private String normalizeKnownSpeechTerms(String text) {
        if (text == null) return "";
        String value = text;
        value = value.replaceAll("(?i)\\b(what'?s\\s*app|whats\\s*app|what\\s*sapp|wats\\s*app|watsapp|whatsap|whatsup|watsup|vatsap)\\b", "WhatsApp");
        value = value.replaceAll("(व्हाट्स\\s*एप|व्हाट्स\\s*ऐप|व्हाट्स\\s*अप|वाट्स\\s*एप|वाट्स\\s*ऐप|वाट्स\\s*अप|वॉट्स\\s*ऐप|वॉट्सएप|वाट्सएप|वाट्सअप|व्हाटसएप|वाटसएप)", "WhatsApp");
        value = value.replaceAll("(?i)\\b(insta\\s*gram|instagram|insta\\b)\\b", "Instagram");
        value = value.replaceAll("(इंस्टा\\s*ग्राम|इंस्टाग्राम|इंस्टा)", "Instagram");
        value = value.replaceAll("(?i)\\b(you\\s*tube|youtube|youtub)\\b", "YouTube");
        value = value.replaceAll("(यू\\s*ट्यूब|यूट्यूब|यु\\s*ट्यूब|युट्यूब|यूटुब)", "YouTube");
        value = value.replaceAll("(?i)\\b(face\\s*book|facebook)\\b", "Facebook");
        value = value.replaceAll("(फेस\\s*बुक|फेसबुक)", "Facebook");
        value = value.replaceAll("(?i)\\b(google\\s*chrome|chrome)\\b", "Chrome");
        value = value.replaceAll("(गूगल\\s*क्रोम|क्रोम)", "Chrome");
        return value;
    }

    private boolean containsWakeWord(String text) {
        return text.contains("hey jarvis") || text.contains("jarvis")
                || text.contains("जार्विस") || text.contains("जर्विस")
                || text.contains("जारविस") || text.contains("जार्वीस");
    }

    private String removeWakeWord(String text) {
        return text.replaceAll("(?i)hey\\s+jarvis|jarvis", " ")
                .replace("हे जार्विस", " ").replace("जार्विस", " ")
                .replace("जर्विस", " ").replace("जारविस", " ")
                .replaceAll("^[\\s,，:;.!?।-]+|[\\s,，:;.!?।-]+$", "").trim();
    }

    private boolean isSleepCommand(String text) {
        return text.contains("बंद हो जाओ") || text.contains("अब बंद हो")
                || text.contains("सुनना बंद") || text.contains("सो जाओ")
                || text.contains("stop listening") || text.contains("go to sleep")
                || text.equals("sleep") || text.equals("stop");
    }


    private boolean isReadScreenCommand(String text) {
        return text.contains("स्क्रीन पढ़") || text.contains("स्क्रीन पढ़")
                || text.contains("यहां क्या लिखा") || text.contains("यहाँ क्या लिखा")
                || text.contains("यह क्या लिखा") || text.contains("लिखा हुआ पढ़")
                || text.contains("read screen") || text.contains("read this screen")
                || text.contains("what is written here");
    }

    private boolean isBluetoothCommand(String text) {
        boolean named = text.contains("bluetooth") || text.contains("ब्लूटूथ");
        boolean action = text.contains("चालू") || text.contains("बंद")
                || text.contains("सेटिंग") || text.contains("खोल")
                || text.contains("on") || text.contains("off")
                || text.contains("enable") || text.contains("disable")
                || text.contains("open");
        return named && action;
    }

    private void openBluetoothSettings() {
        try {
            Intent settings = new Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS);
            settings.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(settings);
            deliverReply("Bluetooth की सिस्टम सेटिंग खोल रहा हूँ। सुरक्षा के कारण इसे यहाँ से खुद चालू या बंद नहीं कर सकता; आप स्विच दबा सकते हैं।");
        } catch (Exception error) {
            reportError("JAR-011", "BLUETOOTH_SETTINGS", "Android Bluetooth सेटिंग स्क्रीन नहीं खुल सकी।", "");
        }
    }

    private String detectSwipeDirection(String spoken) {
        if (spoken == null) return null;
        boolean scroll = spoken.contains("स्वाइप") || spoken.contains("स्क्रॉल")
                || spoken.contains("स्क्रोल") || spoken.contains("scroll")
                || spoken.contains("swipe") || spoken.contains("नीचे करो")
                || spoken.contains("ऊपर करो") || spoken.contains("डाउन")
                || spoken.contains("अप") || spoken.contains("down")
                || spoken.contains("up");
        if (!scroll) return null;
        if (spoken.contains("ऊपर") || spoken.contains("up") || spoken.contains("अप")) return "up";
        if (spoken.contains("नीचे") || spoken.contains("down") || spoken.contains("डाउन")) return "down";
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
        String target = null;
        if (suffix.matches()) target = suffix.group(1).trim();
        else if (prefix.matches()) target = prefix.group(1).trim();
        if (target == null) return null;

        // Strip demonstratives and the generic word "button", retaining the
        // actual visible label (e.g. "इस Settings बटन पर दबाओ" -> "Settings").
        target = target.replaceAll("^(?i)(इस|उस|this|that)\\s+", "")
                .replaceAll("(?i)\\s+(बटन|button)$", "").trim();
        return target.isEmpty() ? null : target;
    }

    private boolean tryOpenApp(String spoken) {
        if (spoken == null || spoken.trim().isEmpty()) return false;
        String q = spoken.toLowerCase(Locale.ROOT);
        boolean launchRequested = JarvisIntentClassifier.classify(q)
                == JarvisIntentClassifier.Intent.OPEN_APP
                || q.matches("(?s).*(खोल|ओपन|open|launch|start|run|चलाओ|चला\\s*दो|चालू|शुरू|स्टार्ट).*");
        if (!launchRequested) return false;

        // Match the app name against the complete transcript first. Whisper may
        // preserve extra words such as "ऐप", "कर दो" or mixed Hindi/English.
        String compact = q.replaceAll("[^\\p{L}\\p{N}]", "");
        String[] packages = null;
        String appName = null;
        if (compact.contains("whatsapp") || compact.contains("whats app")
                || compact.contains("व्हाट्सएप") || compact.contains("व्हाट्सऐप")
                || compact.contains("व्हाट्सअप") || compact.contains("वाट्सएप")) {
            packages = new String[]{"com.whatsapp", "com.whatsapp.w4b"};
            appName = "WhatsApp";
        } else if (compact.contains("instagram") || compact.contains("इंस्टाग्राम")) {
            packages = new String[]{"com.instagram.android"};
            appName = "Instagram";
        } else if (compact.contains("youtube") || compact.contains("यूट्यूब")
                || compact.contains("युट्यूब")) {
            packages = new String[]{"com.google.android.youtube"};
            appName = "YouTube";
        } else if (compact.contains("facebook") || compact.contains("फेसबुक")) {
            packages = new String[]{"com.facebook.katana"};
            appName = "Facebook";
        } else if (compact.contains("chrome") || compact.contains("क्रोम")) {
            packages = new String[]{"com.android.chrome"};
            appName = "Chrome";
        }

        if (packages == null) {
            String target = spoken.replaceAll("(?i)hey\\s+jarvis|jarvis", " ")
                    .replaceAll("(?i)\\b(open|launch|start|run|please|app|application)\\b", " ")
                    .replaceAll("(खोलकर|खोलना|खोल दो|खोल दे|खोलो|खोलिए|ओपन करना|ओपन करो|ओपन कर|ओपन कर दो|ओपन कर दे|ओपन|चालू करो|चालू कर|चलाओ|चला दो|चला दे|शुरू करो|स्टार्ट करो|लॉन्च करो|लॉन्च|ऐप|एप|भाई|भैया|जरा|प्लीज|मुझे|मेरे लिए|तू|तुम|को|करो|करें|कर|दे)", " ")
                    .trim();
            return openGenericInstalledApp(target);
        }

        for (String packageName : packages) {
            try {
                Intent launch = getPackageManager().getLaunchIntentForPackage(packageName);
                if (launch != null) {
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(launch);
                    deliverReply(appName + " खोल रहा हूँ।");
                    return true;
                }
            } catch (Exception ignored) {
                // Try the next installed variant, e.g. WhatsApp Messenger/Business.
            }
        }
        reportError("JAR-004", "APP_LAUNCH", appName + " इस फोन में इंस्टॉल नहीं मिला।", spoken);
        return true;
    }

    private boolean isRestrictedAppName(String label, String packageName) {
        String value = (label + " " + packageName).toLowerCase(Locale.ROOT);
        return value.matches("(?s).*(casino|gambling|poker|slots|adult|porn|xxx|vape|cigarette|tobacco|liquor|alcohol|cannabis|marijuana|weed|steroid|जुआ|शराब|नशा|अश्लील|वयस्क).*");
    }

    private String normalizeAppLabel(String value) {
        String normalized = value == null ? "" : value.toLowerCase(Locale.ROOT);
        if (android.os.Build.VERSION.SDK_INT >= 24) {
            try {
                normalized = android.icu.text.Transliterator
                        .getInstance("Devanagari-Latin; Latin-ASCII")
                        .transliterate(normalized).toLowerCase(Locale.ROOT);
            } catch (Exception ignored) {}
        }
        return normalized.replace('v', 'w').replaceAll("[^\\p{L}\\p{N}]", "");
    }

    private int appNameDistance(String a, String b) {
        if (Math.abs(a.length() - b.length()) > 2) return 3;
        int[] previous = new int[b.length() + 1];
        int[] current = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) previous[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            current[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                current[j] = Math.min(Math.min(current[j - 1] + 1,
                        previous[j] + 1), previous[j - 1] + cost);
            }
            int[] swap = previous; previous = current; current = swap;
        }
        return previous[b.length()];
    }

    private boolean openGenericInstalledApp(String target) {
        Intent query = new Intent(Intent.ACTION_MAIN);
        query.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> installed = getPackageManager().queryIntentActivities(query, 0);
        String wanted = normalizeAppLabel(target);
        if (wanted.isEmpty()) {
            reportError("JAR-002", "APP_LAUNCH", "ऐप का नाम खाली या पहचानने योग्य नहीं था।", target);
            return true;
        }

        ResolveInfo best = null;
        int bestScore = 0;
        boolean tie = false;
        for (ResolveInfo info : installed) {
            if (info.activityInfo == null) continue;
            String packageName = info.activityInfo.packageName;
            String label = info.loadLabel(getPackageManager()).toString();
            if (isRestrictedAppName(label, packageName)) continue;
            String norm = normalizeAppLabel(label);
            if (norm.isEmpty()) continue;

            int score = 0;
            if (norm.equals(wanted)) score = 100;
            else if (norm.startsWith(wanted) || wanted.startsWith(norm)) score = 82;
            else if (norm.contains(wanted) || wanted.contains(norm)) score = 72;
            else {
                int distance = appNameDistance(norm, wanted);
                if (Math.min(norm.length(), wanted.length()) >= 5 && distance == 1) score = 65;
                else if (Math.min(norm.length(), wanted.length()) >= 8 && distance == 2) score = 55;
            }

            if (score > bestScore) {
                best = info; bestScore = score; tie = false;
            } else if (score > 0 && score == bestScore && best != null
                    && !packageName.equals(best.activityInfo.packageName)) {
                tie = true;
            }
        }

        // Refuse ambiguous fuzzy matches rather than launching the wrong app.
        if (best == null || bestScore < 55 || tie) {
            reportError("JAR-004", "APP_LAUNCH", "इस नाम से कोई एक स्पष्ट इंस्टॉल किया हुआ ऐप नहीं मिला।", target);
            return true;
        }
        try {
            Intent launch = new Intent(Intent.ACTION_MAIN);
            launch.addCategory(Intent.CATEGORY_LAUNCHER);
            launch.setClassName(best.activityInfo.packageName, best.activityInfo.name);
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(launch);
            deliverReply(best.loadLabel(getPackageManager()).toString() + " खोल रहा हूँ।");
        } catch (Exception e) {
            reportError("JAR-005", "APP_LAUNCH", "Android ने ऐप लॉन्च करने की अनुमति/सफलता नहीं दी।", target);
        }
        return true;
    }

    /**
     * Store a compact, shareable diagnostic record. Never store API keys, audio,
     * contacts, or other private device data in this report.
     */
    private void reportError(String code, String stage, String reason, String transcript) {
        String safeReason = reason == null || reason.trim().isEmpty()
                ? "कारण उपलब्ध नहीं है।" : reason.trim();
        String safeTranscript = transcript == null ? "" : transcript.trim();
        String report;
        try {
            JSONObject data = new JSONObject();
            data.put("code", code);
            data.put("stage", stage);
            data.put("reason", safeReason);
            data.put("recognized_command", safeTranscript);
            data.put("time", System.currentTimeMillis());
            report = data.toString();
            getSharedPreferences("solid_memory", MODE_PRIVATE).edit()
                    .putString("jarvis_last_error_code", code)
                    .putString("jarvis_last_error_report", report)
                    .apply();
        } catch (Exception ignored) {
            report = code + " | " + stage + " | " + safeReason;
        }
        String message = "माफ़ कीजिए बॉस। मैं यह काम पूरा नहीं कर पाया। Error Code: "
                + code + "। कारण: " + safeReason
                + (safeTranscript.isEmpty() ? "" : " पहचाना गया कमांड: " + safeTranscript)
                + "। यह कोड मुझे बताइए।";
        latestReply = message;
        broadcast(ACTION_REPLY, message);
        updateNotification(false);
        if (ttsReady && backgroundTts != null) {
            String id = "jarvis_error_" + System.currentTimeMillis();
            backgroundTts.speak(message, TextToSpeech.QUEUE_FLUSH, null, id);
        }
    }

    private boolean looksLikeUnimplementedFeature(String text) {
        if (text == null) return false;
        String value = text.toLowerCase(Locale.ROOT);
        return value.matches("(?s).*(टॉर्च|फ्लैशलाइट|flashlight|torch|वाई.?फाई|wi.?fi|वॉल्यूम|volume|आवाज़ कम|आवाज कम|आवाज़ बढ़|आवाज बढ़|कैमरा|camera|फोटो|photo|वीडियो|video|रिकॉर्डिंग|recording|अलार्म|alarm|रिमाइंडर|reminder|कॉल करो|फोन करो|call|मैसेज|message|संदेश|व्हाट्सएप पर भेज|send.*whatsapp).*");
    }

    private void deliverReply(String message) {
        latestReply = message;
        broadcast(ACTION_REPLY, message);
        updateNotification(false);
        if (ttsReady && backgroundTts != null) {
            String id = "jarvis_" + System.currentTimeMillis();
            backgroundTts.speak(message, TextToSpeech.QUEUE_FLUSH, null, id);
        }
    }

    private void answerInBackground(String question) {
        latestReply = "JARVIS जवाब तैयार कर रहा है…";
        updateNotification(true);
        answerExecutor.execute(() -> {
            String answer = "";
            String failureCode = null;
            String failureReason = "";
            HttpURLConnection connection = null;
            try {
                connection = (HttpURLConnection) new URL(AI_API_URL).openConnection();
                connection.setRequestMethod("POST");
                connection.setConnectTimeout(15000);
                connection.setReadTimeout(30000);
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
                JSONObject payload = new JSONObject();
                payload.put("message", "आपका एकमात्र नाम JARVIS है। कभी भी Arohi, Arohi Manager या Solid AI नाम न बताएं। अपना परिचय केवल JARVIS के रूप में दें। उपयोगकर्ता को सम्मान से बॉस या सर कहें। सवाल का सीधा, संक्षिप्त और हिंदी-प्रथम जवाब दें: " + question);
                try (OutputStream output = connection.getOutputStream()) {
                    output.write(payload.toString().getBytes("UTF-8"));
                }
                int httpCode = connection.getResponseCode();
                InputStream stream = httpCode >= 200 && httpCode < 300
                        ? connection.getInputStream() : connection.getErrorStream();
                if (stream == null) throw new Exception("सर्वर से जवाब नहीं मिला (HTTP " + httpCode + ")");
                StringBuilder response = new StringBuilder();
                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(stream, "UTF-8"))) {
                    String line;
                    while ((line = reader.readLine()) != null) response.append(line);
                }
                JSONObject result = new JSONObject(response.toString());
                if (httpCode >= 200 && httpCode < 300 && result.optBoolean("ok", false)) {
                    answer = result.optString("reply", "").trim();
                    if (answer.isEmpty()) {
                        failureCode = "JAR-008";
                        failureReason = "AI सर्वर ने खाली जवाब भेजा।";
                    }
                } else {
                    failureCode = "JAR-008";
                    failureReason = "AI सर्वर ने सफल जवाब नहीं दिया (HTTP " + httpCode + ")।";
                }
            } catch (Exception error) {
                failureCode = "JAR-007";
                String detail = error.getMessage() == null
                        ? error.getClass().getSimpleName() : error.getMessage();
                failureReason = "AI सर्वर से कनेक्शन नहीं बन पाया: " + detail;
            } finally {
                if (connection != null) connection.disconnect();
            }
            final String finalAnswer = answer;
            final String finalFailureCode = failureCode;
            final String finalFailureReason = failureReason;
            handler.post(() -> {
                if (finalFailureCode != null) {
                    reportError(finalFailureCode,
                            finalFailureCode.equals("JAR-008") ? "AI_SERVER" : "NETWORK",
                            finalFailureReason, question);
                } else {
                    deliverReply(finalAnswer);
                }
            });
        });
    }

    private void broadcast(String action, String text) {
        Intent intent = new Intent(action);
        intent.setPackage(getPackageName());
        intent.putExtra("text", text);
        sendBroadcast(intent);
    }

    private Notification buildNotification(boolean woke) {
        Intent openApp = new Intent(this, MainActivity.class);
        openApp.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pending = PendingIntent.getActivity(this, NOTIFICATION_ID, openApp, flags);
        String state = !backgroundListening ? "वॉइस सेवा रुकी हुई है"
                : (audioEngine != null && audioEngine.isCapturing()
                    ? (commandMode ? "कमांड मोड चालू — अगली बात सुन रहा है"
                        : "“Hey JARVIS” सुन रहा है")
                    : "आवाज़ इंजन तैयार हो रहा है");
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL_ID) : new Notification.Builder(this);
        return builder.setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle(woke ? "JARVIS सक्रिय" : "JARVIS voice service")
                .setContentText(latestReply.isEmpty() ? state : latestReply)
                .setContentIntent(pending).setOngoing(true)
                .setCategory(Notification.CATEGORY_SERVICE).build();
    }

    private void updateNotification(boolean woke) {
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager != null) manager.notify(NOTIFICATION_ID, buildNotification(woke));
    }

    @Override public void onTaskRemoved(Intent rootIntent) {
        super.onTaskRemoved(rootIntent);
    }

    @Override public void onDestroy() {
        backgroundListening = false;
        commandMode = false;
        stopAudioEngine();
        releaseCpuWakeLock();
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
