package com.suraj.solidai;

import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.speech.RecognitionListener;
import android.speech.RecognitionService;
import android.speech.SpeechRecognizer;
import android.os.Bundle;

import java.util.List;

/**
 * Valid RecognitionService bridge for Android's VoiceInteractionService metadata.
 * It delegates speech recognition to another installed recognizer and forwards
 * its callbacks to the Android voice interaction framework.
 */
public class JarvisRecognitionService extends RecognitionService {
    private SpeechRecognizer delegate;
    private Callback activeCallback;

    private ComponentName findExternalRecognizer() {
        Intent query = new Intent(RecognitionService.SERVICE_INTERFACE);
        List<ResolveInfo> services = getPackageManager().queryIntentServices(query, 0);
        for (ResolveInfo item : services) {
            if (item.serviceInfo == null) continue;
            String packageName = item.serviceInfo.packageName;
            if (getPackageName().equals(packageName) || !item.serviceInfo.exported) continue;
            return new ComponentName(packageName, item.serviceInfo.name);
        }
        return null;
    }

    @Override
    protected void onStartListening(Intent recognizerIntent, Callback callback) {
        releaseDelegate();
        activeCallback = callback;
        ComponentName external = findExternalRecognizer();
        if (external == null) {
            activeCallback = null;
            callback.error(SpeechRecognizer.ERROR_SERVER);
            return;
        }
        try {
            delegate = SpeechRecognizer.createSpeechRecognizer(this, external);
            delegate.setRecognitionListener(new RecognitionListener() {
                @Override public void onReadyForSpeech(Bundle params) {
                    if (activeCallback != null) activeCallback.readyForSpeech(params);
                }
                @Override public void onBeginningOfSpeech() {
                    if (activeCallback != null) activeCallback.beginningOfSpeech();
                }
                @Override public void onRmsChanged(float rmsdB) {
                    if (activeCallback != null) activeCallback.rmsChanged(rmsdB);
                }
                @Override public void onBufferReceived(byte[] buffer) {
                    if (activeCallback != null) activeCallback.bufferReceived(buffer);
                }
                @Override public void onEndOfSpeech() {
                    if (activeCallback != null) activeCallback.endOfSpeech();
                }
                @Override public void onError(int error) {
                    Callback current = activeCallback;
                    activeCallback = null;
                    if (current != null) current.error(error);
                    releaseDelegate();
                }
                @Override public void onResults(Bundle results) {
                    Callback current = activeCallback;
                    activeCallback = null;
                    if (current != null) current.results(results);
                    releaseDelegate();
                }
                @Override public void onPartialResults(Bundle partialResults) {
                    if (activeCallback != null) activeCallback.partialResults(partialResults);
                }
                @Override public void onEvent(int eventType, Bundle params) {}
            });
            delegate.startListening(recognizerIntent);
        } catch (Exception error) {
            Callback current = activeCallback;
            activeCallback = null;
            releaseDelegate();
            if (current != null) current.error(SpeechRecognizer.ERROR_CLIENT);
        }
    }

    @Override
    protected void onStopListening(Callback callback) {
        if (delegate != null) {
            try {
                delegate.stopListening();
            } catch (Exception error) {
                callback.error(SpeechRecognizer.ERROR_CLIENT);
                releaseDelegate();
            }
        } else {
            callback.error(SpeechRecognizer.ERROR_CLIENT);
        }
    }

    @Override
    protected void onCancel(Callback callback) {
        activeCallback = null;
        releaseDelegate();
    }

    private void releaseDelegate() {
        if (delegate != null) {
            try { delegate.cancel(); } catch (Exception ignored) {}
            try { delegate.destroy(); } catch (Exception ignored) {}
            delegate = null;
        }
    }

    @Override
    public void onDestroy() {
        activeCallback = null;
        releaseDelegate();
        super.onDestroy();
    }
}
