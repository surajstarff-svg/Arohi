package com.suraj.solidai;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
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
    private static final String AI_API_URL =
        "https://solid-ai-api.surajstarff.workers.dev/api/chat";

private final ExecutorService networkExecutor =
        Executors.newSingleThreadExecutor();

private final Handler mainHandler =
        new Handler(Looper.getMainLooper());

private JSONArray aiHistory = new JSONArray();
private boolean waitingForAI = false;


    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("solid_memory", MODE_PRIVATE);
        tts = new TextToSpeech(this, this);
        buildScreen();
        addLine("Solid AI", "नमस्ते! मैं Solid AI हूँ। नीचे माइक दबाकर हिंदी में बात करें।");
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

    private void buildScreen() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(14), dp(16), dp(14), dp(12));
        root.setBackgroundColor(Color.rgb(8, 11, 20));

        TextView title = label("SOLID AI", 28, Color.rgb(0, 217, 255));
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setGravity(Gravity.CENTER);
        root.addView(title, new LinearLayout.LayoutParams(-1, dp(42)));

        TextView subtitle = label("आपका हिंदी वॉइस असिस्टेंट", 14, Color.LTGRAY);
        subtitle.setGravity(Gravity.CENTER);
        root.addView(subtitle, new LinearLayout.LayoutParams(-1, dp(24)));

        ScrollView scroll = new ScrollView(this);
        chat = label("", 16, Color.WHITE);
        chat.setPadding(dp(12), dp(12), dp(12), dp(12));
        scroll.addView(chat);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1, 0, 1);
        sp.setMargins(0, dp(8), 0, dp(8));
        root.addView(scroll, sp);

        input = new EditText(this);
        input.setSingleLine(true);
        input.setHint("यहाँ हिंदी में लिखें...");
        input.setTextColor(Color.WHITE);
        input.setHintTextColor(Color.GRAY);
        input.setBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.rgb(0,217,255)));
        root.addView(input, new LinearLayout.LayoutParams(-1, dp(44)));

        Button send = new Button(this);
        send.setText("भेजें");
        send.setOnClickListener(v -> {
            String q = input.getText().toString().trim();
            if (!q.isEmpty()) {
                input.setText("");
                handleCommand(q);
            }
        });
        root.addView(send, new LinearLayout.LayoutParams(-1, dp(48)));

        Button mic = new Button(this);
        mic.setText("🎙 बोलने के लिए दबाएँ");
        mic.setOnClickListener(v -> startListening());
        root.addView(mic, new LinearLayout.LayoutParams(-1, dp(48)));

        TextView note = label("माइक दबाकर बोलें • मेमोरी इसी फोन में रहती है", 10, Color.GRAY);
        note.setGravity(Gravity.CENTER);
        root.addView(note, new LinearLayout.LayoutParams(-1, dp(24)));

        setContentView(root);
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
            @Override public void onReadyForSpeech(Bundle p) { addLine("Solid AI", "सुन रहा हूँ..."); }
            @Override public void onBeginningOfSpeech() {}
            @Override public void onRmsChanged(float r) {}
            @Override public void onBufferReceived(byte[] b) {}
            @Override public void onEndOfSpeech() {}
            @Override public void onError(int e) { addLine("Solid AI", "आवाज़ समझ नहीं आई। फिर से कोशिश करें।"); }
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
        return text.replace("Arohi AI", "Solid AI")
                .replace("Arohi", "Solid AI")
                .replace("**", "")
                .replace("__", "")
                .replace("`", "")
                .replaceAll("(?m)^#{1,6}\\s*", "")
                .trim();
    }

    private void reply(String text) {
        String clean = cleanAnswer(text);
        addLine("Solid AI", clean);
        speak(clean);
    }

    private void handleCommand(String raw) {
        String q = raw.toLowerCase(Locale.ROOT).trim();
        addLine("आप", raw);

        if (q.contains("मेरा नाम") && !q.contains("क्या") && (q.contains("है") || q.contains("याद"))) {
            java.util.regex.Matcher nameMatcher =
                    java.util.regex.Pattern.compile("मेरा नाम\\s+(.+?)\\s+है").matcher(raw);
            if (nameMatcher.find()) {
                String name = nameMatcher.group(1).trim();
                if (!name.isEmpty()) {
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
        if (q.contains("मेरा नाम क्या") || q.contains("मुझे क्या नाम")) {
            String name = prefs.getString("name", "");
            reply(name.isEmpty() ? "आपने अभी अपना नाम नहीं बताया है।" : "आपका नाम " + name + " है।");
            return;
        }
        if (q.contains("समय") || q.contains("टाइम")) {
            reply("अभी समय है " + new SimpleDateFormat("hh:mm a", new Locale("hi","IN")).format(new Date()));
            return;
        }
        if (q.contains("तारीख") || q.contains("आज कौन सा दिन")) {
            reply("आज " + new SimpleDateFormat("EEEE, d MMMM yyyy", new Locale("hi","IN")).format(new Date()) + " है।");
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
            reply("फोन में सेव किया गया नाम हटा दिया है।");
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
    addLine("Solid AI", "सोच रहा हूँ...");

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

    private void openWeb(String url) {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(this, "लिंक नहीं खुल सका।", Toast.LENGTH_SHORT).show();
        }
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
        if (recognizer != null) recognizer.destroy();
        if (tts != null) tts.shutdown();
        networkExecutor.shutdownNow();
        super.onDestroy();
    }
}
