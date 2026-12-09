package com.suraj.solidai;

import java.util.Locale;

/**
 * Lightweight multilingual intent classifier for spoken JARVIS commands.
 * Maps varied Hindi, Hinglish and English phrasings to a small set of
 * canonical actions. It intentionally prefers UNKNOWN over guessing.
 */
final class JarvisIntentClassifier {
    enum Intent {
        SLEEP, READ_SCREEN, BLUETOOTH_SETTINGS,
        SCROLL, CLICK, OPEN_APP, UNKNOWN
    }

    private JarvisIntentClassifier() {}

    static Intent classify(String raw) {
        if (raw == null || raw.trim().isEmpty()) return Intent.UNKNOWN;
        String text = raw.toLowerCase(Locale.ROOT)
                .replaceAll("[,，:;.!?।]+", " ")
                .replaceAll("\\s+", " ").trim();

        // Highest-priority explicit session-control intent.
        if (has(text, "बंद हो जाओ", "अब बंद हो", "सुनना बंद", "सो जाओ",
                "stop listening", "go to sleep", "sleep mode", "stop listening jarvis")) {
            return Intent.SLEEP;
        }

        boolean screen = has(text, "स्क्रीन", "screen", "यहां", "यहाँ", "this page");
        boolean readVerb = has(text, "पढ़", "पढ़", "बताओ", "बताइए", "क्या लिखा",
                "read", "what is written", "what's written", "what does it say",
                "read out", "show me the text");
        if ((screen && readVerb)
                || has(text, "इसमें क्या लिखा", "यह क्या लिखा है", "यहां क्या लिखा है",
                        "यहाँ क्या लिखा है", "screen pe kya likha", "screen par kya likha",
                        "screen par kya hai", "स्क्रीन पर क्या है")) {
            return Intent.READ_SCREEN;
        }

        boolean bluetooth = has(text, "bluetooth", "ब्लूटूथ", "ब्लू टूथ");
        boolean bluetoothAction = has(text, "चालू", "ऑन", "बंद", "ऑफ",
                "सेटिंग", "खोल", "ओपन")
                || hasEnglishWord(text, "on", "off", "open", "enable", "disable", "turn");
        if (bluetooth && bluetoothAction) return Intent.BLUETOOTH_SETTINGS;

        boolean scrollVerb = has(text, "स्क्रॉल", "स्क्रोल", "स्वाइप", "scroll", "swipe",
                "ऊपर करो", "नीचे करो", "बाएं करो", "दाएं करो");
        if (scrollVerb) return Intent.SCROLL;

        boolean clickVerb = has(text, "क्लिक", "दबाओ", "दबा दो", "दबाएं", "दबाइए",
                "प्रेस", "टैप", "click", "tap", "press");
        if (clickVerb) return Intent.CLICK;

        boolean launchVerb = has(text, "खोल", "ओपन", "open", "launch", "start",
                "run", "चलाओ", "चला दो", "शुरू करो", "स्टार्ट", "लॉन्च");
        if (launchVerb) return Intent.OPEN_APP;

        return Intent.UNKNOWN;
    }

    private static boolean has(String text, String... terms) {
        for (String term : terms) {
            if (text.contains(term)) return true;
        }
        return false;
    }

    private static boolean hasEnglishWord(String text, String... terms) {
        for (String term : terms) {
            if (java.util.regex.Pattern.compile("(?<![\\p{L}\\p{N}])"
                    + java.util.regex.Pattern.quote(term)
                    + "(?![\\p{L}\\p{N}])")
                    .matcher(text).find()) return true;
        }
        return false;
    }
}
