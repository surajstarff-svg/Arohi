package com.suraj.solidai;

import android.Manifest;
import android.app.Activity;
import android.app.role.RoleManager;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.List;
import android.content.pm.ResolveInfo;
import java.util.Date;
import java.util.Calendar;
import java.util.Locale;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity implements TextToSpeech.OnInitListener {
    private static final int REQ_AUDIO = 41;
    private static final int REQ_NOTIFICATIONS = 42;
    private static final int REQ_ASSISTANT_ROLE = 43;
    private static final int REQ_CAMERA = 44;
    private TextView chat;
    private EditText input;
    private SpeechRecognizer recognizer;
    private TextToSpeech tts;
    private SharedPreferences prefs;
    private boolean ttsReady = false;
    private boolean lightTheme = false;
    private LinearLayout rootLayout;
    private LinearLayout chatCard;
    private Button themeButton;
    private static final String AI_API_URL =
        "https://solid-ai-api.surajstarff.workers.dev/api/chat";
    private static final String WORKSPACE_API_BASE = "https://solid-ai-api.surajstarff.workers.dev";

private final ExecutorService networkExecutor =
        Executors.newSingleThreadExecutor();

private final Handler mainHandler =
        new Handler(Looper.getMainLooper());

private JSONArray aiHistory = new JSONArray();
private boolean waitingForAI = false;

private Runnable timerRunnable;
private boolean recognitionActive = false;
private boolean activityResumed = false;
private boolean isSpeaking = false;
private Runnable listeningRestart;


    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("solid_memory", MODE_PRIVATE);
        tts = new TextToSpeech(this, this);
        buildScreen();
        if (chat.length() == 0) {
            addLine("JARVIS", "नमस्ते सर! मैं JARVIS हूँ। “JARVIS” कहकर मुझे बुलाइए।");
        }
        // Voice listening is enabled by default. Android still requires the user's
        // microphone permission; the spoken sleep command is the in-app stop control.
        voiceLoopEnabled = true;
        prefs.edit().putBoolean("voice_enabled", true)
                .putBoolean("voice_user_disabled", false).apply();
        mainHandler.postDelayed(() -> {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                    == PackageManager.PERMISSION_GRANTED) {
                startVoiceService();
                if (activityResumed) startListening();
            } else {
                requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_AUDIO);
            }
        }, 700);
    }

    private int dp(int n) {
        return (int)(n * getResources().getDisplayMetrics().density);
    }

    private TextView label(String text, int size, int color) {
        TextView v = new TextView(this);
        v.setText(text);
        v.setTextSize(size);
        v.setTextColor(color);
        return v;
    }

    private GradientDrawable rounded(int color, int strokeColor) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(20));
        d.setStroke(dp(1), strokeColor);
        return d;
    }

    private void styleButton(Button button, boolean primary) {
        button.setAllCaps(false);
        button.setTextSize(14);
        button.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        button.setTextColor(Color.WHITE);
        button.setBackground(rounded(primary ? Color.rgb(75, 105, 225) : Color.rgb(35, 48, 83),
                primary ? Color.rgb(135, 160, 255) : Color.rgb(75, 94, 145)));
        button.setPadding(dp(10), dp(5), dp(10), dp(5));
    }

    private void applyTheme() {
        if (rootLayout == null) return;
        if (lightTheme) {
            rootLayout.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    new int[]{Color.rgb(239,244,255), Color.rgb(220,229,255), Color.rgb(242,232,255)}));
            if (chat != null) chat.setTextColor(Color.rgb(28,38,68));
            if (input != null) {
                input.setTextColor(Color.rgb(28,38,68));
                input.setHintTextColor(Color.rgb(110,120,150));
            }
            if (chatCard != null) chatCard.setBackground(rounded(Color.rgb(255,255,255), Color.rgb(205,216,245)));
            if (themeButton != null) themeButton.setText("🌙 Dark");
        } else {
            rootLayout.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    new int[]{Color.rgb(7,11,25), Color.rgb(17,27,58), Color.rgb(37,22,67)}));
            if (chat != null) chat.setTextColor(Color.WHITE);
            if (input != null) {
                input.setTextColor(Color.WHITE);
                input.setHintTextColor(Color.GRAY);
            }
            if (chatCard != null) chatCard.setBackground(rounded(Color.rgb(18,27,52), Color.rgb(55,73,125)));
            if (themeButton != null) themeButton.setText("☀️ Light");
        }
    }

    private TextView statusText;
    private boolean wakeMode = true;
    private boolean awaitingCommand = false;
    private boolean voiceLoopEnabled = true;
    private int utteranceCounter = 0;

    private void buildScreen() {
        lightTheme = false;
        rootLayout = new LinearLayout(this);
        rootLayout.setOrientation(LinearLayout.VERTICAL);
        rootLayout.setGravity(Gravity.CENTER_HORIZONTAL);
        rootLayout.setPadding(dp(22), dp(18), dp(22), dp(18));
        rootLayout.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{Color.rgb(3, 8, 22), Color.rgb(8, 24, 52), Color.rgb(24, 13, 48)}));

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = label("JARVIS AI", 23, Color.rgb(160, 220, 255));
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setLetterSpacing(0.12f);
        header.addView(title, new LinearLayout.LayoutParams(0, dp(48), 1));

        Button settings = new Button(this);
        settings.setText("⚙");
        settings.setTextSize(20);
        settings.setTextColor(Color.WHITE);
        settings.setAllCaps(false);
        settings.setBackground(rounded(Color.rgb(20, 39, 72), Color.rgb(50, 175, 230)));
        header.addView(settings, new LinearLayout.LayoutParams(dp(54), dp(48)));
        settings.setOnClickListener(v -> showSettings());
        rootLayout.addView(header, new LinearLayout.LayoutParams(-1, dp(54)));

        TextView welcome = label("आपकी AI असिस्टेंट", 14, Color.rgb(145, 177, 215));
        welcome.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams welcomeParams = new LinearLayout.LayoutParams(-1, dp(38));
        welcomeParams.topMargin = dp(10);
        rootLayout.addView(welcome, welcomeParams);

        View spacerTop = new View(this);
        rootLayout.addView(spacerTop, new LinearLayout.LayoutParams(1, 0, 1));

        OrbView orb = new OrbView(this);
        LinearLayout.LayoutParams orbParams = new LinearLayout.LayoutParams(dp(270), dp(270));
        orbParams.gravity = Gravity.CENTER;
        rootLayout.addView(orb, orbParams);
        orb.setOnClickListener(v -> showTextCommand());

        TextView name = label("JARVIS", 27, Color.WHITE);
        name.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        name.setGravity(Gravity.CENTER);
        rootLayout.addView(name, new LinearLayout.LayoutParams(-1, dp(48)));

        statusText = label("“हे JARVIS” बोलकर बुलाइए", 15, Color.rgb(90, 220, 255));
        statusText.setGravity(Gravity.CENTER);
        rootLayout.addView(statusText, new LinearLayout.LayoutParams(-1, dp(38)));

        TextView hint = label("मैं आपकी बात सुनने के लिए तैयार हूँ", 12, Color.rgb(135, 155, 190));
        hint.setGravity(Gravity.CENTER);
        rootLayout.addView(hint, new LinearLayout.LayoutParams(-1, dp(28)));

        View spacerBottom = new View(this);
        rootLayout.addView(spacerBottom, new LinearLayout.LayoutParams(1, 0, 1));

        // Keep the existing conversation engine intact; its transcript is hidden from the home screen.
        chat = label("", 14, Color.WHITE);
        chat.setVisibility(View.GONE);
        input = new EditText(this);
        input.setVisibility(View.GONE);
        chatCard = new LinearLayout(this);
        chatCard.setVisibility(View.GONE);
        themeButton = new Button(this);
        setContentView(rootLayout);
    }

    private void showSettings() {
        String[] options = {"सभी जरूरी अनुमतियाँ", "मेमोरी अनुमति", "टेक्स्ट कमांड", "वॉइस भाषा बदलें (हिंदी / English)", "AI टीम जोड़ें / काम चलाएँ", "फोन पर क्लिक / टाइप अनुमति", "JARVIS को Default Assistant बनाएँ"};
        new AlertDialog.Builder(this)
                .setTitle("JARVIS — Settings")
                .setItems(options, (dialog, which) -> {
                    if (which == 0) {
                        showPermissionSetup();
                    } else if (which == 1) {
                        Button temp = new Button(this);
                        toggleMemory(temp);
                    } else if (which == 2) {
                        showTextCommand();
                    } else if (which == 3) {
                        String current = prefs.getString("voice_language", "hi-IN");
                        String next = current.equals("hi-IN") ? "en-IN" : "hi-IN";
                        prefs.edit().putString("voice_language", next).apply();
                        if (tts != null) tts.setLanguage(next.equals("hi-IN")
                                ? new Locale("hi", "IN") : new Locale("en", "IN"));
                        reply(next.equals("hi-IN") ? "वॉइस भाषा हिंदी कर दी है।" : "Voice language is now English.");
                    } else if (which == 4) {
                        showTeamWorkspace();
                    } else if (which == 5) {
                        showAccessibilitySetup();
                    } else if (which == 6) {
                        requestAssistantRole();
                    }
                }).setNegativeButton("बंद करें", null).show();
    }

    private String permissionState(String permission) {
        return checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
                ? "चालू है" : "बंद है";
    }

    private void showPermissionSetup() {
        String[] options = {
                "माइक्रोफोन — " + permissionState(Manifest.permission.RECORD_AUDIO),
                "कैमरा — " + permissionState(Manifest.permission.CAMERA),
                "नोटिफिकेशन — " + (android.os.Build.VERSION.SDK_INT < 33
                        ? "इस Android पर अलग अनुमति नहीं चाहिए"
                        : permissionState(Manifest.permission.POST_NOTIFICATIONS)),
                "फोन नियंत्रण (Accessibility) — " + (isAccessibilityEnabled() ? "चालू है" : "बंद है"),
                "Default Assistant — सिस्टम सेटिंग",
                "बैकग्राउंड चलने की बैटरी सेटिंग"
        };
        new AlertDialog.Builder(this)
                .setTitle("JARVIS — जरूरी अनुमतियाँ")
                .setItems(options, (dialog, which) -> {
                    if (which == 0) {
                        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
                            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_AUDIO);
                        else reply("माइक्रोफोन अनुमति पहले से चालू है।");
                    } else if (which == 1) {
                        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED)
                            requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAMERA);
                        else reply("कैमरा अनुमति पहले से चालू है।");
                    } else if (which == 2) {
                        if (android.os.Build.VERSION.SDK_INT >= 33
                                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIFICATIONS);
                        else reply("नोटिफिकेशन अनुमति पहले से उपलब्ध है।");
                    } else if (which == 3) {
                        showAccessibilitySetup();
                    } else if (which == 4) {
                        requestAssistantRole();
                    } else if (which == 5) {
                        try {
                            startActivity(new Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
                        } catch (Exception e) {
                            try { startActivity(new Intent(android.provider.Settings.ACTION_SETTINGS)); }
                            catch (Exception ignored) { reply("बैटरी सेटिंग नहीं खुल सकी।"); }
                        }
                    }
                })
                .setNegativeButton("बंद करें", null)
                .show();
    }

    private void requestAssistantRole() {
        if (android.os.Build.VERSION.SDK_INT < 29) {
            reply("Default Assistant सेट करने के लिए Android 10 या उससे नया संस्करण चाहिए।");
            return;
        }
        RoleManager roleManager = getSystemService(RoleManager.class);
        if (roleManager == null || !roleManager.isRoleAvailable(RoleManager.ROLE_ASSISTANT)) {
            reply("इस फोन के Android सिस्टम में Default Assistant भूमिका उपलब्ध नहीं है।");
            return;
        }
        if (roleManager.isRoleHeld(RoleManager.ROLE_ASSISTANT)) {
            reply("JARVIS पहले से इस फोन का Default Assistant है।");
            return;
        }
        try {
            startActivityForResult(roleManager.createRequestRoleIntent(RoleManager.ROLE_ASSISTANT),
                    REQ_ASSISTANT_ROLE);
        } catch (Exception e) {
            reply("Android की Assistant सेटिंग नहीं खुल सकी। फोन की Default apps सेटिंग से JARVIS चुनने की कोशिश करें।");
        }
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_ASSISTANT_ROLE) {
            RoleManager roleManager = android.os.Build.VERSION.SDK_INT >= 29
                    ? getSystemService(RoleManager.class) : null;
            if (roleManager != null && roleManager.isRoleHeld(RoleManager.ROLE_ASSISTANT)) {
                voiceLoopEnabled = true;
                awaitingCommand = false;
                prefs.edit().putBoolean("voice_enabled", true)
                        .putBoolean("voice_user_disabled", false)
                        .putBoolean("continuous_command_mode", false).apply();
                reply("धन्यवाद। JARVIS Default Assistant बन गया है। अब केवल JARVIS कहकर बुलाएँ।");
                if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                    startVoiceService();
                    scheduleListening(700);
                } else {
                    requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_AUDIO);
                }
            } else {
                reply("Android ने Default Assistant की अनुमति नहीं दी। सिस्टम के विकल्प में JARVIS चुनकर अनुमति दें।");
            }
        }
    }

    private void showTextCommand() {
        EditText entry = new EditText(this);
        entry.setSingleLine(false);
        entry.setHint("JARVIS को अपना कमांड लिखें");
        new AlertDialog.Builder(this)
                .setTitle("JARVIS — Chat")
                .setView(entry)
                .setPositiveButton("भेजें", (d, w) -> {
                    String q = entry.getText().toString().trim();
                    if (!q.isEmpty()) handleCommand(q);
                })
                .setNegativeButton("रद्द करें", null).show();
    }

    private void status(String value) {
        if (statusText != null) statusText.setText(value);
    }

    private class OrbView extends View {
        private final android.graphics.Paint paint = new android.graphics.Paint(3);
        private final android.graphics.Paint glow = new android.graphics.Paint(3);
        private long started = System.currentTimeMillis();

        OrbView(Activity context) { super(context); setLayerType(View.LAYER_TYPE_SOFTWARE, null); }

        @Override protected void onDraw(android.graphics.Canvas canvas) {
            super.onDraw(canvas);
            float cx = getWidth()/2f, cy = getHeight()/2f;
            float t = (System.currentTimeMillis()-started)/1000f;
            float pulse = 1f + 0.035f*(float)Math.sin(t*2.1);
            float r = Math.min(getWidth(),getHeight())*0.34f*pulse;
            glow.setShader(new android.graphics.RadialGradient(cx,cy,r*1.65f,
                    new int[]{0x6655E9FF,0x223B82FF,0x003B82FF},null,android.graphics.Shader.TileMode.CLAMP));
            canvas.drawCircle(cx,cy,r*1.65f,glow);
            paint.setShader(new android.graphics.RadialGradient(cx-r*.28f,cy-r*.34f,r*1.45f,
                    new int[]{0xFFFFFFFF,0xFF75E8FF,0xFF2576D9,0xFF101B50},null,android.graphics.Shader.TileMode.CLAMP));
            canvas.drawCircle(cx,cy,r,paint);
            paint.setShader(null);
            paint.setStyle(android.graphics.Paint.Style.STROKE);
            paint.setStrokeWidth(2.5f);
            paint.setColor(0xAA8DEBFF);
            canvas.drawCircle(cx,cy,r*1.12f,paint);
            paint.setStyle(android.graphics.Paint.Style.FILL);
            postInvalidateDelayed(40);
        }
    }

    @Override public void onInit(int status) {
        if (status == TextToSpeech.SUCCESS) {
            String voiceLanguage = prefs == null ? "hi-IN" : prefs.getString("voice_language", "hi-IN");
            int result = tts.setLanguage(voiceLanguage.equals("hi-IN")
                    ? new Locale("hi", "IN") : new Locale("en", "IN"));
            ttsReady = result != TextToSpeech.LANG_MISSING_DATA &&
                       result != TextToSpeech.LANG_NOT_SUPPORTED;
        }
    }

    private void addLine(String who, String text) {
        chat.append(who + ":\n" + text + "\n\n");
    }

    private void resumeCorrectMicrophoneOwner() {
        if (!voiceLoopEnabled) return;
        if (activityResumed) {
            setBackgroundWakeListening(false);
            scheduleListening(700);
        } else {
            // The foreground service owns the microphone while another app is visible.
            setBackgroundWakeListening(true);
        }
    }

    private void speak(String text) {
        if (!voiceLoopEnabled) return;
        // Never let Android's background recognizer and foreground TTS/recognizer
        // compete for the microphone/audio focus.
        setBackgroundWakeListening(false);
        if (!ttsReady) {
            isSpeaking = false;
            mainHandler.postDelayed(this::resumeCorrectMicrophoneOwner, 500);
            return;
        }
        String id = "arohi_" + (++utteranceCounter);
        isSpeaking = true;
        tts.setOnUtteranceProgressListener(new android.speech.tts.UtteranceProgressListener() {
            @Override public void onStart(String utteranceId) {}
            @Override public void onDone(String utteranceId) {
                mainHandler.post(() -> {
                    isSpeaking = false;
                    resumeCorrectMicrophoneOwner();
                });
            }
            @Override public void onError(String utteranceId) {
                mainHandler.post(() -> {
                    isSpeaking = false;
                    resumeCorrectMicrophoneOwner();
                });
            }
        });
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, id);
    }

    private void scheduleListening(long delayMs) {
        if (!voiceLoopEnabled || !activityResumed || isFinishing() || isSpeaking) return;
        if (listeningRestart != null) mainHandler.removeCallbacks(listeningRestart);
        listeningRestart = () -> {
            listeningRestart = null;
            startListening();
        };
        mainHandler.postDelayed(listeningRestart, delayMs);
    }

    private void startVoiceService() {
        if (!voiceLoopEnabled || checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return;
        Intent service = new Intent(this, WakeListeningService.class);
        service.setAction(WakeListeningService.ACTION_START);
        try {
            if (android.os.Build.VERSION.SDK_INT >= 26) startForegroundService(service);
            else startService(service);
        } catch (SecurityException | IllegalStateException e) {
            // Keep JARVIS usable even when Android blocks microphone foreground service startup.
            voiceLoopEnabled = false;
            if (prefs != null) prefs.edit().putBoolean("voice_enabled", false).apply();
            status("Android ने वॉइस सेवा रोक दी। ऐप खुला रहेगा; Settings से वॉइस फिर चालू करें।");
        }
    }

    private void setBackgroundWakeListening(boolean enabled) {
        if (!voiceLoopEnabled) return;
        Intent service = new Intent(this, WakeListeningService.class);
        service.setAction(enabled ? WakeListeningService.ACTION_LISTEN_BACKGROUND
                                  : WakeListeningService.ACTION_PAUSE_BACKGROUND);
        try {
            // The foreground service is started while the Activity is visible.
            // Lifecycle actions only update that already-running service.
            startService(service);
        } catch (Exception e) {
            status("बैकग्राउंड वॉइस सेवा शुरू नहीं हो सकी");
        }
    }

    private void stopVoiceService() {
        stopService(new Intent(this, WakeListeningService.class));
    }

    private void consumeAssistantIntent(Intent intent) {
        if (intent == null || !intent.getBooleanExtra("jarvis_wake_detected", false)) return;
        awaitingCommand = true;
        prefs.edit().putBoolean("continuous_command_mode", true).apply();
        intent.removeExtra("jarvis_wake_detected");
        String initialCommand = intent.getStringExtra("jarvis_initial_command");
        intent.removeExtra("jarvis_initial_command");
        status("JARVIS ने आपको सुन लिया।");
        if (initialCommand != null && !initialCommand.trim().isEmpty()) {
            String command = initialCommand.trim();
            mainHandler.postDelayed(() -> {
                if (voiceLoopEnabled && !isFinishing()) handleCommand(command);
            }, 300);
        } else {
            status("जी सर, अब अपना कमांड बताइए।");
        }
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (voiceLoopEnabled) consumeAssistantIntent(intent);
    }

    @Override protected void onResume() {
        super.onResume();
        activityResumed = true;
        if (!voiceLoopEnabled) return;
        setBackgroundWakeListening(false);
        consumeAssistantIntent(getIntent());
        if (recognizer != null && !recognitionActive && !isSpeaking) scheduleListening(500);
        else if (recognizer == null) scheduleListening(500);
    }

    @Override protected void onStop() {
        activityResumed = false;
        super.onStop();
        if (voiceLoopEnabled && !isFinishing()) {
            if (listeningRestart != null) mainHandler.removeCallbacks(listeningRestart);
            listeningRestart = null;
            if (recognizer != null) {
                try { recognizer.cancel(); recognizer.destroy(); } catch (Exception ignored) {}
                recognizer = null;
            }
            recognitionActive = false;
            // Do not start background recognition while TTS is still speaking.
            // speak() will hand microphone ownership back when playback finishes.
            if (!isSpeaking) setBackgroundWakeListening(true);
        }
    }

    private void startListening() {
        if (!voiceLoopEnabled || !activityResumed || isFinishing() || isSpeaking || recognitionActive) return;
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            status("इस फोन में Speech Recognition उपलब्ध नहीं है");
            return;
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_AUDIO);
            return;
        }
        try {
            if (recognizer == null) {
                recognizer = SpeechRecognizer.createSpeechRecognizer(this);
                recognizer.setRecognitionListener(new RecognitionListener() {
                    @Override public void onReadyForSpeech(Bundle p) {
                        recognitionActive = true;
                        status(awaitingCommand ? "जी सर, अपना कमांड बताइए" : "“JARVIS” सुन रहा हूँ");
                    }
                    @Override public void onBeginningOfSpeech() { status("सुन रही हूँ..."); }
                    @Override public void onRmsChanged(float r) {}
                    @Override public void onBufferReceived(byte[] b) {}
                    @Override public void onEndOfSpeech() { status("समझ रही हूँ..."); }
                    @Override public void onError(int e) {
                        recognitionActive = false;
                        if (voiceLoopEnabled) scheduleListening(e == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ? 1400 : 850);
                    }
                    @Override public void onResults(Bundle b) {
                        recognitionActive = false;
                        ArrayList<String> results = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                        String spoken = (results == null || results.isEmpty()) ? "" : results.get(0).trim();
                        String normalized = spoken.toLowerCase(Locale.ROOT).replace("है", "").trim();
                        if (!awaitingCommand) {
                            if (normalized.contains("जार्विस") || normalized.contains("जर्विस")
                                    || normalized.equals("jarvis") || normalized.contains("hey jarvis")) {
                                awaitingCommand = true;
                                prefs.edit().putBoolean("continuous_command_mode", true).apply();
                                String firstCommand = spoken
                                        .replaceAll("(?i)hey\\s+jarvis|jarvis", " ")
                                        .replace("हे जार्विस", " ")
                                        .replace("जार्विस", " ")
                                        .replace("जर्विस", " ")
                                        .replaceAll("^[\\s,，:;.!?।-]+|[\\s,，:;.!?।-]+$", "")
                                        .trim();
                                if (!firstCommand.isEmpty()) {
                                    handleCommand(firstCommand);
                                } else {
                                    status("जी, बताइए");
                                    speak("जी, बताइए।");
                                }
                            } else {
                                status("“JARVIS” सुन रहा हूँ");
                                scheduleListening(500);
                            }
                        } else {
                            // Stay in the active conversation session after each command.
                            // The user only needs to say "JARVIS" once; sleep/stop commands
                            // explicitly end the session in handleCommand().
                            awaitingCommand = true;
                            if (!spoken.isEmpty()) handleCommand(spoken);
                            scheduleListening(900);
                        }
                    }
                    @Override public void onPartialResults(Bundle b) {}
                    @Override public void onEvent(int t, Bundle p) {}
                });
            }
            Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            String voiceLanguage = prefs.getString("voice_language", "hi-IN");
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, voiceLanguage);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, voiceLanguage);
            i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false);
            i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
            recognitionActive = true;
            recognizer.startListening(i);
        } catch (Exception ex) {
            recognitionActive = false;
            scheduleListening(1500);
        }
    }

    private String cleanAnswer(String text) {
        return text.replace("SOLID AI", "JARVIS")
                .replace("Solid AI", "JARVIS")
                .replace("**", "")
                .replace("__", "")
                .replace("`", "")
                .replaceAll("(?m)^#{1,6}\\s*", "")
                .trim();
    }

    private void reply(String text) {
        String clean = cleanAnswer(text);
        addLine("JARVIS", clean);
        speak(clean);
    }

    private String timeAnswer(String text) {
        String n = text.toLowerCase(Locale.ROOT).replace("़", "").trim();
        if (n.matches(".*(कितने बजे|कितना बजा|कितना टाइम|टाइम क्या|समय क्या|अभी टाइम|अभी कितने बजे|समय|टाइम).*")) {
            return "अभी समय है " + new SimpleDateFormat("hh:mm a", new Locale("hi", "IN")).format(new Date());
        }
        if (n.matches(".*(तारीख|आज कौन सा दिन|आज कौनसा दिन|कौन सा वार).*")) {
            return "आज " + new SimpleDateFormat("EEEE, d MMMM yyyy", new Locale("hi", "IN")).format(new Date()) + " है।";
        }
        java.util.regex.Matcher future = java.util.regex.Pattern.compile("(\\d+)\\s*दिन(?:ों)?\\s*(?:के\\s*)?बाद").matcher(n);
        if (future.find()) {
            int days = Integer.parseInt(future.group(1));
            Calendar date = Calendar.getInstance();
            date.add(Calendar.DAY_OF_YEAR, days);
            return days + " दिन बाद " + new SimpleDateFormat("EEEE, d MMMM yyyy", new Locale("hi", "IN")).format(date.getTime()) + " होगा।";
        }
        return null;
    }

    private String timerAnswer(String text) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile(
                "(\\d+)\\s*(सेकंड|सेकण्ड|मिनट|घंटा|घंटे)\\s*(का|की)?\\s*(टाइमर|timer)",
                java.util.regex.Pattern.CASE_INSENSITIVE
        ).matcher(text.toLowerCase(Locale.ROOT));
        if (!m.find()) return null;
        long amount = Long.parseLong(m.group(1));
        if (amount <= 0) return "कृपया टाइमर के लिए सही समय बताइए।";
        String unit = m.group(2);
        long duration = unit.startsWith("सेक") ? amount * 1000L
                : unit.equals("मिनट") ? amount * 60000L : amount * 3600000L;
        if (timerRunnable != null) mainHandler.removeCallbacks(timerRunnable);
        timerRunnable = () -> {
            timerRunnable = null;
            reply("आपका टाइमर पूरा हो गया है।");
        };
        mainHandler.postDelayed(timerRunnable, duration);
        return amount + " " + unit + " का टाइमर शुरू कर दिया है।";
    }

    private String smallTalkAnswer(String text) {
        String n = text.toLowerCase(Locale.ROOT).trim();
        if (n.matches(".*(तुम्हारा नाम|आपका नाम|तुम कौन|आप कौन|who are you).*")) {
            return "मेरा नाम JARVIS है। मैं आपका स्मार्ट हिंदी AI असिस्टेंट हूँ।";
        }
        if (n.matches(".*(कैसी हो|कैसे हो|कैसी हैं|how are you).*")) {
            return "मैं ठीक हूँ। बताइए, मैं आपकी क्या मदद करूँ?";
        }
        if (n.matches(".*(धन्यवाद|शुक्रिया|थैंक).*")) return "आपका स्वागत है।";
        if (n.matches("^(नमस्ते|नमस्कार|हेलो|हैलो|hello|hi)[!,. ]*$")) {
            return "नमस्ते सर! बताइए, मैं आपकी क्या मदद करूँ?";
        }
        if (n.matches(".*(क्या.*(कर सकते|कर सकती|कर पाते|कर पाती)|क्या[- ]क्या.*कर|what can you do|your capabilities).*")) {
            return "सर, मैं इन कामों में मदद कर सकती हूँ: (1) किसी भी विषय पर सवालों के जवाब और जानकारी, (2) ईमेल, संदेश, नोट और डॉक्यूमेंट का मसौदा लिखना या सुधारना, (3) योजना, कामों की सूची और शेड्यूल बनाना, (4) हिंदी-अंग्रेज़ी सहित भाषाओं का अनुवाद और भाषा सुधारना, (5) कोड लिखने, समझने और त्रुटियाँ ठीक करने में तकनीकी मदद। आप बस काम बताइए। जहाँ किसी बाहरी ऐप में भेजना, सेव करना या कोई वास्तविक कार्रवाई करनी होगी, वहाँ आपकी अनुमति और उपलब्ध सुविधा जरूरी होगी।";
        }
        return null;
    }

    private String mathAnswer(String text) {
        java.util.regex.Matcher matcher = java.util.regex.Pattern.compile(
                "(-?\\d+(?:\\.\\d+)?)\\s*(जमा|प्लस|plus|\\+|घटा|माइनस|minus|गुणा|multiply|x|\\*|भाग|divide|/)\\s*(-?\\d+(?:\\.\\d+)?)",
                java.util.regex.Pattern.CASE_INSENSITIVE
        ).matcher(text);

        if (!matcher.find()) return null;

        double a = Double.parseDouble(matcher.group(1));
        double b = Double.parseDouble(matcher.group(3));
        String operator = matcher.group(2).toLowerCase(Locale.ROOT);
        double answer;

        if (operator.matches("जमा|प्लस|plus|\\+")) answer = a + b;
        else if (operator.matches("घटा|माइनस|minus")) answer = a - b;
        else if (operator.matches("गुणा|multiply|x|\\*")) answer = a * b;
        else {
            if (b == 0) return "शून्य से भाग नहीं दिया जा सकता।";
            answer = a / b;
        }

        return "जवाब है " + new java.text.DecimalFormat("0.##########").format(answer);
    }


    private void showCommandEffect(String command) {
        if (statusText == null) return;
        statusText.setText("✦ " + command + " ✦");
        statusText.setScaleX(0.92f);
        statusText.setScaleY(0.92f);
        statusText.setAlpha(0.55f);
        statusText.animate().alpha(1f).scaleX(1.04f).scaleY(1.04f)
                .setDuration(260).withEndAction(() ->
                    statusText.animate().scaleX(1f).scaleY(1f).setDuration(180).start()
                ).start();
    }

    private void openInstalledApp(String[] packageNames, String appName, String fallbackUrl) {
        for (String packageName : packageNames) {
            try {
                Intent launch = getPackageManager().getLaunchIntentForPackage(packageName);
                if (launch != null) {
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(launch);
                    reply(appName + " खोल रहा हूँ।");
                    return;
                }
            } catch (Exception ignored) {}
        }
        try {
            Intent store = new Intent(Intent.ACTION_VIEW,
                    Uri.parse("market://details?id=" + Uri.encode(packageNames[0])));
            startActivity(store);
            reply(appName + " इस फोन में नहीं मिला। डाउनलोड पेज खोल रहा हूँ।");
        } catch (Exception e) {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(fallbackUrl)));
                reply(appName + " ऐप नहीं मिला, वेबसाइट खोल रहा हूँ।");
            } catch (Exception ignored) {
                reply(appName + " इस फोन में नहीं मिला।");
            }
        }
    }

    private void openApp(String packageName, String appName, String fallbackUrl) {
        try {
            // Package visibility is declared in AndroidManifest.xml so installed apps
            // can be found instead of sending the user to the app's public website.
            Intent launch = getPackageManager().getLaunchIntentForPackage(packageName);
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(launch);
                reply(appName + " खोल रहा हूँ।");
                return;
            }

            // Only offer the Play Store when the requested app is genuinely unavailable.
            try {
                Intent store = new Intent(Intent.ACTION_VIEW,
                        Uri.parse("market://details?id=" + Uri.encode(packageName)));
                startActivity(store);
            } catch (Exception storeError) {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(fallbackUrl)));
            }
            reply(appName + " इस फोन में नहीं मिला। डाउनलोड पेज खोल रहा हूँ।");
        } catch (Exception e) {
            Toast.makeText(this, appName + " नहीं खुल सका।", Toast.LENGTH_SHORT).show();
            reply(appName + " नहीं खुल सका।");
        }
    }

    // Discover launchable apps dynamically; no per-app package list is required.
    private String normalizeAppName(String value) {
        String normalized = value.toLowerCase(Locale.ROOT)
                .replaceAll("[^\\p{L}\\p{N}]+", "")
                .trim();
        // Common Hindi speech-recognition spellings mapped to Play Store app names.
        if (normalized.equals("यूट्यूब") || normalized.equals("युट्यूब")
                || normalized.equals("यूटुब") || normalized.equals("युटुब")) return "youtube";
        if (normalized.equals("व्हाट्सएप") || normalized.equals("व्हाट्सअप")
                || normalized.equals("व्हाट्सऐप") || normalized.equals("वाट्सएप")
                || normalized.equals("वाट्सअप") || normalized.equals("वॉट्सएप")
                || normalized.equals("वाट्सऐप") || normalized.equals("व्हाट्सएपबिजनेस")
                || normalized.equals("व्हाट्सअपबिजनेस") || normalized.equals("व्हाट्सऐपबिजनेस")) {
            return (normalized.contains("बिजनेस")) ? "whatsappbusiness" : "whatsapp";
        }
        if (normalized.equals("फेसबुक")) return "facebook";
        if (normalized.equals("इंस्टाग्राम")) return "instagram";
        if (normalized.equals("जीमेल")) return "gmail";
        if (normalized.equals("क्रोम")) return "chrome";
        if (normalized.equals("कैलकुलेटर")) return "calculator";
        if (normalized.equals("कैमरा")) return "camera";
        return normalized;
    }

    private boolean isRestrictedAppName(String label, String packageName) {
        String text = (label + " " + packageName).toLowerCase(Locale.ROOT);
        // Avoid launching clearly age-restricted app categories from voice commands.
        String blocked = "(^|[^a-z0-9])(casino|gambling|poker|slots|adult|porn|xxx|vape|cigarette|tobacco|liquor|alcohol|cannabis|marijuana|weed|steroid)([^a-z0-9]|$)";
        if (text.matches("(?s).*" + blocked + ".*")) return true;
        return text.contains("जुआ") || text.contains("शराब") || text.contains("नशा")
                || text.contains("अश्लील") || text.contains("वयस्क");
    }

    private boolean handleGenericAppLaunch(String raw) {
        String lower = raw.toLowerCase(Locale.ROOT);
        boolean isOpenRequest = lower.matches("(?s).*(खोल|ओपन|open|launch|start|चलाओ|चला दो|चालू करो|शुरू करो|लॉन्च).*");
        if (!isOpenRequest) return false;

        // Resolve WhatsApp from the original utterance before stripping Hindi/English
        // filler words. Speech engines vary between "WhatsApp खोलो", "व्हाट्सएप ओपन करो"
        // and "WhatsApp को खोल दो"; all should reach the same package resolver.
        boolean asksWhatsApp = lower.contains("whatsapp") || lower.contains("whats app")
                || lower.contains("व्हाट्सएप") || lower.contains("व्हाट्स अप")
                || lower.contains("व्हाट्सअप") || lower.contains("व्हाट्स एप")
                || lower.contains("वाट्सएप") || lower.contains("व्हाट्सऐप");
        if (asksWhatsApp) {
            boolean business = lower.contains("business") || lower.contains("बिजनेस");
            openInstalledApp(business
                    ? new String[]{"com.whatsapp.w4b", "com.whatsapp"}
                    : new String[]{"com.whatsapp", "com.whatsapp.w4b"},
                    business ? "WhatsApp Business" : "WhatsApp",
                    business ? "https://www.whatsapp.com/business/" : "https://www.whatsapp.com/");
            return true;
        }

        // Remove wake words and command/filler words; the remaining phrase is the app name.
        String target = raw
                .replaceAll("(?i)hey\\s+jarvis|jarvis", " ")
                .replace("हे जार्विस", " ").replace("जार्विस", " ")
                .replace("जर्विस", " ").replace("जारविस", " ")
                .replaceAll("(?i)\\b(open|launch|start|please|kindly|app|application)\\b", " ")
                .replaceAll("(खोल दो|खोलो|खोलना|खोलिए|खोलें|खोलकर दो|खोलकर|ओपन करो|ओपन कर दो|ओपन|चालू करो|शुरू करो|चलाओ|चला दो|लॉन्च करो|लॉन्च)", " ")
                .replaceAll("(?i)\\b(kholo|khol|please)\\b", " ")
                .replaceAll("(मुझे|मेरे लिए|कृपया|जरा|एक बार|फोन में|मोबाइल में|मेरे मोबाइल में|मेरे फोन में|ऐप|एप|एप्लिकेशन|को|नाम का|नाम की|करो|करें|करना|कर देना|कर दीजिए)", " ")
                .replaceAll("[!?।,.]+", " ").trim();

        String wanted = normalizeAppName(target);
        if (wanted.isEmpty()) {
            reply("कौन-सा ऐप खोलना है, उसका नाम बताइए।");
            return true;
        }

        // Resolve WhatsApp directly first. MIUI may omit some launcher activities
        // from a generic launcher query even when the app is installed.
        if (wanted.equals("whatsapp") || wanted.equals("whatsap") || wanted.equals("whatsup")
                || wanted.equals("व्हाट्सएप") || wanted.equals("वाट्सएप")) {
            openInstalledApp(new String[]{"com.whatsapp", "com.whatsapp.w4b"},
                    "WhatsApp", "https://www.whatsapp.com/");
            return true;
        }
        if (wanted.equals("whatsappbusiness")) {
            openInstalledApp(new String[]{"com.whatsapp.w4b", "com.whatsapp"},
                    "WhatsApp Business", "https://www.whatsapp.com/business/");
            return true;
        }

        Intent query = new Intent(Intent.ACTION_MAIN);
        query.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> installed = getPackageManager().queryIntentActivities(query, 0);
        ArrayList<ResolveInfo> matches = new ArrayList<>();
        java.util.HashSet<String> matchedPackages = new java.util.HashSet<>();
        int bestScore = 0;

        for (ResolveInfo info : installed) {
            if (info.activityInfo == null) continue;
            String packageName = info.activityInfo.packageName;
            if (matchedPackages.contains(packageName)) continue;
            String label = info.loadLabel(getPackageManager()).toString();
            if (isRestrictedAppName(label, packageName)) continue;

            String shortPackage = packageName.substring(packageName.lastIndexOf('.') + 1)
                    .replace("_", "");
            String normalizedLabel = normalizeAppName(label);
            String normalizedPackage = normalizeAppName(shortPackage);
            int score = 0;

            if (wanted.equals(normalizedLabel) || wanted.equals(normalizedPackage)) score = 120;
            else if (normalizedLabel.startsWith(wanted) || normalizedPackage.startsWith(wanted)) score = 100;
            else if (wanted.startsWith(normalizedLabel) || wanted.startsWith(normalizedPackage)) score = 90;
            else if (wanted.contains(normalizedLabel) && normalizedLabel.length() >= 4) score = 80;
            else if (normalizedLabel.contains(wanted) && wanted.length() >= 4) score = 75;
            else if (wanted.contains(normalizedPackage) && normalizedPackage.length() >= 5) score = 65;

            if (score > bestScore) {
                bestScore = score;
                matches.clear();
                matchedPackages.clear();
                matches.add(info);
                matchedPackages.add(packageName);
            } else if (score > 0 && score == bestScore) {
                matches.add(info);
                matchedPackages.add(packageName);
            }
        }

        if (matches.isEmpty()) {
            reply("फोन में '" + target + "' नाम का लॉन्च होने वाला इंस्टॉल ऐप नहीं मिला। ऐप का नाम फिर से बोलें।");
            return true;
        }
        if (matches.size() > 1) {
            String[] labels = new String[matches.size()];
            for (int i = 0; i < matches.size(); i++) {
                labels[i] = matches.get(i).loadLabel(getPackageManager()).toString();
            }
            new AlertDialog.Builder(this)
                    .setTitle("कौन-सा ऐप खोलना है?")
                    .setItems(labels, (dialog, which) -> launchResolvedApp(matches.get(which)))
                    .setNegativeButton("रद्द करें", null)
                    .show();
            return true;
        }
        launchResolvedApp(matches.get(0));
        return true;
    }

    private void launchResolvedApp(ResolveInfo info) {
        try {
            Intent launch = new Intent(Intent.ACTION_MAIN);
            launch.addCategory(Intent.CATEGORY_LAUNCHER);
            launch.setClassName(info.activityInfo.packageName, info.activityInfo.name);
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(launch);
            reply(info.loadLabel(getPackageManager()).toString() + " खोल रहा हूँ।");
        } catch (Exception e) {
            reply("यह ऐप अभी नहीं खुल सका।");
        }
    }

    private void openSystemApp(String category, String appName) {
        try {
            Intent launch = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, category);
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(launch);
            reply(appName + " खोल रहा हूँ।");
        } catch (Exception e) {
            reply(appName + " खोलने के लिए यह ऐप आपके फोन में उपलब्ध नहीं है।");
        }
    }

    private boolean handleSocialActionNavigation(String raw, String q) {
        boolean instagramFollow = (q.contains("instagram") || q.contains("इंस्टाग्राम"))
                && (q.contains("follow") || q.contains("फॉलो"));
        boolean youtubeSubscribe = (q.contains("youtube") || q.contains("यूट्यूब"))
                && (q.contains("subscribe") || q.contains("सब्सक्राइब"));
        if (!instagramFollow && !youtubeSubscribe) return false;

        String target = raw.replaceFirst("(?i)^.*?(instagram|इंस्टाग्राम|youtube|यूट्यूब)\\s*(पर)?\\s*", "");
        target = target.replaceFirst("(?i)\\s*(को\\s*)?(follow|फॉलो|subscribe|सब्सक्राइब).*$", "");
        target = target.replaceFirst("(?i)\\s*(करो|करना|कर दो|कर दीजिए|कर देना)$", "").trim();
        target = target.replaceAll("^[\\s:：,]+|[\\s,।!?]+$", "");

        if (target.isEmpty()) {
            reply(instagramFollow
                    ? "कृपया Instagram का सही @username बताइए।"
                    : "कृपया YouTube चैनल का @handle या नाम बताइए।");
            return true;
        }

        final String destination;
        final String actionName;
        if (instagramFollow) {
            if (target.startsWith("http://") || target.startsWith("https://")) {
                destination = target;
            } else {
                String handle = target.startsWith("@") ? target.substring(1) : target;
                if (handle.contains(" ")) {
                    reply("Instagram के लिए कृपया सही @username बताइए, ताकि गलत प्रोफाइल न खुले।");
                    return true;
                }
                destination = "https://www.instagram.com/" + Uri.encode(handle) + "/";
            }
            actionName = "Instagram प्रोफाइल";
        } else {
            if (target.startsWith("http://") || target.startsWith("https://")) {
                destination = target;
            } else if (target.startsWith("@")) {
                destination = "https://www.youtube.com/" + Uri.encode(target);
            } else {
                destination = "https://www.youtube.com/results?search_query=" + Uri.encode(target);
            }
            actionName = "YouTube चैनल";
        }

        String instruction = instagramFollow
                ? "मैं संबंधित Instagram प्रोफाइल खोलूँगा। प्रोफाइल सही होने की जाँच करके Follow बटन आपको स्वयं दबाना होगा।"
                : "मैं संबंधित YouTube चैनल या खोज परिणाम खोलूँगा। सही चैनल जाँचकर Subscribe बटन आपको स्वयं दबाना होगा।";
        new AlertDialog.Builder(this)
                .setTitle(actionName + " खोलें?")
                .setMessage(instruction + "\\n\\nक्या आगे बढ़ें?")
                .setPositiveButton("हाँ, खोलें", (dialog, which) -> {
                    openWeb(destination);
                    reply(actionName + " खोल दिया है। कार्रवाई पूरी करने से पहले सही अकाउंट/चैनल जाँच लें।");
                })
                .setNegativeButton("रद्द करें", null)
                .show();
        return true;
    }

    private boolean handleSocialCommand(String raw, String q) {
        if ((q.contains("whatsapp") || q.contains("व्हाट्सएप") || q.contains("व्हाट्स अप"))
                && (q.contains("लिखो") || q.contains("लिखकर") || q.contains("भेजो")
                    || q.contains("message") || q.contains("send"))) {
            String message = raw.replaceFirst("(?i).*?(लिखकर|लिखो|message|send|भेजो)\\s*", "").trim();
            if (message.isEmpty()) {
                reply("कृपया बताइए WhatsApp पर क्या लिखना है।");
                return true;
            }
            new AlertDialog.Builder(this)
                    .setTitle("WhatsApp संदेश तैयार है")
                    .setMessage("यह संदेश साझा करने के लिए तैयार है:\\n\\n" + message
                            + "\\n\\nआगे WhatsApp में संपर्क चुनकर भेजने से पहले संदेश जाँच लें।")
                    .setPositiveButton("WhatsApp खोलें", (d, w) -> {
                        try {
                            Intent share = new Intent(Intent.ACTION_SEND);
                            share.setType("text/plain");
                            share.putExtra(Intent.EXTRA_TEXT, message);
                            share.setPackage("com.whatsapp");
                            startActivity(share);
                        } catch (Exception e) {
                            Intent share = new Intent(Intent.ACTION_SEND);
                            share.setType("text/plain");
                            share.putExtra(Intent.EXTRA_TEXT, message);
                            startActivity(Intent.createChooser(share, "संदेश साझा करें"));
                        }
                    })
                    .setNegativeButton("रद्द करें", null)
                    .show();
            return true;
        }

        if ((q.contains("gmail") || q.contains("जीमेल") || q.contains("ईमेल"))
                && (q.contains("खोल") || q.contains("open"))) {
            openSystemApp(Intent.CATEGORY_APP_EMAIL, "ईमेल ऐप");
            return true;
        }
        if ((q.contains("calculator") || q.contains("कैलकुलेटर") || q.contains("गणना ऐप"))
                && (q.contains("खोल") || q.contains("open"))) {
            openSystemApp(Intent.CATEGORY_APP_CALCULATOR, "कैलकुलेटर");
            return true;
        }
        if ((q.contains("chrome") || q.contains("ब्राउज़र") || q.contains("browser"))
                && (q.contains("खोल") || q.contains("open"))) {
            openSystemApp(Intent.CATEGORY_APP_BROWSER, "ब्राउज़र");
            return true;
        }
        if ((q.contains("instagram") || q.contains("इंस्टाग्राम"))
                && (q.contains("खोल") || q.contains("open"))) {
            openApp("com.instagram.android", "Instagram", "https://www.instagram.com/");
            return true;
        }
        if (q.contains("facebook") || q.contains("फेसबुक")) {
            openApp("com.facebook.katana", "Facebook", "https://www.facebook.com/");
            return true;
        }
        if (q.contains("whatsapp") || q.contains("व्हाट्सएप") || q.contains("व्हाट्स अप")
                || q.contains("व्हाट्सअप") || q.contains("व्हाट्स एप") || q.contains("वाट्सएप")
                || q.contains("व्हाट्सऐप")) {
            // Support both the regular and Business editions; prefer the regular app.
            openInstalledApp(new String[]{"com.whatsapp", "com.whatsapp.w4b"},
                    "WhatsApp", "https://www.whatsapp.com/");
            return true;
        }
        if (q.contains("youtube") || q.contains("यूट्यूब")) {
            String term = raw.replaceFirst("(?i)youtube|यूट्यूब", "")
                    .replaceFirst("(?i)^\\s*पर\\s*", "")
                    .replaceFirst("(?i)\\s*(पर)?\\s*(search|सर्च|खोजो|ढूँढो|ढूंढो)\\s*", " ")
                    .trim();
            String url = term.isEmpty() ? "https://www.youtube.com/"
                    : "https://www.youtube.com/results?search_query=" + Uri.encode(term);
            openWeb(url);
            reply(term.isEmpty() ? "YouTube खोल रहा हूँ।" : term + " के लिए YouTube खोज खोल रहा हूँ।");
            return true;
        }
        return false;
    }

    // Safe self-diagnostics and recovery: repairs only this app's own listening state.
    private boolean handleSelfMaintenanceCommand(String q) {
        boolean repair = q.contains("खुद को ठीक") || q.contains("अपना सिस्टम ठीक")
                || q.contains("self repair") || q.contains("repair yourself")
                || q.contains("सिस्टम सुधार");
        boolean check = q.contains("सिस्टम जाँच") || q.contains("सिस्टम जांच")
                || q.contains("अपनी स्थिति बताओ") || q.contains("self check")
                || q.contains("system check") || q.contains("डायग्नोस्टिक");
        if (!repair && !check) return false;

        if (repair) {
            voiceLoopEnabled = true;
            awaitingCommand = false;
            if (listeningRestart != null) mainHandler.removeCallbacks(listeningRestart);
            listeningRestart = null;
            recognitionActive = false;
            if (recognizer != null) {
                try { recognizer.cancel(); } catch (Exception ignored) {}
                try { recognizer.destroy(); } catch (Exception ignored) {}
                recognizer = null;
            }
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                    != PackageManager.PERMISSION_GRANTED) {
                status("माइक्रोफोन अनुमति चाहिए");
                reply("मैंने अपनी वॉइस प्रक्रिया रीसेट कर दी है। माइक्रोफोन अनुमति अभी नहीं मिली है, इसलिए आवाज़ शुरू करने से पहले अनुमति माँगूँगी।");
                requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_AUDIO);
                return true;
            }
            try {
                stopVoiceService();
                startVoiceService();
                status("JARVIS अपना सिस्टम जाँचकर फिर शुरू कर रहा है");
                scheduleListening(900);
                reply("मैंने अपनी सुनने की प्रक्रिया रीसेट की है और सुरक्षित रिकवरी शुरू कर दी है।");
            } catch (Exception e) {
                status("रिकवरी पूरी नहीं हो सकी");
                reply("मैं इस हिस्से को अपने-आप ठीक नहीं कर पाई। कृपया ऐप बंद करके दोबारा खोलें।");
            }
            return true;
        }

        boolean mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED;
        boolean speech = SpeechRecognizer.isRecognitionAvailable(this);
        boolean voice = ttsReady;
        String report = "JARVIS सिस्टम जाँच:\\n"
                + "माइक्रोफोन अनुमति: " + (mic ? "उपलब्ध" : "नहीं मिली") + "\\n"
                + "Speech Recognition: " + (speech ? "उपलब्ध" : "उपलब्ध नहीं") + "\\n"
                + "बोलने की सेवा (TTS): " + (voice ? "तैयार" : "तैयार नहीं") + "\\n"
                + "वॉइस लूप: " + (voiceLoopEnabled ? "चालू" : "स्लीप मोड");
        status("सिस्टम जाँच पूरी");
        reply(report);
        return true;
    }

    private void handleCommand(String raw) {
        showCommandEffect(raw);
        String q = raw.toLowerCase(Locale.ROOT).trim();
        addLine("आप", raw);

        if (handleSelfMaintenanceCommand(q)) return;

        if (q.contains("बंद हो जाओ") || q.contains("अब बंद हो") ||
                q.contains("सो जाओ") || q.contains("सुनना बंद") ||
                q.contains("stop listening") || q.contains("go to sleep") ||
                q.equals("sleep") || q.contains("shut down listening")) {
            // Keep the service alive in wake-word-only mode. The user can reactivate
            // JARVIS by voice from this screen or any other foreground app.
            voiceLoopEnabled = true;
            prefs.edit().putBoolean("voice_enabled", true)
                    .putBoolean("continuous_command_mode", false)
                    .putBoolean("voice_user_disabled", false).apply();
            awaitingCommand = false;
            if (listeningRestart != null) mainHandler.removeCallbacks(listeningRestart);
            listeningRestart = null;
            recognitionActive = false;
            if (recognizer != null) {
                try { recognizer.cancel(); recognizer.destroy(); } catch (Exception ignored) {}
                recognizer = null;
            }
            startVoiceService();
            status("JARVIS स्लीप मोड में है — केवल JARVIS wake word सुनेगा");
            addLine("JARVIS", "जी सर। अब मैं केवल JARVIS कहकर दोबारा चालू करने का इंतज़ार करूँगा।");
            if (ttsReady) {
                tts.speak("जी सर। अब मैं केवल JARVIS कहकर दोबारा चालू होने का इंतज़ार करूँगा।",
                        TextToSpeech.QUEUE_FLUSH, null, "jarvis_sleep_ack");
            }
            mainHandler.postDelayed(() -> {
                if (voiceLoopEnabled && !isFinishing()) setBackgroundWakeListening(true);
            }, ttsReady ? 1700 : 300);
            return;
        }

        if (q.contains("मेरा नाम") && !q.contains("क्या") && (q.contains("याद रखना") || q.contains("याद रखो"))) {
            java.util.regex.Matcher nameMatcher =
                    java.util.regex.Pattern.compile("मेरा नाम\\s+(.+?)\\s+है").matcher(raw);
            if (nameMatcher.find()) {
                String name = nameMatcher.group(1).trim();
                if (!name.isEmpty()) {
                    if (!prefs.getBoolean("memory_enabled", false)) {
                        reply("सर, मेमोरी की अनुमति अभी बंद है। पहले मेमोरी अनुमति चालू करें, फिर नाम याद रखने को कहें।");
                        return;
                    }
                    prefs.edit().putString("name", name).apply();
                    String remaining = raw.substring(nameMatcher.end())
                            .replaceFirst("^[\\s।,!?]+", "").trim();
                    if (remaining.isEmpty()) {
                        reply("ठीक है, मैं आपका नाम " + name + " याद रखूँगा।");
                        return;
                    }
                    raw = remaining;
                    q = raw.toLowerCase(Locale.ROOT).trim();
                } else {
                    reply("कृपया अपना नाम साफ-साफ बताइए।");
                    return;
                }
            } else if (q.contains("याद")) {
                reply("कृपया कहें, मेरा नाम सूरज है।");
                return;
            }
        }
        if (q.contains("मेरा नाम") && !q.contains("क्या") && q.contains("है") && !q.contains("याद")) {
            reply("जी सर, मैं इसे अभी स्थायी मेमोरी में सेव नहीं करूँगी। अगर आप चाहते हैं कि मैं याद रखूँ, तो मेमोरी अनुमति चालू करके 'इसे याद रखना' कहें।");
            return;
        }
        if (q.contains("मेरा नाम क्या") || q.contains("मुझे क्या नाम")) {
            String name = prefs.getString("name", "");
            reply(name.isEmpty() ? "आपने अभी अपना नाम नहीं बताया है।" : "आपका नाम " + name + " है।");
            return;
        }
        String time = timeAnswer(q);
        if (time != null) {
            reply(time);
            return;
        }
        String timer = timerAnswer(q);
        if (timer != null) {
            reply(timer);
            return;
        }
        String smallTalk = smallTalkAnswer(q);
        if (smallTalk != null) {
            reply(smallTalk);
            return;
        }
        String calculation = mathAnswer(q);
        if (calculation != null) {
            reply(calculation);
            return;
        }
        if (handleGenericAppLaunch(raw)) return;
        if (handleSocialActionNavigation(raw, q)) return;
        if (handleSocialCommand(raw, q)) return;

        if ((q.contains("ईमेल लिखो") || q.contains("email draft") || q.contains("नोट लिखो")
                || q.contains("message draft") || q.contains("संदेश तैयार करो"))
                && !q.contains("whatsapp") && !q.contains("व्हाट्सएप")) {
            String draft = raw.replaceFirst("(?i).*?(ईमेल लिखो|email draft|नोट लिखो|message draft|संदेश तैयार करो)\\s*", "").trim();
            if (draft.isEmpty()) {
                reply("सर, कृपया बताइए कि ईमेल या नोट में क्या लिखना है।");
                return;
            }
            Intent share = new Intent(Intent.ACTION_SEND);
            share.setType("text/plain");
            share.putExtra(Intent.EXTRA_TEXT, draft);
            startActivity(Intent.createChooser(share, "ड्राफ्ट किस ऐप में खोलना है?"));
            reply("ड्राफ्ट तैयार है। सूची से ऐप चुनें और भेजने या सेव करने से पहले जाँच लें।");
            return;
        }

        if (q.contains("यूट्यूब")) {
            String term = raw.replaceFirst("यूट्यूब", "")
                    .replaceFirst("(?i)^\\s*पर\\s*", "")
                    .replaceFirst("(?i)\\s*(पर)?\\s*(सर्च|खोजो|ढूँढो|ढूंढो)\\s*", " ")
                    .trim();
            if (term.isEmpty()) {
                openWeb("https://www.youtube.com");
                reply("यूट्यूब खोल रहा हूँ।");
            } else {
                openWeb("https://www.youtube.com/results?search_query=" + Uri.encode(term));
                reply(term + " के लिए YouTube खोज खोल रहा हूँ।");
            }
            return;
        }
        if (q.startsWith("search ") || q.startsWith("google ") || q.contains("search for ")) {
            String term = raw.replaceFirst("(?i)^\\s*(search for|search|google)\\s*", "").trim();
            if (!term.isEmpty()) {
                openWeb("https://www.google.com/search?q=" + Uri.encode(term));
                reply("Searching the web for " + term);
            } else {
                openWeb("https://www.google.com/");
                reply("Opening Google search.");
            }
            return;
        }
        if (q.contains("मैप") || q.contains("नक्शा") || q.contains("maps") || q.contains("map")) {
            openWeb("https://maps.google.com");
            reply("गूगल मैप खोल रहा हूँ।");
            return;
        }
        if (q.startsWith("सर्च ") || q.startsWith("खोजो ") || q.contains("गूगल पर")) {
            String term = raw.replaceFirst("(?i)गूगल पर", "").replaceFirst("(?i)^सर्च", "").replaceFirst("(?i)^खोजो", "").trim();
            if (term.isEmpty()) term = raw;
            openWeb("https://www.google.com/search?q=" + Uri.encode(term));
            reply(term + " के लिए वेब सर्च खोल रहा हूँ।");
            return;
        }
        if (q.contains("भूल जाओ") || q.contains("मेमोरी साफ")) {
            prefs.edit().remove("name").apply();
            aiHistory = new JSONArray();
            reply("जी सर, सेव किया गया नाम और इस सत्र की बातचीत का संदर्भ साफ कर दिया है।");
            return;
        }
        if (q.matches("(नमस्ते|नमस्कार|हेलो|हाय)[!,. ]*")) {
            String name = prefs.getString("name", "");
            reply("नमस्ते " + (name.isEmpty() ? "" : name) + "! बताइए, मैं आपकी क्या मदद करूँ?");
            return;
        }
        if (q.contains("टीम को काम") || q.contains("एजेंटों में बाँटो") || q.contains("ai team")) {
            runManagerTask(raw);
            return;
        }
        if (handleAccessibilityCommand(raw, q)) return;
        askAI(raw);
    }


    private void showTeamWorkspace() {
        String token = DeviceVault.load(this);
        if (token == null || token.isEmpty()) { showPairingDialog(); return; }
        showManagerGoalDialog();
    }
    private void showPairingDialog() {
        EditText code = new EditText(this);
        code.setSingleLine(true);
        code.setHint("Cloudflare का one-time pairing code");
        new AlertDialog.Builder(this).setTitle("JARVIS — सुरक्षित डिवाइस जोड़ें")
                .setMessage("Pairing code केवल ऐप में दर्ज करें। इसे चैट में साझा न करें।")
                .setView(code).setPositiveButton("जोड़ें", (d, w) -> {
                    String supplied = code.getText().toString().trim();
                    if (supplied.isEmpty()) { reply("Pairing code खाली है।"); return; }
                    pairWorkspaceDevice(supplied);
                }).setNegativeButton("रद्द करें", null).show();
    }
    private void pairWorkspaceDevice(String pairingCode) {
        networkExecutor.execute(() -> {
            try {
                JSONObject body = new JSONObject();
                body.put("pairingCode", pairingCode);
                body.put("deviceName", "JARVIS Android");
                JSONObject result = workspaceRequest("/api/pair", body, null);
                String token = result.optString("token", "");
                if (token.isEmpty()) throw new Exception("सर्वर ने सुरक्षित डिवाइस टोकन नहीं दिया।");
                DeviceVault.save(this, token);
                mainHandler.post(() -> new AlertDialog.Builder(this).setTitle("डिवाइस जुड़ गया")
                        .setMessage("क्या सीमित AI टीम अनुमति चालू करें? टीम 2–4 टेक्स्ट कार्य समानांतर करेगी। यह संदेश भेजना, पोस्ट करना, खरीदना या फोन का नियंत्रण नहीं करेगी। सीमा: अधिकतम 50 उप-कार्य प्रतिदिन।")
                        .setPositiveButton("टीम अनुमति चालू करें", (d, w) -> activateTeamPermissions(token))
                        .setNegativeButton("अभी नहीं", (d, w) -> reply("डिवाइस सुरक्षित रूप से जुड़ गया है। AI टीम अनुमति अभी बंद है।")).show());
            } catch (Exception e) {
                mainHandler.post(() -> reply("डिवाइस नहीं जुड़ सका: " + safeError(e)));
            }
        });
    }
    private void activateTeamPermissions(String token) {
        networkExecutor.execute(() -> {
            try {
                JSONObject grant = new JSONObject();
                grant.put("action", "activate_defaults");
                workspaceRequest("/api/admin/permissions", grant, token);
                JSONObject feature = new JSONObject();
                feature.put("key", "employee_beta");
                feature.put("enabled", true);
                workspaceRequest("/api/admin/features", feature, token);
                mainHandler.post(() -> {
                    reply("AI टीम की सीमित टेक्स्ट-कार्य अनुमति चालू है। बाहरी ऐप कार्रवाई, संदेश भेजना और पैसे से जुड़े काम बंद रहेंगे।");
                    showManagerGoalDialog();
                });
            } catch (Exception e) { mainHandler.post(() -> reply("टीम अनुमति चालू नहीं हुई: " + safeError(e))); }
        });
    }
    private void showManagerGoalDialog() {
        EditText goal = new EditText(this);
        goal.setSingleLine(false);
        goal.setMinLines(3);
        goal.setHint("उदाहरण: मेरे ऐप के लिए टेस्ट प्लान और सुधार सूची बनाओ");
        new AlertDialog.Builder(this).setTitle("JARVIS — AI टीम को काम दें")
                .setMessage("JARVIS काम को 2–4 विशेषज्ञ एजेंटों में बाँटेगा। वे वास्तविक टेक्स्ट परिणाम देंगे और JARVIS उनकी समीक्षा करेगा।")
                .setView(goal).setPositiveButton("टीम चलाएँ", (d, w) -> {
                    String task = goal.getText().toString().trim();
                    if (!task.isEmpty()) runManagerTask(task);
                }).setNegativeButton("रद्द करें", null).show();
    }
    private void runManagerTask(String goal) {
        String token = DeviceVault.load(this);
        if (token == null || token.isEmpty()) { reply("AI टीम चलाने से पहले Settings में सुरक्षित डिवाइस जोड़ें।"); showPairingDialog(); return; }
        if (goal == null || goal.trim().isEmpty()) { showManagerGoalDialog(); return; }
        reply("JARVIS आपकी टीम का काम बाँट रही है।");
        networkExecutor.execute(() -> {
            try {
                JSONObject planBody = new JSONObject();
                planBody.put("goal", goal.trim());
                JSONObject plan = workspaceRequest("/api/manager/plan", planBody, token);
                String batchId = plan.optString("batch_id", "");
                if (batchId.isEmpty()) throw new Exception(plan.optString("error", "टीम योजना नहीं मिली।"));
                JSONObject runBody = new JSONObject();
                runBody.put("batchId", batchId);
                JSONObject result = workspaceRequest("/api/manager/run", runBody, token);
                String review = result.optString("review", "").trim();
                if (review.isEmpty()) review = "टीम ने काम चलाया, लेकिन अंतिम समीक्षा खाली मिली।";
                String finalReview = review;
                mainHandler.post(() -> reply("टीम का काम पूरा हुआ। JARVIS की समीक्षा:\n" + finalReview));
            } catch (Exception e) { mainHandler.post(() -> reply("AI टीम अभी काम पूरा नहीं कर सकी: " + safeError(e))); }
        });
    }
    private JSONObject workspaceRequest(String path, JSONObject payload, String token) throws Exception {
        HttpURLConnection connection = null;
        try {
            URL url = new URL(WORKSPACE_API_BASE + path);
            connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(20000);
            connection.setReadTimeout(90000);
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            if (token != null && !token.isEmpty()) connection.setRequestProperty("Authorization", "Bearer " + token);
            byte[] bytes = payload.toString().getBytes("UTF-8");
            try (OutputStream out = connection.getOutputStream()) { out.write(bytes); }
            int statusCode = connection.getResponseCode();
            InputStream stream = statusCode >= 200 && statusCode < 300 ? connection.getInputStream() : connection.getErrorStream();
            if (stream == null) throw new Exception("सर्वर से जवाब नहीं मिला (HTTP " + statusCode + ")।");
            StringBuilder text = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, "UTF-8"))) {
                String line;
                while ((line = reader.readLine()) != null) text.append(line);
            }
            JSONObject response = new JSONObject(text.toString());
            if (statusCode < 200 || statusCode >= 300 || !response.optBoolean("ok", false))
                throw new Exception(response.optString("error", "HTTP " + statusCode));
            return response;
        } finally { if (connection != null) connection.disconnect(); }
    }
    private String safeError(Exception e) {
        String message = e == null ? "" : e.getMessage();
        if (message == null || message.trim().isEmpty()) return "कनेक्शन या सर्वर में समस्या है।";
        return message.length() > 260 ? message.substring(0, 260) : message;
    }
    private boolean isAccessibilityEnabled() {
        String enabled = android.provider.Settings.Secure.getString(getContentResolver(),
                android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        return enabled != null && enabled.contains(getPackageName() + "/" + JarvisAccessibilityService.class.getName());
    }
    private void showAccessibilitySetup() {
        boolean enabled = isAccessibilityEnabled();
        String message = enabled
                ? "फोन नियंत्रण अनुमति चालू है। आपके स्पष्ट वॉइस कमांड पर JARVIS मौजूदा ऐप में दिखाई दे रहे एकदम मेल खाते विकल्प पर टैप या स्क्रीन स्वाइप कर सकता है। पासवर्ड बॉक्स और भेजें/खरीदें/डिलीट जैसे संवेदनशील बटन सुरक्षित रूप से रोके गए हैं।"
                : "फोन नियंत्रण के लिए Android Accessibility अनुमति जरूरी है। यह संवेदनशील अनुमति है। JARVIS इसे अपने-आप चालू नहीं कर सकता। Android Settings में जाकर JARVIS को स्वयं सक्षम करें।";
        new AlertDialog.Builder(this).setTitle("JARVIS — फोन नियंत्रण").setMessage(message)
                .setPositiveButton(enabled ? "ठीक है" : "Accessibility Settings खोलें", (d, w) -> {
                    if (!enabled) try { startActivity(new Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)); }
                    catch (Exception e) { reply("Accessibility Settings नहीं खुल सकीं।"); }
                }).setNegativeButton("बंद करें", null).show();
    }
    private boolean handleAccessibilityCommand(String raw, String normalized) {
        String direction = null;
        boolean scrollCommand = normalized.contains("स्वाइप") || normalized.contains("स्क्रॉल")
                || normalized.contains("स्क्रोल") || normalized.contains("scroll")
                || normalized.contains("swipe");
        if (scrollCommand) {
            if (normalized.contains("ऊपर") || normalized.contains("up")) direction = "up";
            else if (normalized.contains("नीचे") || normalized.contains("down")) direction = "down";
            else if (normalized.contains("बाएँ") || normalized.contains("बायें")
                    || normalized.contains("बाएं") || normalized.contains("left")) direction = "left";
            else if (normalized.contains("दाएँ") || normalized.contains("दायें")
                    || normalized.contains("दाएं") || normalized.contains("right")) direction = "right";
            else direction = "down";

            if (!isAccessibilityEnabled()) {
                reply("स्क्रीन स्क्रॉल करने के लिए पहले Settings में JARVIS की Accessibility अनुमति चालू करें।");
                showAccessibilitySetup();
                return true;
            }
            boolean ok = JarvisAccessibilityService.scrollOrSwipe(direction);
            String directionHindi = direction.equals("up") ? "ऊपर" : direction.equals("down") ? "नीचे"
                    : direction.equals("left") ? "बाएँ" : "दाएँ";
            reply(ok ? "स्क्रीन " + directionHindi + " स्क्रॉल कर दी।"
                    : "स्क्रॉल नहीं हो सका। Accessibility अनुमति और सक्रिय स्क्रीन जाँचें।");
            return true;
        }

        // Voice commands may say "Suraj Porwal par dabao", "click Suraj Porwal",
        // or "Suraj Porwal par tap karo". Only a unique visible label is actionable.
        java.util.regex.Matcher clickSuffix = java.util.regex.Pattern.compile(
                "^(?:इस स्क्रीन पर\\s*)?(.+?)\\s*(?:पर\\s*)?(?:क्लिक करो|क्लिक करें|क्लिक|दबाओ|दबा दो|दबाएँ|दबाइए|प्रेस करो|प्रेस|click|tap|press)(?:\\s*करो|\\s*करें)?$",
                java.util.regex.Pattern.CASE_INSENSITIVE).matcher(raw.trim());
        java.util.regex.Matcher clickPrefix = java.util.regex.Pattern.compile(
                "^(?:click|tap|press)\\s+(.+?)$", java.util.regex.Pattern.CASE_INSENSITIVE).matcher(raw.trim());
        String target = null;
        if (clickSuffix.matches()) target = clickSuffix.group(1).trim();
        else if (clickPrefix.matches()) target = clickPrefix.group(1).trim();

        if (target != null && !target.isEmpty()) {
            if (!isAccessibilityEnabled()) {
                reply("स्क्रीन पर टैप करने के लिए पहले Settings में JARVIS की Accessibility अनुमति चालू करें।");
                showAccessibilitySetup();
                return true;
            }
            boolean ok = JarvisAccessibilityService.clickVisibleText(target);
            reply(ok ? "स्क्रीन पर “" + target + "” दबा दिया।"
                    : "“" + target + "” नाम का एक साफ़ और अकेला क्लिक करने योग्य विकल्प नहीं मिला।");
            return true;
        }

        java.util.regex.Matcher type = java.util.regex.Pattern.compile(
                "(?:फोकस किए गए बॉक्स में|खुले टेक्स्ट बॉक्स में)\\s*(.+?)\\s*(?:लिखो|लिखें|type)",
                java.util.regex.Pattern.CASE_INSENSITIVE).matcher(raw.trim());
        if (type.matches()) {
            String value = type.group(1).trim();
            new AlertDialog.Builder(this).setTitle("टेक्स्ट लिखने की पुष्टि")
                    .setMessage("क्या JARVIS फोकस किए गए सामान्य टेक्स्ट बॉक्स में यह लिखे?\\n\\n" + value)
                    .setPositiveButton("हाँ, लिखो", (d, w) -> {
                        if (!isAccessibilityEnabled()) { showAccessibilitySetup(); return; }
                        boolean ok = JarvisAccessibilityService.typeIntoFocusedField(value);
                        reply(ok ? "टेक्स्ट भर दिया है। भेजने या सेव करने से पहले खुद जाँच लें।" : "कोई सुरक्षित फोकस किया हुआ टेक्स्ट बॉक्स नहीं मिला।");
                    }).setNegativeButton("रद्द करें", null).show();
            return true;
        }
        return false;
    }

    private void askAI(String question) {
    if (waitingForAI) {
        reply("एक जवाब अभी तैयार हो रहा है। कृपया थोड़ी देर रुकें।");
        return;
    }

    waitingForAI = true;
    addLine("JARVIS", "आपका जवाब तैयार कर रही हूँ...");

    networkExecutor.execute(() -> {
        String answer;

        try {
            answer = sendToAI(question);
        } catch (Exception e) {
            answer = "माफ़ कीजिए, अभी AI सर्वर से कनेक्शन नहीं हो पाया। इंटरनेट जाँचकर फिर कोशिश करें।";
        }

        final String finalAnswer = answer;

        mainHandler.post(() -> {
            waitingForAI = false;

            if (!isFinishing()) {
                reply(finalAnswer);
            }
        });
    });
}

private String sendToAI(String question) throws Exception {
    HttpURLConnection connection = null;

    try {
        URL url = new URL(AI_API_URL);
        connection = (HttpURLConnection) url.openConnection();

        connection.setRequestMethod("POST");
        connection.setConnectTimeout(20000);
        connection.setReadTimeout(40000);
        connection.setDoOutput(true);

        connection.setRequestProperty(
                "Content-Type", "application/json; charset=UTF-8"
        );

        JSONObject payload = new JSONObject();
        payload.put("message",
                "आप JARVIS हैं, एक सक्षम, विनम्र और संक्षिप्त हिंदी-प्रथम AI सहायक। उपयोगकर्ता के वास्तविक अनुरोध का सीधे समाधान दें; अपनी क्षमताओं की सूची तभी दें जब पूछा जाए। आप सामान्य ज्ञान और किसी भी विषय के सवालों का उत्तर दें; ईमेल, संदेश, नोट और डॉक्यूमेंट के उपयोगी मसौदे लिखें; योजनाएँ, टू-डू सूची और शेड्यूल बनाएँ; अनुवाद तथा भाषा-सुधार करें; प्रोग्रामिंग कोड लिखें, समझाएँ और डिबग करें। आवश्यक जानकारी न हो तो केवल सबसे जरूरी एक सवाल पूछें। जवाब स्पष्ट, सही, व्यवस्थित और जरूरत के अनुसार उदाहरण सहित दें। तथ्य निश्चित न हों तो अनिश्चितता बताएँ। यह दावा न करें कि आपने ईमेल भेजा, फाइल सेव की, वेबसाइट बदली या कोई बाहरी कार्रवाई की है, जब तक ऐप ने सचमुच वह कार्रवाई न की हो। उपयोगकर्ता के प्रश्न का उत्तर दें: " + question);

        JSONArray recentHistory = new JSONArray();

        int start = Math.max(0, aiHistory.length() - 10);

        for (int i = start; i < aiHistory.length(); i++) {
            recentHistory.put(aiHistory.getJSONObject(i));
        }

        payload.put("history", recentHistory);

        byte[] body = payload.toString().getBytes("UTF-8");

        try (OutputStream output = connection.getOutputStream()) {
            output.write(body);
            output.flush();
        }

        int responseCode = connection.getResponseCode();

        InputStream stream;

        if (responseCode >= 200 && responseCode < 300) {
            stream = connection.getInputStream();
        } else {
            stream = connection.getErrorStream();
        }

        if (stream == null) {
            throw new Exception("AI server response नहीं मिला।");
        }

        StringBuilder responseText = new StringBuilder();

        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(stream, "UTF-8"))) {

            String line;

            while ((line = reader.readLine()) != null) {
                responseText.append(line);
            }
        }

        JSONObject result = new JSONObject(responseText.toString());

        if (responseCode < 200 || responseCode >= 300
                || !result.optBoolean("ok", false)) {
            throw new Exception(
                    result.optString("error", "AI server error")
            );
        }

        String answer = result.optString("reply", "").trim();

        if (answer.isEmpty()) {
            throw new Exception("AI का जवाब खाली मिला।");
        }

        aiHistory.put(new JSONObject()
                .put("role", "user")
                .put("text", question));

        aiHistory.put(new JSONObject()
                .put("role", "model")
                .put("text", answer));

        if (aiHistory.length() > 20) {
            JSONArray trimmedHistory = new JSONArray();

            for (int i = aiHistory.length() - 20;
                 i < aiHistory.length(); i++) {
                trimmedHistory.put(aiHistory.getJSONObject(i));
            }

            aiHistory = trimmedHistory;
        }

        return answer;

    } finally {
        if (connection != null) {
            connection.disconnect();
        }
    }
}

    private void toggleMemory(Button button) {
        boolean enabled = prefs.getBoolean("memory_enabled", false);
        if (enabled) {
            new AlertDialog.Builder(this)
                    .setTitle("मेमोरी अनुमति बंद करें?")
                    .setMessage("बंद करने पर JARVIS नई निजी जानकारी स्थायी रूप से सेव नहीं करेगा। पहले से सेव नाम हटाना है?")
                    .setPositiveButton("बंद करें और नाम हटाएँ", (d, w) -> {
                        prefs.edit().putBoolean("memory_enabled", false).remove("name").apply();
                        button.setText("🧠 मेमोरी: अनुमति बंद");
                        reply("जी सर, मेमोरी अनुमति बंद कर दी है और सेव नाम हटा दिया है।");
                    })
                    .setNegativeButton("केवल बंद करें", (d, w) -> {
                        prefs.edit().putBoolean("memory_enabled", false).apply();
                        button.setText("🧠 मेमोरी: अनुमति बंद");
                        reply("जी सर, नई मेमोरी सेव करना बंद कर दिया है।");
                    })
                    .setNeutralButton("रद्द करें", null)
                    .show();
        } else {
            new AlertDialog.Builder(this)
                    .setTitle("मेमोरी की अनुमति")
                    .setMessage("अनुमति देने पर JARVIS केवल वही निजी जानकारी सेव करेगा जिसे आप साफ तौर पर 'याद रखना' कहेंगे। अनुमति कभी भी बंद कर सकते हैं।")
                    .setPositiveButton("अनुमति दें", (d, w) -> {
                        prefs.edit().putBoolean("memory_enabled", true).apply();
                        button.setText("🧠 मेमोरी: अनुमति चालू");
                        reply("जी सर, मेमोरी अनुमति चालू है। अब केवल आपके स्पष्ट निर्देश पर जानकारी याद रखूँगा।");
                    })
                    .setNegativeButton("नहीं", null)
                    .show();
        }
    }

    private void showCompanyControl() {
        String message = "कंपनी का अधिकार क्रम\n\n"
                + "आप — Owner / CEO / Final Authority\n"
                + "JARVIS — Chief AI Manager\n"
                + "AI Employees — Arohi की टीम\n\n"
                + "JARVIS आपके निर्देश लेगा, काम को विभागों में बाँटेगा और आपको रिपोर्ट देगी। "
                + "बाहरी या संवेदनशील कार्रवाई से पहले आपकी स्पष्ट मंजूरी जरूरी होगी।\n\n"
                + "टीम के वास्तविक parallel AI agents और सर्वर-आधारित task execution अगले विकास चरण में जोड़े जाएँगे; यह स्क्रीन अभी अधिकार और नियंत्रण का आधार है।";
        new AlertDialog.Builder(this)
                .setTitle("👑 JARVIS Company")
                .setMessage(message)
                .setPositiveButton("ठीक है", null)
                .show();
    }

    private void openWeb(String url) {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(this, "लिंक नहीं खुल सका।", Toast.LENGTH_SHORT).show();
            reply("लिंक नहीं खुल सका।");
        }
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == REQ_AUDIO && results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) {
            if (voiceLoopEnabled) startVoiceService();
            if (activityResumed) startListening();
        } else if (requestCode == REQ_AUDIO) {
            Toast.makeText(this, "आवाज़ के लिए माइक्रोफोन अनुमति जरूरी है।", Toast.LENGTH_LONG).show();
        } else if (requestCode == REQ_CAMERA) {
            Toast.makeText(this, results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED
                    ? "कैमरा अनुमति चालू हो गई।" : "कैमरा अनुमति नहीं दी गई।", Toast.LENGTH_LONG).show();
        } else if (requestCode == REQ_NOTIFICATIONS) {
            Toast.makeText(this, results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED
                    ? "नोटिफिकेशन अनुमति चालू हो गई।" : "नोटिफिकेशन अनुमति नहीं दी गई।", Toast.LENGTH_LONG).show();
        }
    }

    @Override protected void onDestroy() {
        activityResumed = false;
        if (timerRunnable != null) mainHandler.removeCallbacks(timerRunnable);
        if (listeningRestart != null) mainHandler.removeCallbacks(listeningRestart);
        if (recognizer != null) {
            try { recognizer.cancel(); } catch (Exception ignored) {}
            recognizer.destroy();
        }
        if (tts != null) tts.shutdown();
        networkExecutor.shutdownNow();
        super.onDestroy();
    }
}
