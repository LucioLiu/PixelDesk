package home.desk.clock;
import android.accessibilityservice.AccessibilityService;
import android.view.accessibility.AccessibilityEvent;
public class ClockService extends AccessibilityService {
    static ClockService active;
    protected void onServiceConnected() { active=this; }
    public void onAccessibilityEvent(AccessibilityEvent event) {}
    public void onInterrupt() {}
    public void onDestroy() { active=null; super.onDestroy(); }
    static boolean sleepNow() { return active!=null && active.performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN); }
}
