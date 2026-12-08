package com.suraj.solidai;

import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.os.Bundle;
import android.os.RemoteException;
import android.speech.RecognitionListener;
import android.speech.RecognitionService;
import android.speech.SpeechRecognizer;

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

    private void notifyError(Callback callback, int error) {
        if (callback == null) return;
        try { callback.error(error); } catch (RemoteException ignored) {}
    }

    private void notifyReady(Callback callback, Bundle params) {
        if (callback == null) return;
        try { callback.readyForSpeech(params); } catch (RemoteException ignored) {}
    }

    private void notifyBeginning(Callback callback) {
        if (callback == null) return;
        try { callback.beginningOfSpeech(); } catch (RemoteException ignored) {}
    }

    private void notifyRms(Callback callback, float rms) {
        if (callback == null) return;
        try { callback.rmsChanged(rms); } catch (RemoteException ignored) {}
    }

    private void notifyBuffer(Callback callback, byte[] buffer) {
        if (callback == null) return;
        try { callback.bufferReceived(buffer); } catch (RemoteException ignored) {}
    }

    private void notifyEnd(Callback callback) {
        if (callback == null) return;
        try { callback.endOfSpeech(); } catch (RemoteException ignored) {}
    }

    private void notifyResults(Callback callback, Bundle results) {
        if (callback == null) return;
        try { callback.results(results); } catch (RemoteException ignored) {}
    }

    private void notifyPartial(Callback callback, Bundle results) {
        if (callback == null) return;
        try { callback.partialResults(results); } catch (RemoteException ignored) {}
    }

    @Override
    protected void onStartListening(Intent recognizerIntent, Callback callback) {
        releaseDelegate();
        activeCallback = callback;
        ComponentName external = findExternalRecognizer();
        if (external == null) {
            activeCallback = null;
            notifyError(callback, SpeechRecognizer.ERROR_SERVER);
            return;
        }
        try {
            delegate = SpeechRecognizer.createSpeechRecognizer(this, external);
            delegate.setRecognitionListener(new RecognitionListener() {
                @Override public void onReadyForSpeech(Bundle params) {
                    notifyReady(activeCallback, params);
                }
                @Override public void onBeginningOfSpeech() {
                    notifyBeginning(activeCallback);
                }
                @Override public void onRmsChanged(float rmsdB) {
                    notifyRms(activeCallback, rmsdB);
                }
                @Override public void onBufferReceived(byte[] buffer) {
                    notifyBuffer(activeCallback, buffer);
                }
                @Override public void onEndOfSpeech() {
                    notifyEnd(activeCallback);
                }
                @Override public void onError(int error) {
                    Callback current = activeCallback;
                    activeCallback = null;
                    notifyError(current, error);
                    releaseDelegate();
                }
                @Override public void onResults(Bundle results) {
                    Callback current = activeCallback;
                    activeCallback = null;
                    notifyResults(current, results);
                    releaseDelegate();
                }
                @Override public void onPartialResults(Bundle partialResults) {
                    notifyPartial(activeCallback, partialResults);
                }
                @Override public void onEvent(int eventType, Bundle params) {}
            });
            delegate.startListening(recognizerIntent);
        } catch (Exception error) {
            Callback current = activeCallback;
            activeCallback = null;
            releaseDelegate();
            notifyError(current, SpeechRecognizer.ERROR_CLIENT);
        }
    }

    @Override
    protected void onStopListening(Callback callback) {
        if (delegate != null) {
            try {
                delegate.stopListening();
            } catch (Exception error) {
                notifyError(callback, SpeechRecognizer.ERROR_CLIENT);
                releaseDelegate();
            }
        } else {
            notifyError(callback, SpeechRecognizer.ERROR_CLIENT);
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
