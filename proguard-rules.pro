# Auto Call for Muse - R8 / ProGuard keep rules (v1.15).
#
# The two app classes are referenced by name from AndroidManifest.xml
# (the launcher Activity and the AccessibilityService), so their
# names must survive obfuscation. The framework calls the lifecycle
# methods by name, so those are kept too. Everything else - private
# methods and fields - is free to be renamed or removed, which is
# what makes the decompiled code hard to read. Do NOT add a blanket
# "-keep ... { *; }" for these classes: that would keep every member
# and defeat the obfuscation (there are only two classes).
#
# R8 also keeps methods that override a library (android.jar) method
# by name automatically; the explicit method keeps below are a
# backstop so a framework-called method can never be renamed away.

-keep public class com.pascal.museautocall.MainActivity {
    public <init>();
    protected void onCreate(android.os.Bundle);
    protected void onResume();
    public void onRequestPermissionsResult(int, java.lang.String[], int[]);
}

-keep public class com.pascal.museautocall.MuseCallService {
    public <init>();
    public void onServiceConnected();
    public void onDestroy();
    public void onAccessibilityEvent(android.view.accessibility.AccessibilityEvent);
    public void onInterrupt();
}

# v1.19: the CallRedirectionService is referenced by name from
# AndroidManifest.xml and the system calls onPlaceCall by name.
-keep public class com.pascal.museautocall.MuseCallRedirectionService {
    public <init>();
    public void onPlaceCall(android.net.Uri, android.telecom.PhoneAccountHandle, boolean);
}

# v1.194 item 5: the widget provider is referenced by name from
# AndroidManifest.xml and the system calls onUpdate/onReceive by name.
-keep public class com.pascal.museautocall.AutoCallWidgetProvider {
    public <init>();
    public void onUpdate(android.content.Context, android.appwidget.AppWidgetManager, int[]);
    public void onReceive(android.content.Context, android.content.Intent);
}

# v1.1992 item 1: the consent screen is referenced by name from
# AndroidManifest.xml and the system calls onCreate by name.
-keep public class com.pascal.museautocall.SafetyConsentActivity {
    public <init>();
    protected void onCreate(android.os.Bundle);
}

# v1.3.0: reminder / scheduled-call / boot receiver, named in manifest.
-keep public class com.pascal.museautocall.ScheduleReceiver {
    public <init>();
    public void onReceive(android.content.Context, android.content.Intent);
}
