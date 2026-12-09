package com.suraj.solidai;

import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.audiofx.AcousticEchoCanceler;
import android.media.audiofx.AutomaticGainControl;
import android.media.audiofx.NoiseSuppressor;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.Looper;

import com.k2fsa.sherpa.onnx.OfflineModelConfig;
import com.k2fsa.sherpa.onnx.OfflineRecognizer;
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig;
import com.k2fsa.sherpa.onnx.OfflineStream;
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig;
import com.k2fsa.sherpa.onnx.SileroVadModelConfig;
import com.k2fsa.sherpa.onnx.SpeechSegment;
import com.k2fsa.sherpa.onnx.Vad;
import com.k2fsa.sherpa.onnx.VadModelConfig;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * One microphone owner for JARVIS. AudioRecord remains open while the engine is
 * active; VAD segments speech and multilingual Whisper decodes each segment.
 * Wake-word detection is performed on decoded segments, so it never opens a
 * second microphone client.
 */
public final class ContinuousAudioEngine {
    public interface Listener {
        void onReady();
        void onModelDownload(String message);
        void onTranscript(String text);
        void onError(String message);
    }

    private static final int SAMPLE_RATE = 16000;
    private static final int WINDOW_SIZE = 512;
    private static final String MODEL_BASE =
            "https://huggingface.co/csukuangfj/sherpa-onnx-whisper-tiny/resolve/main/";
    private static final String VAD_URL =
            "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/silero_vad.onnx";

    private final Context app;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService modelExecutor = Executors.newSingleThreadExecutor();
    private final ExecutorService decodeExecutor = Executors.newSingleThreadExecutor();
    private final AtomicBoolean decoding = new AtomicBoolean(false);
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicBoolean speaking = new AtomicBoolean(false);
    private volatile AudioRecord recorder;
    private volatile NoiseSuppressor noiseSuppressor;
    private volatile AutomaticGainControl automaticGainControl;
    private volatile AcousticEchoCanceler echoCanceler;
    private volatile Thread audioThread;
    private volatile Vad vad;
    private volatile OfflineRecognizer recognizer;
    private volatile boolean discardUntilQuiet = false;

    public ContinuousAudioEngine(Context context, Listener listener) {
        this.app = context.getApplicationContext();
        this.listener = listener;
    }

    public void start() {
        if (!running.compareAndSet(false, true)) return;
        modelExecutor.execute(() -> {
            try {
                File dir = new File(app.getFilesDir(), "jarvis_asr");
                if (!dir.exists() && !dir.mkdirs()) throw new Exception("मॉडल फ़ोल्डर नहीं बन पाया");
                main.post(() -> listener.onModelDownload("मॉडल फ़ाइलें जाँची जा रही हैं…"));
                File encoder = ensureFile(dir, "tiny-encoder.int8.onnx",
                        MODEL_BASE + "tiny-encoder.int8.onnx", 12000000L);
                File decoder = ensureFile(dir, "tiny-decoder.int8.onnx",
                        MODEL_BASE + "tiny-decoder.int8.onnx", 85000000L);
                File tokens = ensureFile(dir, "tiny-tokens.txt",
                        MODEL_BASE + "tiny-tokens.txt", 750000L);
                File vadFile = ensureFile(dir, "silero_vad.onnx", VAD_URL, 600000L);

                main.post(() -> listener.onModelDownload("डाउनलोड पूरा — आवाज़ पहचान मॉडल लोड हो रहा है…"));
                OfflineWhisperModelConfig whisper = new OfflineWhisperModelConfig();
                whisper.setEncoder(encoder.getAbsolutePath());
                whisper.setDecoder(decoder.getAbsolutePath());
                whisper.setLanguage("hi"); // Keep Hindi as the recognition language.
                whisper.setTask("transcribe");
                // Shorter end padding helps avoid stray decoded words on short commands.
                whisper.setTailPaddings(300);

                OfflineModelConfig model = new OfflineModelConfig();
                model.setWhisper(whisper);
                model.setTokens(tokens.getAbsolutePath());
                model.setNumThreads(Math.max(2, Math.min(3,
                        Runtime.getRuntime().availableProcessors() / 2)));
                model.setDebug(false);
                model.setProvider("cpu");

                OfflineRecognizerConfig recognizerConfig = new OfflineRecognizerConfig();
                recognizerConfig.setModelConfig(model);
                recognizerConfig.setDecodingMethod("greedy_search");
                OfflineRecognizer newRecognizer = new OfflineRecognizer(null, recognizerConfig);

                SileroVadModelConfig silero = new SileroVadModelConfig();
                silero.setModel(vadFile.getAbsolutePath());
                silero.setThreshold(0.48f);
                // Keep short pauses inside one spoken app command together.
                silero.setMinSilenceDuration(0.60f);
                silero.setMinSpeechDuration(0.32f);
                silero.setWindowSize(WINDOW_SIZE);

                VadModelConfig vadConfig = new VadModelConfig();
                vadConfig.setSileroVadModelConfig(silero);
                vadConfig.setSampleRate(SAMPLE_RATE);
                vadConfig.setNumThreads(1);
                vadConfig.setDebug(false);
                vadConfig.setProvider("cpu");
                Vad newVad = new Vad(null, vadConfig);

                if (!running.get()) {
                    newVad.release();
                    newRecognizer.release();
                    return;
                }
                recognizer = newRecognizer;
                vad = newVad;
                main.post(() -> listener.onModelDownload("माइक्रोफोन शुरू किया जा रहा है…"));
                startAudioRecord();
                main.post(listener::onReady);
            } catch (Exception e) {
                stop();
                main.post(() -> listener.onError("आवाज़ पहचान इंजन शुरू नहीं हुआ: "
                        + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage())));
            }
        });
    }

    private File ensureFile(File dir, String name, String url, long minimumBytes) throws Exception {
        File target = new File(dir, name);
        if (target.exists() && target.length() >= minimumBytes) return target;
        File temp = new File(dir, name + ".download");
        // Keep a partial download so a temporary network interruption does not
        // force the phone to download the large Whisper model from byte zero.
        long existingBytes = temp.exists() ? temp.length() : 0L;
        main.post(() -> listener.onModelDownload("डाउनलोड शुरू: " + name
                + (existingBytes > 0 ? " — पिछला डाउनलोड जारी रहेगा" : "")));
        HttpURLConnection connection = null;
        boolean completed = false;
        try {
            connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setConnectTimeout(30000);
            connection.setReadTimeout(180000);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("User-Agent", "JARVIS-Android/1.0");
            if (existingBytes > 0) {
                connection.setRequestProperty("Range", "bytes=" + existingBytes + "-");
            }
            int code = connection.getResponseCode();
            // HTTP 416 means the saved partial-file offset is outside the
            // server's current representation. Discard that stale partial
            // file and make one clean request from byte zero.
            if (code == 416 && existingBytes > 0L) {
                connection.disconnect();
                connection = null;
                if (temp.exists() && !temp.delete()) {
                    throw new Exception("पुरानी अधूरी मॉडल फ़ाइल हटाई नहीं जा सकी");
                }
                return ensureFile(dir, name, url, minimumBytes);
            }
            if (code != HttpURLConnection.HTTP_OK && code != HttpURLConnection.HTTP_PARTIAL) {
                throw new Exception("मॉडल डाउनलोड HTTP " + code);
            }
            // A server may ignore Range and return the whole file (200).
            // In that case overwrite the old partial file instead of appending.
            boolean append = existingBytes > 0 && code == HttpURLConnection.HTTP_PARTIAL;
            final long expectedBytes = connection.getContentLengthLong() > 0
                    ? connection.getContentLengthLong() + (append ? existingBytes : 0L) : -1L;
            try (InputStream input = connection.getInputStream();
                 FileOutputStream output = new FileOutputStream(temp, append)) {
                byte[] buffer = new byte[64 * 1024];
                int count;
                long lastReport = 0L;
                while ((count = input.read(buffer)) != -1) {
                    if (!running.get()) throw new Exception("डाउनलोड रोक दिया गया");
                    output.write(buffer, 0, count);
                    long currentBytes = temp.length();
                    if (currentBytes - lastReport >= 1024L * 1024L) {
                        lastReport = currentBytes;
                        final String progress = "डाउनलोड: " + name + " — "
                                + formatMegabytes(currentBytes)
                                + (expectedBytes > 0 ? " / " + formatMegabytes(expectedBytes) : " डाउनलोड");
                        main.post(() -> listener.onModelDownload(progress));
                    }
                }
                output.getFD().sync();
            }
            if (expectedBytes > 0L && temp.length() < expectedBytes) {
                throw new Exception(name + " अधूरा डाउनलोड हुआ — "
                        + formatMegabytes(temp.length()) + " / " + formatMegabytes(expectedBytes));
            }
            if (temp.length() < minimumBytes) {
                throw new Exception(name + " अधूरा डाउनलोड हुआ — फ़ाइल का आकार पूरा नहीं है");
            }
            if (target.exists() && !target.delete()) {
                throw new Exception(name + " पुरानी फ़ाइल बदली नहीं जा सकी");
            }
            if (!temp.renameTo(target)) throw new Exception(name + " फ़ाइल सेव नहीं हुई");
            completed = true;
            return target;
        } finally {
            if (connection != null) connection.disconnect();
            // Keep incomplete bytes for the next retry; remove only after a
            // successful move into the final model filename.
            if (completed && temp.exists()) temp.delete();
        }
    }

    private static String formatMegabytes(long bytes) {
        return String.format(java.util.Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0));
    }

    private void startAudioRecord() throws Exception {
        int min = AudioRecord.getMinBufferSize(SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        if (min <= 0) throw new Exception("इस डिवाइस का रिकॉर्डिंग फ़ॉर्मैट उपलब्ध नहीं है");
        int bufferBytes = Math.max(min * 2, WINDOW_SIZE * 2 * 8);
        AudioRecord audio = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, bufferBytes);
        // Some device firmware does not expose VOICE_RECOGNITION capture
        // correctly. Fall back to the standard MIC source on those devices.
        if (audio.getState() != AudioRecord.STATE_INITIALIZED) {
            try { audio.release(); } catch (Exception ignored) {}
            audio = new AudioRecord(MediaRecorder.AudioSource.MIC,
                    SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, bufferBytes);
        }
        if (audio.getState() != AudioRecord.STATE_INITIALIZED) {
            try { audio.release(); } catch (Exception ignored) {}
            throw new Exception("Android ने माइक्रोफोन शुरू नहीं किया");
        }
        recorder = audio;
        try {
            audio.startRecording();
        } catch (Exception startError) {
            try { audio.release(); } catch (Exception ignored) {}
            recorder = null;
            throw startError;
        }
        if (audio.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
            try { audio.stop(); } catch (Exception ignored) {}
            audio.release();
            recorder = null;
            throw new Exception("माइक्रोफोन रिकॉर्डिंग शुरू नहीं हुई");
        }
        // Use Android's built-in voice processing when the device supports it.
        // Each effect is optional: unsupported vendor implementations must not
        // prevent the microphone or recognizer from starting.
        int sessionId = audio.getAudioSessionId();
        try {
            if (NoiseSuppressor.isAvailable()) {
                noiseSuppressor = NoiseSuppressor.create(sessionId);
                if (noiseSuppressor != null) noiseSuppressor.setEnabled(true);
            }
        } catch (Exception ignored) { noiseSuppressor = null; }
        try {
            if (AcousticEchoCanceler.isAvailable()) {
                echoCanceler = AcousticEchoCanceler.create(sessionId);
                if (echoCanceler != null) echoCanceler.setEnabled(true);
            }
        } catch (Exception ignored) { echoCanceler = null; }
        try {
            if (AutomaticGainControl.isAvailable()) {
                automaticGainControl = AutomaticGainControl.create(sessionId);
                if (automaticGainControl != null) automaticGainControl.setEnabled(true);
            }
        } catch (Exception ignored) { automaticGainControl = null; }
        audioThread = new Thread(this::audioLoop, "Jarvis-AudioRecord");
        audioThread.start();
    }

    private void audioLoop() {
        short[] pcm = new short[WINDOW_SIZE];
        float[] samples = new float[WINDOW_SIZE];
        int filled = 0;
        while (running.get()) {
            AudioRecord audio = recorder;
            if (audio == null) break;
            int read = audio.read(pcm, filled, WINDOW_SIZE - filled, AudioRecord.READ_BLOCKING);
            if (read < 0) {
                if (read == AudioRecord.ERROR_DEAD_OBJECT
                        || read == AudioRecord.ERROR_INVALID_OPERATION
                        || read == AudioRecord.ERROR_BAD_VALUE) {
                    running.set(false);
                    main.post(() -> listener.onError("माइक्रोफोन सत्र पुनः शुरू किया जा रहा है"));
                    break;
                }
                continue;
            }
            if (read == 0) continue;
            filled += read;
            if (filled < WINDOW_SIZE) continue;
            filled = 0;

            if (speaking.get()) {
                if (!discardUntilQuiet) {
                    Vad currentVad = vad;
                    if (currentVad != null) currentVad.reset();
                    discardUntilQuiet = true;
                }
                continue;
            }
            discardUntilQuiet = false;
            Vad currentVad = vad;
            if (currentVad == null) continue;
            for (int i = 0; i < WINDOW_SIZE; i++) samples[i] = pcm[i] / 32768.0f;
            currentVad.acceptWaveform(samples);
            while (!currentVad.empty() && running.get()) {
                SpeechSegment segment = currentVad.front();
                float[] speech = segment.getSamples();
                currentVad.pop();
                if (speech != null && speech.length >= SAMPLE_RATE / 4
                        && decoding.compareAndSet(false, true)) {
                    try {
                        decodeExecutor.execute(() -> decodeSpeech(speech));
                    } catch (java.util.concurrent.RejectedExecutionException ignored) {
                        decoding.set(false);
                    }
                }
            }
        }
    }

    private void decodeSpeech(float[] speech) {
        OfflineRecognizer current = recognizer;
        if (!running.get() || current == null || speaking.get()) return;
        OfflineStream stream = null;
        try {
            stream = current.createStream();
            // Use the fixed Hindi decoding language configured above. Per-utterance
            // auto-detection was misclassifying short Hindi/Hinglish commands.
            stream.acceptWaveform(speech, SAMPLE_RATE);
            current.decode(stream);
            String text = current.getResult(stream).getText();
            if (text != null && !text.trim().isEmpty() && !speaking.get()) {
                String finalText = text.trim();
                main.post(() -> {
                    if (running.get() && !speaking.get()) listener.onTranscript(finalText);
                });
            }
        } catch (Exception e) {
            main.post(() -> listener.onError("आवाज़ समझने में समस्या: " + e.getMessage()));
        } finally {
            if (stream != null) stream.release();
            decoding.set(false);
        }
    }

    /** Keep AudioRecord open but ignore the assistant's own speaker output. */
    public void setSpeaking(boolean value) {
        speaking.set(value);
    }

    public boolean isRunning() {
        // True during model initialization as well, preventing duplicate engines.
        return running.get();
    }

    public boolean isCapturing() {
        AudioRecord audio = recorder;
        return running.get() && audio != null
                && audio.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING;
    }

    public void stop() {
        running.set(false);
        AudioRecord audio = recorder;
        recorder = null;
        if (audio != null) {
            try { audio.stop(); } catch (Exception ignored) {}
        }
        Thread thread = audioThread;
        audioThread = null;
        if (thread != null) {
            thread.interrupt();
            try { thread.join(1200); } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        decodeExecutor.shutdownNow();
        try { decodeExecutor.awaitTermination(2, TimeUnit.SECONDS); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        releaseAudioEffects();
        if (audio != null) {
            try { audio.release(); } catch (Exception ignored) {}
        }
        Vad currentVad = vad;
        vad = null;
        if (currentVad != null) currentVad.release();
        OfflineRecognizer currentRecognizer = recognizer;
        recognizer = null;
        if (currentRecognizer != null) currentRecognizer.release();
    }

    private void releaseAudioEffects() {
        try { if (noiseSuppressor != null) noiseSuppressor.release(); } catch (Exception ignored) {}
        try { if (echoCanceler != null) echoCanceler.release(); } catch (Exception ignored) {}
        try { if (automaticGainControl != null) automaticGainControl.release(); } catch (Exception ignored) {}
        noiseSuppressor = null;
        echoCanceler = null;
        automaticGainControl = null;
    }

    public void shutdown() {
        stop();
        modelExecutor.shutdownNow();
    }
}
