package com.suraj.solidai;

import android.Manifest;
import android.app.Activity;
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

private final ExecutorService networkExecutor =
        Executors.newSingleThreadExecutor();

private final Handler mainHandler =
        new Handler(Looper.getMainLooper());

private JSONArray aiHistory = new JSONArray();
private boolean waitingForAI = false;

private Runnable timerRunnable;


    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("solid_memory", MODE_PRIVATE);
        tts = new TextToSpeech(this, this);
        buildScreen();
        if (chat.length() == 0) {
            addLine("Arohi AI", "नमस्ते सर! मैं आपकी AI मैनेजर हूँ। नीचे माइक दबाकर हिंदी में बात करें।");
        }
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

    private void buildScreen() {
        lightTheme = prefs.getBoolean("light_theme", false);
        rootLayout = new LinearLayout(this);
        rootLayout.setOrientation(LinearLayout.VERTICAL);
        rootLayout.setPadding(dp(18), dp(18), dp(18), dp(14));

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setOrientation(LinearLayout.HORIZONTAL);

        TextView title = label("AROHI AI", 26, Color.rgb(117, 157, 255));
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setLetterSpacing(0.08f);
        header.addView(title, new LinearLayout.LayoutParams(0, dp(46), 1));

        themeButton = new Button(this);
        themeButton.setText("☀️ Light");
        styleButton(themeButton, false);
        themeButton.setOnClickListener(v -> {
            lightTheme = !lightTheme;
            prefs.edit().putBoolean("light_theme", lightTheme).apply();
            applyTheme();
        });
        header.addView(themeButton, new LinearLayout.LayoutParams(dp(112), dp(42)));
        rootLayout.addView(header);

        TextView subtitle = label("आपकी हिंदी AI मैनेजर  •  OWNER / CEO CONTROL", 11, Color.rgb(160,177,220));
        subtitle.setGravity(Gravity.CENTER);
        subtitle.setPadding(0, 0, 0, dp(12));
        rootLayout.addView(subtitle, new LinearLayout.LayoutParams(-1, dp(32)));

        chatCard = new LinearLayout(this);
        chatCard.setOrientation(LinearLayout.VERTICAL);
        chatCard.setPadding(dp(6), dp(6), dp(6), dp(6));
        chatCard.setBackground(rounded(Color.rgb(18,27,52), Color.rgb(55,73,125)));

        ScrollView scroll = new ScrollView(this);
        chat = label("", 15, Color.WHITE);
        chat.setPadding(dp(14), dp(14), dp(14), dp(14));
        scroll.addView(chat);
        chatCard.addView(scroll, new LinearLayout.LayoutParams(-1, -1));
        LinearLayout.LayoutParams chatParams = new LinearLayout.LayoutParams(-1, 0, 1);
        chatParams.setMargins(0, dp(4), 0, dp(12));
        rootLayout.addView(chatCard, chatParams);

        input = new EditText(this);
        input.setSingleLine(true);
        input.setTextSize(15);
        input.setHint("  यहाँ हिंदी में अपना सवाल लिखें...");
        input.setTextColor(Color.WHITE);
        input.setHintTextColor(Color.GRAY);
        input.setPadding(dp(14), 0, dp(14), 0);
        input.setBackground(rounded(Color.rgb(19,28,53), Color.rgb(66,88,151)));
        rootLayout.addView(input, new LinearLayout.LayoutParams(-1, dp(52)));

        Button send = new Button(this);
        send.setText("➤  संदेश भेजें");
        styleButton(send, true);
        LinearLayout.LayoutParams sendParams = new LinearLayout.LayoutParams(-1, dp(48));
        sendParams.setMargins(0, dp(8), 0, dp(8));
        rootLayout.addView(send, sendParams);
        send.setOnClickListener(v -> {
            String q = input.getText().toString().trim();
            if (!q.isEmpty()) {
                input.setText("");
                handleCommand(q);
            }
        });

        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        controls.setGravity(Gravity.CENTER);
        Button company = new Button(this);
        company.setText("👑 कंपनी");
        styleButton(company, false);
        company.setOnClickListener(v -> showCompanyControl());
        controls.addView(company, new LinearLayout.LayoutParams(0, dp(46), 1));

        Button memory = new Button(this);
        memory.setText(prefs.getBoolean("memory_enabled", false) ? "🧠 मेमोरी ON" : "🧠 मेमोरी OFF");
        styleButton(memory, false);
        LinearLayout.LayoutParams memoryParams = new LinearLayout.LayoutParams(0, dp(46), 1);
        memoryParams.setMargins(dp(8), 0, 0, 0);
        controls.addView(memory, memoryParams);
        memory.setOnClickListener(v -> toggleMemory(memory));
        rootLayout.addView(controls);

        Button mic = new Button(this);
        mic.setText("🎙  हिंदी में बोलें");
        styleButton(mic, true);
        LinearLayout.LayoutParams micParams = new LinearLayout.LayoutParams(-1, dp(50));
        micParams.setMargins(0, dp(8), 0, dp(4));
        rootLayout.addView(mic, micParams);
        mic.setOnClickListener(v -> startListening());

        TextView note = label("Arohi: आपकी मैनेजर  •  आप: Owner / CEO", 10, Color.GRAY);
        note.setGravity(Gravity.CENTER);
        rootLayout.addView(note, new LinearLayout.LayoutParams(-1, dp(22)));

        setContentView(rootLayout);
        applyTheme();
    }

    @Override public void onInit(int status) {
        if (status == TextToSpeech.SUCCESS) {
            int result = tts.setLanguage(new Locale("hi", "IN"));
            ttsReady = result != TextToSpeech.LANG_MISSING_DATA &&
                       result != TextToSpeech.LANG_NOT_SUPPORTED;
        }
    }

    private void addLine(String who, String text) {
        chat.append(who + ":\n" + text + "\n\n");
    }

    private void speak(String text) {
        if (ttsReady) tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "solid_reply");
    }

    private void startListening() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            Toast.makeText(this, "इस फोन में आवाज़ पहचानने की सुविधा उपलब्ध नहीं है।", Toast.LENGTH_LONG).show();
            return;
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_AUDIO);
            return;
        }
        if (recognizer != null) recognizer.destroy();
        recognizer = SpeechRecognizer.createSpeechRecognizer(this);
        recognizer.setRecognitionListener(new RecognitionListener() {
            @Override public void onReadyForSpeech(Bundle p) { addLine("Arohi AI", "सुन रही हूँ..."); }
            @Override public void onBeginningOfSpeech() {}
            @Override public void onRmsChanged(float r) {}
            @Override public void onBufferReceived(byte[] b) {}
            @Override public void onEndOfSpeech() {}
            @Override public void onError(int e) { addLine("Arohi AI", "आवाज़ समझ नहीं आई। फिर से कोशिश करें।"); }
            @Override public void onResults(Bundle b) {
                ArrayList<String> results = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (results != null && !results.isEmpty()) handleCommand(results.get(0));
            }
            @Override public void onPartialResults(Bundle b) {}
            @Override public void onEvent(int t, Bundle p) {}
        });
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN");
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "hi-IN");
        i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false);
        recognizer.startListening(i);
    }

    private String cleanAnswer(String text) {
        return text.replace("SOLID AI", "Arohi AI")
                .replace("Solid AI", "Arohi AI")
                .replace("**", "")
                .replace("__", "")
                .replace("`", "")
                .replaceAll("(?m)^#{1,6}\\s*", "")
                .trim();
    }

    private void reply(String text) {
        String clean = cleanAnswer(text);
        addLine("Arohi AI", clean);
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
            return "मेरा नाम अरोही है। मैं आपकी स्मार्ट हिंदी AI असिस्टेंट हूँ।";
        }
        if (n.matches(".*(कैसी हो|कैसे हो|कैसी हैं|how are you).*")) {
            return "मैं ठीक हूँ। बताइए, मैं आपकी क्या मदद करूँ?";
        }
        if (n.matches(".*(धन्यवाद|शुक्रिया|थैंक).*")) return "आपका स्वागत है।";
        if (n.matches("^(नमस्ते|नमस्कार|हेलो|हैलो|hello|hi)[!,. ]*$")) {
            return "नमस्ते सर! बताइए, मैं आपकी क्या मदद करूँ?";
        }
        if (n.matches(".*(क्या कर सकती हो|क्या क्या.*कर|what can you do).*")) {
            return "मैं सवालों के जवाब दे सकती हूँ, समय और तारीख बता सकती हूँ, गणित कर सकती हूँ, टाइमर लगा सकती हूँ और YouTube तथा Maps खोल सकती हूँ।";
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

    private void handleCommand(String raw) {
        String q = raw.toLowerCase(Locale.ROOT).trim();
        addLine("आप", raw);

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
        if (q.contains("मैप") || q.contains("नक्शा")) {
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
        askAI(raw);
    }

private void askAI(String question) {
    if (waitingForAI) {
        reply("एक जवाब अभी तैयार हो रहा है। कृपया थोड़ी देर रुकें।");
        return;
    }

    waitingForAI = true;
    addLine("Arohi AI", "आपका जवाब तैयार कर रही हूँ...");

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
        connection.setReadTimeout(30000);
        connection.setDoOutput(true);

        connection.setRequestProperty(
                "Content-Type", "application/json; charset=UTF-8"
        );

        JSONObject payload = new JSONObject();
        payload.put("message", question);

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
                    .setMessage("बंद करने पर Arohi नई निजी जानकारी स्थायी रूप से सेव नहीं करेगी। पहले से सेव नाम हटाना है?")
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
                    .setMessage("अनुमति देने पर Arohi केवल वही निजी जानकारी सेव करेगी जिसे आप साफ तौर पर 'याद रखना' कहेंगे। अनुमति कभी भी बंद कर सकते हैं।")
                    .setPositiveButton("अनुमति दें", (d, w) -> {
                        prefs.edit().putBoolean("memory_enabled", true).apply();
                        button.setText("🧠 मेमोरी: अनुमति चालू");
                        reply("जी सर, मेमोरी अनुमति चालू है। अब केवल आपके स्पष्ट निर्देश पर जानकारी याद रखूँगी।");
                    })
                    .setNegativeButton("नहीं", null)
                    .show();
        }
    }

    private void showCompanyControl() {
        String message = "कंपनी का अधिकार क्रम\n\n"
                + "आप — Owner / CEO / Final Authority\n"
                + "Arohi AI — Chief AI Manager\n"
                + "AI Employees — Arohi की टीम\n\n"
                + "Arohi आपके निर्देश लेगी, काम को विभागों में बाँटेगी और आपको रिपोर्ट देगी। "
                + "बाहरी या संवेदनशील कार्रवाई से पहले आपकी स्पष्ट मंजूरी जरूरी होगी।\n\n"
                + "टीम के वास्तविक parallel AI agents और सर्वर-आधारित task execution अगले विकास चरण में जोड़े जाएँगे; यह स्क्रीन अभी अधिकार और नियंत्रण का आधार है।";
        new AlertDialog.Builder(this)
                .setTitle("👑 Arohi AI Company")
                .setMessage(message)
                .setPositiveButton("ठीक है", null)
                .show();
    }

    private void openWeb(String url) {
        new AlertDialog.Builder(this)
                .setTitle("आपकी अनुमति चाहिए")
                .setMessage("Arohi यह लिंक बाहरी ऐप/ब्राउज़र में खोलेगी:\n" + url + "\n\nक्या आप आगे बढ़ना चाहते हैं?")
                .setPositiveButton("हाँ, खोलें", (dialog, which) -> {
                    try {
                        Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
                        startActivity(intent);
                    } catch (Exception e) {
                        Toast.makeText(this, "लिंक नहीं खुल सका।", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("रद्द करें", null)
                .show();
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == REQ_AUDIO && results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) {
            startListening();
        } else if (requestCode == REQ_AUDIO) {
            Toast.makeText(this, "आवाज़ के लिए माइक्रोफोन अनुमति जरूरी है।", Toast.LENGTH_LONG).show();
        }
    }

    @Override protected void onDestroy() {
        if (timerRunnable != null) mainHandler.removeCallbacks(timerRunnable);
        if (recognizer != null) recognizer.destroy();
        if (tts != null) tts.shutdown();
        networkExecutor.shutdownNow();
        super.onDestroy();
    }
}
