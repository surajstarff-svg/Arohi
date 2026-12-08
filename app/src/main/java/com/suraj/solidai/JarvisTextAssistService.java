package com.suraj.solidai;

import android.accessibilityservice.AccessibilityService;
import android.view.accessibility.AccessibilityNodeInfo;
import android.os.Bundle;

public class JarvisTextAssistService extends AccessibilityService {
    private static volatile JarvisTextAssistService instance;

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
    }

    @Override
    public void onAccessibilityEvent(android.view.accessibility.AccessibilityEvent event) {
        // Deliberately do not read or store screen contents.
    }

    @Override
    public void onInterrupt() {
        // No continuous action is running.
    }

    @Override
    public void onDestroy() {
        if (instance == this) instance = null;
        super.onDestroy();
    }

    public static boolean insertIntoFocusedField(String text) {
        JarvisTextAssistService service = instance;
        if (service == null || text == null || text.trim().isEmpty()) return false;
        return service.insertText(text);
    }

    private boolean insertText(String text) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return false;
        AccessibilityNodeInfo focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (focused == null || !focused.isEditable()) return false;

        Bundle args = new Bundle();
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
        boolean inserted = focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
        focused.recycle();
        root.recycle();
        return inserted;
    }
}
