package tv.home.glass;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

/**
 * This TV only lets its own signed apps switch HDMI/AV directly. So when an input is picked
 * from the home screen's dropdown, the launcher opens the TV's own input panel and this
 * service taps the matching entry in it. It only ever looks at the input panel's package
 * (com.vstv.input, see res/xml/input_switcher.xml) and does nothing unless a switch is pending.
 */
public class InputSwitcher extends AccessibilityService {
    private static volatile String pending;
    private static volatile long pendingUntil;

    static void request(String label) {
        pending = norm(label);
        pendingUntil = SystemClock.uptimeMillis() + 4000;
    }

    static boolean isEnabled(Context c) {
        String s = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        return s != null && s.contains(c.getPackageName() + "/");
    }

    private static String norm(CharSequence s) {
        return s == null ? "" : s.toString().replace(" ", "").toLowerCase();
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent e) {
        String want = pending;
        if (want == null) return;
        if (SystemClock.uptimeMillis() > pendingUntil) { pending = null; return; }
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null || root.getPackageName() == null
                || !"com.vstv.input".contentEquals(root.getPackageName())) return;
        AccessibilityNodeInfo hit = find(root, want);
        AccessibilityNodeInfo n = hit;
        while (n != null && !n.isClickable()) n = n.getParent();
        if (n != null && n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) pending = null;
    }

    private static AccessibilityNodeInfo find(AccessibilityNodeInfo node, String want) {
        if (node == null) return null;
        if (want.equals(norm(node.getText()))) return node;
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo r = find(node.getChild(i), want);
            if (r != null) return r;
        }
        return null;
    }

    @Override public void onInterrupt() { }
}
