package com.pascal.museautocall;

import android.Manifest;
import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothHeadset;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;
import android.graphics.Path;
import android.graphics.Rect;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.AudioRecordingConfiguration;
import android.media.MediaRecorder;
import android.media.ToneGenerator;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

public class MuseCallService extends AccessibilityService {
    private static final String TAG = "MuseAutoCall";

    public static final String PREFS = "muse_auto_call";
    public static final String KEY_MUSE_PACKAGE = "muse_package";
    public static final String KEY_TAP_FX = "tap_fx";
    public static final String KEY_TAP_FY = "tap_fy";
    public static final String KEY_WAIT_MS = "wait_ms";
    public static final String KEY_ENABLED = "enabled";
    public static final String KEY_REQUIRE_BT = "require_bt";
    public static final String KEY_LAST_RESULT = "last_result";
    public static final String DEFAULT_MUSE_PACKAGE = "com.facebook.aura";

    // v1.194 item 2 (day / night mode): light or dark theme, saved.
    public static final String KEY_NIGHT_MODE = "night_mode";
    // v1.194 item 3 (chime on auto-tap): play a short chime when the
    // app taps Call. On by default; MainActivity has the toggle.
    public static final String KEY_CHIME = "chime_on_tap";
    // v1.194 item 4 (calls auto-dialed counter): a persisted tally of
    // every Call tap, shown in the app. Just for fun.
    public static final String KEY_CALL_COUNT = "call_count";

    // v1.196 item 1 (voice-launcher names): five blank entries where
    // the user types the name(s) they call their Muse - never
    // hardcoded, so other people can use their own names. Each
    // non-empty name becomes a launcher shortcut that opens Muse.
    // KEY_VOICE_NAMES_SIG remembers the last published set, so the
    // shortcuts are only re-published when the names change.
    public static final String KEY_VOICE_NAME_1 = "voice_name_1";
    public static final String KEY_VOICE_NAME_2 = "voice_name_2";
    public static final String KEY_VOICE_NAME_3 = "voice_name_3";
    public static final String KEY_VOICE_NAME_4 = "voice_name_4";
    public static final String KEY_VOICE_NAME_5 = "voice_name_5";
    public static final String KEY_VOICE_NAMES_SIG = "voice_names_sig";

    // v1.1991 item 2 (names stick between upgrades): the version
    // code this install last ran with. On the first launch after an
    // update the voice-name shortcuts are re-published even when
    // the names did not change, so the launcher entries survive
    // the update without the user re-typing anything.
    public static final String KEY_LAST_VERSION_CODE = "last_version_code";
    // v1.1991 item 5 (sound icon + quieter buttons): the speaker
    // icon beside the title mutes the button sounds. Off by
    // default - a first install starts unmuted.
    public static final String KEY_BUTTON_SOUNDS_MUTED = "button_sounds_muted";
    // v1.3.0 item 2 (call timer): epoch ms of the last auto-tap
    // (0 = no call timing), and the last finished call's length.
    public static final String KEY_CALL_START_MS = "call_start_ms";
    public static final String KEY_LAST_CALL_MS = "last_call_ms";
    // v1.3.0 item 7 (favorite call times): 24 comma-separated
    // counts, one per hour of day, bumped on every auto-tap.
    public static final String KEY_HOUR_STATS = "hour_stats";

    // Fallback tap spot as fractions of screen size (seed = the BLU K10
    // spot 541/720 across, 162/1600 down). Fractions travel across
    // phones; raw pixels do not. Auto-learned from each successful
    // label tap (see tryTap).
    public static final float DEFAULT_TAP_FX = 541f / 720f;
    public static final float DEFAULT_TAP_FY = 162f / 1600f;

    // v1.199 anti-piracy: the SHA-256 fingerprint of the signing
    // certificate this app is built with (the People Software release
    // keystore, museautocall-release.jks, created Dec 6, 2026). If
    // someone pulls the APK apart and re-signs it with their own key,
    // the fingerprint will not match and the app refuses to call. The
    // fingerprint is the SHA-256 of the signing certificate (DER),
    // uppercase hex, no colons.
    private static final String EXPECTED_SIGNATURE_SHA256 =
            "86E12C18AD12E85A3BAFA0C928849725294D8E27A65DCC71348F16B6F3C7F0FB";

    // True when this install is signed with the expected key.
    // Compares the SHA-256 fingerprint of every signing certificate
    // against the expected one. A re-signed copy fails this check.
    public static boolean isSignatureValid(Context ctx) {
        try {
            PackageManager pm = ctx.getPackageManager();
            String pkg = ctx.getPackageName();
            Signature[] sigs = null;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                PackageInfo info = pm.getPackageInfo(pkg,
                        PackageManager.GET_SIGNING_CERTIFICATES);
                if (info == null || info.signingInfo == null) return false;
                SigningInfo si = info.signingInfo;
                sigs = si.getApkContentsSigners();
                if (sigs == null || sigs.length == 0) {
                    sigs = si.getSigningCertificateHistory();
                }
            } else {
                PackageInfo info = pm.getPackageInfo(pkg,
                        PackageManager.GET_SIGNATURES);
                if (info == null) return false;
                sigs = info.signatures;
            }
            if (sigs == null) return false;
            for (Signature s : sigs) {
                if (EXPECTED_SIGNATURE_SHA256.equalsIgnoreCase(sha256Hex(s.toByteArray()))) {
                    return true;
                }
            }
            return false;
        } catch (Exception e) {
            Log.w(TAG, "Signature check failed", e);
            return false;
        }
    }

    private static String sha256Hex(byte[] data) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest(data);
            StringBuilder sb = new StringBuilder(d.length * 2);
            for (byte b : d) sb.append(String.format(Locale.US, "%02X", b));
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    private static final int MAX_ATTEMPTS = 3;
    private static final long RETRY_DELAY_MS = 1000;
    private static final long GUARD_MS = 8000;

    // Voice gate (v1.5, Gemini SCO + audio-recording signal; v1.9
    // phone-mic): auto-call only fires when Muse opens within 12
    // seconds of a voice signal - a Bluetooth SCO voice link from the
    // headset long-press, or an active audio recording config from
    // the assistant (VOICE_RECOGNITION / DEFAULT / MIC /
    // VOICE_COMMUNICATION). The recording leg needs the RECORD_AUDIO
    // permission to see other apps' recordings; without it the
    // callback is blind and phone-mic "Hey Google" reads as manual
    // (v1.8 phone test, Dec 2). Manual screen taps set no signal, so
    // they are skipped. The signal is consumed when the gate passes,
    // so coming back to Muse's home screen after a call ends does not
    // re-fire. All legs stamp the same single timestamp, so a headset
    // open that fires both SCO and recording still counts once.
    private static final String GATE_TAG = "MuseAutoCallGate";
    private static final long VOICE_WINDOW_MS = 12_000L;
    private volatile long lastVoiceSignalMs = 0L;
    private volatile String lastVoiceSignalReason = "none";

    // v1.10: which audio sources count as "the assistant is listening".
    // VOICE_RECOGNITION (6) is the usual Assistant source, DEFAULT (0)
    // and MIC (1) cover phone-mic listening on this phone, and
    // VOICE_COMMUNICATION (7) covers voice-call/assistant paths.
    // UNPROCESSED (9) and VOICE_PERFORMANCE (10) plus HOTWORD (1999)
    // are also in: on this phone the Google app often keeps its
    // initial HOTWORD / UNPROCESSED AudioRecord session open to
    // capture the follow-up command ("Open Muse App") instead of
    // opening a separate VOICE_RECOGNITION session, so v1.9 dropped
    // the callback event and read phone-mic opens as manual. Passive
    // DSP hotword listening does not surface active client
    // AudioRecordingConfiguration objects to third-party apps, so
    // allowing 1999 and 9 will not cause false triggers on manual taps.
    private static volatile MuseCallService instance;
    private static final int AUDIO_SOURCE_HOTWORD = 1999;

    private static final String PKG_GOOGLE_QUICK_SEARCH = "com.google.android.googlequicksearchbox";
    private static final String PKG_GOOGLE_ASSISTANT = "com.google.android.apps.googleassistant";

    private static boolean isAssistantPackage(CharSequence pkg) {
        if (pkg == null) return false;
        String p = pkg.toString();
        return PKG_GOOGLE_QUICK_SEARCH.equals(p) || PKG_GOOGLE_ASSISTANT.equals(p);
    }

    private static boolean isVoiceRecordingSource(int src) {
        if (src == MediaRecorder.AudioSource.REMOTE_SUBMIX
                || src == MediaRecorder.AudioSource.VOICE_DOWNLINK) {
            return false;
        }
        return src >= 0;
    }

    // Single stamp for every voice-signal leg (SCO, recording
    // callback, active-recording poll). One timestamp, one yes/no
    // check - a headset open can stamp it twice (SCO + recording)
    // and it still counts once, and the signal is consumed on pass.
    private void stampVoiceSignal(String reason) {
        lastVoiceSignalMs = System.currentTimeMillis();
        lastVoiceSignalReason = reason;
        Log.i(GATE_TAG, "Voice signal recorded -> " + reason);
    }

    // Audio device of a recording config, for diagnostics (phone mic
    // vs headset mic). Can be null.
    private static String recordingDeviceLabel(AudioRecordingConfiguration cfg) {
        try {
            AudioDeviceInfo dev = cfg.getAudioDevice();
            if (dev == null) return "dev=null";
            return "devType=" + dev.getType() + " " + dev.getProductName();
        } catch (Exception e) {
            return "dev=err";
        }
    }

    // v1.9 safety net: if the gate is about to fail, check whether a
    // voice recording is active RIGHT NOW. Catches the case where the
    // callback missed the start (service restarted, config started
    // before the callback registered). Needs RECORD_AUDIO to see other
    // apps' recordings; without it the list is empty and this returns
    // false.
    private boolean pollActiveVoiceRecording() {
        if (audioManager == null) return false;
        try {
            List<AudioRecordingConfiguration> configs =
                    audioManager.getActiveRecordingConfigurations();
            if (configs == null) return false;
            for (AudioRecordingConfiguration cfg : configs) {
                int src = cfg.getClientAudioSource();
                if (isVoiceRecordingSource(src)) {
                    stampVoiceSignal("ActiveRecording:" + src + " " + recordingDeviceLabel(cfg));
                    return true;
                }
            }
        } catch (SecurityException e) {
            Log.w(GATE_TAG, "Cannot poll active recordings", e);
        }
        return false;
    }

    // v1.194: no stamp here any more, and the overlay only counts if
    // it appeared recently. A card sitting on screen for minutes is
    // not a voice signal for a Muse open now - the gate fallback must
    // not pass on a stale overlay.
    private boolean isAssistantWindowVisible() {
        try {
            List<android.view.accessibility.AccessibilityWindowInfo> windows = getWindows();
            if (windows == null) return false;
            for (android.view.accessibility.AccessibilityWindowInfo win : windows) {
                if (win == null) continue;
                android.view.accessibility.AccessibilityNodeInfo root = win.getRoot();
                if (root != null) {
                    CharSequence pkg = root.getPackageName();
                    root.recycle();
                    if (isAssistantPackage(pkg)) {
                        lastAssistantOverlaySeenMs = System.currentTimeMillis();
                        return System.currentTimeMillis() - lastAssistantOverlayAppearedMs <= VOICE_WINDOW_MS;
                    }
                }
            }
        } catch (Exception e) {
            Log.d(GATE_TAG, "getWindows check failed", e);
        }
        return false;
    }

    private boolean hasMicPermission() {
        return checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED;
    }

    // v1.7: background Muse after a call ends, so the next "open Muse
    // app" is a fresh open event and Auto Call fires again. After a
    // call the app stays in the foreground, so without this there is
    // no new open event and the user must close + reopen it by hand.
    // Only backgrounds (Home) - never force-stops or kills. Only
    // fires when WE started the call (callStartedByUs) and the 8 s
    // re-call guard has passed, so it can never start a call itself.
    private static final long BACKGROUND_CHECK_INTERVAL_MS = 5000;
    private volatile boolean callStartedByUs = false;
    // v1.195: post-call cooldown + conservative backgrounding.
    // POST_CALL_COOLDOWN_MS: after a call ends, no auto-call for
    // 60 s - longer than the 12 s voice window, the 8 s re-call
    // guard, and any lingering-overlay re-stamp horizon. A manual
    // reopen inside the window is always treated as manual; a voice
    // command after it works normally. The cooldown runs its full
    // length (no early exit) so a lingering overlay can never cut
    // it short. Trade-off, stated plainly: a voice redial within
    // 60 s of hanging up will not auto-fire - wait a minute.
    private static final long POST_CALL_COOLDOWN_MS = 60_000L;
    private volatile long callCooldownUntilMs = 0L;
    // Backgrounding only on positive evidence the call ended.
    // callSeenActive: a background check actually saw call UI after
    // our tap. notInCallStreak: consecutive checks showing the home
    // screen (no call UI + Call button present). One "not in call"
    // proves nothing - during call setup the home screen is still
    // showing - so we never background on a single observation.
    private volatile boolean callSeenActive = false;
    private volatile int notInCallStreak = 0;
    // Last time any gate check saw a call active (for the cooldown
    // when backgroundCheck never observed the end, e.g. the user
    // left Muse mid-call). Trusted for 5 minutes only - after that
    // the call is long over and the gate is stale anyway.
    private volatile long lastCallActiveSeenMs = 0L;
    private static final long CALL_ACTIVE_MEMORY_MS = 5 * 60_000L;

    private void noteCallEnded() {
        // v1.3.0 item 2: close out the call timer on the same
        // positive call-ended evidence that starts the cooldown.
        long started = getPrefs().getLong(KEY_CALL_START_MS, 0L);
        if (started > 0L) {
            getPrefs().edit()
                    .putLong(KEY_LAST_CALL_MS, System.currentTimeMillis() - started)
                    .putLong(KEY_CALL_START_MS, 0L)
                    .apply();
        }
        callCooldownUntilMs = System.currentTimeMillis() + POST_CALL_COOLDOWN_MS;
        Log.i(TAG, "Call ended - post-call cooldown for " + (POST_CALL_COOLDOWN_MS / 1000) + "s");
    }

    private final Runnable backgroundCheck = new Runnable() {
        @Override
        public void run() {
            if (!callStartedByUs) return;
            SharedPreferences p = getPrefs();
            if (!p.getBoolean(KEY_ENABLED, true)) {
                callStartedByUs = false;
                return;
            }
            String target = p.getString(KEY_MUSE_PACKAGE, DEFAULT_MUSE_PACKAGE);
            // Fresh root for the call-active check (each traversal needs
            // its own root - a recycled tree cannot be re-walked).
            AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root == null) {
                callStartedByUs = false;
                return;
            }
            boolean inCall;
            try {
                CharSequence rootPkg = root.getPackageName();
                if (rootPkg == null || !target.equals(rootPkg.toString())) {
                    // User already left Muse - nothing to background.
                    callStartedByUs = false;
                    return;
                }
                inCall = isCallActive(root);
            } finally {
                root.recycle();
            }
            if (inCall) {
                callSeenActive = true;
                lastCallActiveSeenMs = System.currentTimeMillis();
                notInCallStreak = 0;
                handler.postDelayed(backgroundCheck, BACKGROUND_CHECK_INTERVAL_MS);
                return;
            }
            // Not in call - but that alone proves nothing (call setup
            // still shows the home screen). Only background after the
            // home screen (Call button present) is seen on consecutive
            // checks, and only once the 8 s re-call guard has passed.
            long now = System.currentTimeMillis();
            if (now - lastAttemptMs < GUARD_MS) {
                handler.postDelayed(backgroundCheck,
                        GUARD_MS - (now - lastAttemptMs) + 500);
                return;
            }
            // Fresh root for the Call-button check.
            AccessibilityNodeInfo root2 = getRootInActiveWindow();
            if (root2 == null) {
                callStartedByUs = false;
                return;
            }
            try {
                CharSequence rootPkg = root2.getPackageName();
                if (rootPkg == null || !target.equals(rootPkg.toString())) {
                    callStartedByUs = false;
                    return;
                }
                AccessibilityNodeInfo button = findCallButton(root2);
                if (button == null) {
                    // Neither call UI nor the home Call button (some
                    // other Muse screen, or a transitional screen) -
                    // keep waiting; this observation does not count
                    // toward the streak.
                    notInCallStreak = 0;
                    handler.postDelayed(backgroundCheck, BACKGROUND_CHECK_INTERVAL_MS);
                    return;
                }
                button.recycle();
                notInCallStreak++;
                // Seen the call active, then the home screen twice in
                // a row: the call genuinely ended.
                boolean endedAfterSeen = callSeenActive && notInCallStreak >= 2;
                // Never saw the call active at all: the call screen
                // may expose nothing we detect, so only background
                // after a full minute (call setup is long over by
                // then) plus two consecutive home-screen observations.
                boolean endedUnseen = !callSeenActive
                        && (now - lastAttemptMs >= 60_000L) && notInCallStreak >= 2;
                if (endedAfterSeen || endedUnseen) {
                    boolean ok = performGlobalAction(GLOBAL_ACTION_HOME);
                    Log.i(TAG, "Call ended - sent Muse to background (Home ok=" + ok
                            + ", seenActive=" + callSeenActive + ", streak=" + notInCallStreak + ")");
                    setLastResult("Call ended - sent Muse to background");
                    noteCallEnded();
                    callStartedByUs = false;
                    callSeenActive = false;
                    notInCallStreak = 0;
                } else {
                    Log.i(TAG, "backgroundCheck: not in call yet (seenActive=" + callSeenActive
                            + ", streak=" + notInCallStreak + ") - waiting");
                    handler.postDelayed(backgroundCheck, BACKGROUND_CHECK_INTERVAL_MS);
                }
            } finally {
                root2.recycle();
            }
        }
    };

    // v1.8: True when the tree shows an active call. v1.7 only looked
    // for "End call" / "Hang up" text, but the Muse call screen does
    // not expose those words (the end button is icon-only), so the
    // service thought the call was over and backgrounded Muse ~10 s
    // after the call started. Now also matches other call-screen
    // indicators: a "Leave" end label, a running call timer (MM:SS),
    // and call-only controls (Keypad, Add call). Single words are
    // whole-word matched so a home-screen label can't false-positive;
    // a timer is the strongest signal - the home screen never shows
    // a running MM:SS.
    // v1.195: "mute" and "speaker" added - in-call-only controls
    // (mute mic, speakerphone) that exist only on a call screen, so
    // they raise the chance the call screen is recognised as active
    // even when "Leave" is not exposed. Still gated by
    // isCallControl, so a word in chat text can never match.
    private static final String[] CALL_ACTIVE_WORDS =
            {"leave", "keypad", "dialpad", "mute", "speaker"};
    private static final Pattern CALL_TIMER_PATTERN =
            Pattern.compile("\\b\\d{1,2}:\\d{2}\\b");

    // v1.16: a bare clock/timestamp (e.g. "11:58") on the Muse home
    // screen matched the old timer pattern and falsely reported a call
    // active, blocking the next call. A timer is now only a
    // corroborating signal - it counts only when a call word is also
    // on screen. What matched is logged so a future false positive
    // is visible in logcat.
    private static final class CallSignals {
        boolean word;
        boolean timer;
        String matched = "";
    }

    private boolean isCallActive(AccessibilityNodeInfo node) {
        CallSignals s = new CallSignals();
        collectCallSignals(node, s);
        if (s.word) {
            Log.i(TAG, "isCallActive: call word matched: " + s.matched);
            return true;
        }
        if (s.timer) {
            Log.i(TAG, "isCallActive: timer only (" + s.matched + ") - not counting as a call");
            return false;
        }
        return false;
    }

    // v1.18: a call word only counts on an interactive control: the
    // node itself is clickable, is a Button/ImageButton, or has a
    // clickable ancestor within 3 levels (a label inside a button).
    // Chat message text is none of these, so "leave" in a message
    // can no longer trip the guard. Recycling rule: every node
    // obtained via getParent() is recycled after use, but the input
    // node itself is NEVER recycled - the caller owns it.
    private boolean isCallControl(AccessibilityNodeInfo node) {
        AccessibilityNodeInfo cur = node;
        for (int i = 0; i < 3 && cur != null; i++) {
            boolean hit = cur.isClickable();
            if (!hit) {
                CharSequence cls = cur.getClassName();
                if (cls != null) {
                    String c = cls.toString();
                    hit = c.endsWith("Button") || c.endsWith("ImageButton");
                }
            }
            if (hit) {
                if (cur != node) cur.recycle();
                return true;
            }
            AccessibilityNodeInfo parent = (i < 2) ? cur.getParent() : null;
            if (cur != node) cur.recycle();
            cur = parent;
        }
        return false;
    }

    private void collectCallSignals(AccessibilityNodeInfo node, CallSignals s) {
        if (node == null) return;
        String d = node.getContentDescription() == null ? "" : node.getContentDescription().toString().toLowerCase(Locale.US);
        String t = node.getText() == null ? "" : node.getText().toString().toLowerCase(Locale.US);
        if (isCallControl(node)
                && (d.contains("hang up") || t.contains("hang up")
                || d.contains("hangup") || t.contains("hangup")
                || d.contains("hang-up") || t.contains("hang-up")
                || d.contains("end call") || t.contains("end call")
                || d.contains("leave call") || t.contains("leave call")
                || d.contains("add call") || t.contains("add call")
                || hasWord(d, CALL_ACTIVE_WORDS) || hasWord(t, CALL_ACTIVE_WORDS))) {
            s.word = true;
            if (s.matched.isEmpty()) s.matched = !t.isEmpty() ? t : d;
        }
        if (hasCallTimer(d) || hasCallTimer(t)) {
            s.timer = true;
            if (s.matched.isEmpty()) s.matched = !t.isEmpty() ? t : d;
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child == null) continue;
            collectCallSignals(child, s);
            child.recycle();
        }
    }

    private boolean hasCallTimer(String s) {
        return CALL_TIMER_PATTERN.matcher(s).find();
    }

    // v1.8: best-effort "is a call active right now?" for the gate and
    // the tap guard. Gets its own fresh root (isCallActive recycles
    // the tree it walks, so callers must not share a root with a
    // later traversal). Returns false when the tree can't be read -
    // callers proceed, and tryTap re-checks before tapping.
    private boolean isCallActiveNow() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return false;
        try {
            CharSequence rootPkg = root.getPackageName();
            SharedPreferences p = getPrefs();
            String target = p.getString(KEY_MUSE_PACKAGE, DEFAULT_MUSE_PACKAGE);
            if (rootPkg == null || !target.equals(rootPkg.toString())) return false;
            return isCallActive(root);
        } finally {
            root.recycle();
        }
    }

    private AudioManager audioManager;
    private AudioManager.AudioRecordingCallback recordingCallback;
    private BroadcastReceiver scoReceiver;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private long lastAttemptMs = 0;

    @Override
    public void onServiceConnected() {
        Log.i(TAG, "Service connected");
        instance = this;
        registerVoiceGateListeners();
    }

    // v1.1992 item 1 (safety consent screen): the service must not
    // run before the user has accepted the terms. The real guard is
    // in onAccessibilityEvent below (the work path); this one keeps
    // a start request from restarting the service pre-consent.
    // (MuseCallService never overrode onStartCommand before - the
    // handoff named it, but the binding goes through onBind, so the
    // event guard below is what actually bites.)
    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (!ConsentManager.hasAcceptedConsent(this)) {
            Log.i(TAG, "No safety consent - service not starting");
            return START_NOT_STICKY;
        }
        return super.onStartCommand(intent, flags, startId);
    }

    // Voice-gate listeners: an audio-recording callback plus the
    // Bluetooth SCO audio-state broadcast. Either one stamps the time
    // of the latest voice signal; the gate in onAccessibilityEvent
    // only fires within 12 s of that stamp. Guards against double
    // registration if onServiceConnected() runs more than once.
    private void registerVoiceGateListeners() {
        if (audioManager == null) {
            audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        }
        registerAudioRecordingCallbackInternal();

        if (scoReceiver == null) {
            scoReceiver = new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    String action = intent.getAction();
                    if (BluetoothHeadset.ACTION_AUDIO_STATE_CHANGED.equals(action)) {
                        int state = intent.getIntExtra(BluetoothHeadset.EXTRA_STATE, -1);
                        Log.d(GATE_TAG, "BT HFP audio state: " + state);
                        // 12 = STATE_AUDIO_CONNECTED, 11 = STATE_AUDIO_CONNECTING
                        if (state == BluetoothHeadset.STATE_AUDIO_CONNECTED
                                || state == BluetoothHeadset.STATE_AUDIO_CONNECTING) {
                            stampVoiceSignal("BT_HFP_SCO:" + state);
                        }
                    } else if (AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED.equals(action)) {
                        int state = intent.getIntExtra(AudioManager.EXTRA_SCO_AUDIO_STATE, -1);
                        Log.d(GATE_TAG, "AudioManager SCO state: " + state);
                        // 1 = SCO_AUDIO_STATE_CONNECTED, 2 = SCO_AUDIO_STATE_CONNECTING
                        if (state == AudioManager.SCO_AUDIO_STATE_CONNECTED
                                || state == AudioManager.SCO_AUDIO_STATE_CONNECTING) {
                            stampVoiceSignal("AM_SCO:" + state);
                        }
                    }
                }
            };
            IntentFilter filter = new IntentFilter();
            filter.addAction(BluetoothHeadset.ACTION_AUDIO_STATE_CHANGED);
            filter.addAction(AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED);
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    registerReceiver(scoReceiver, filter, Context.RECEIVER_EXPORTED);
                } else {
                    registerReceiver(scoReceiver, filter);
                }
            } catch (SecurityException e) {
                Log.w(TAG, "Could not register SCO receiver", e);
                scoReceiver = null;
            }
        }
    }

    public static void onMicPermissionGranted() {
        MuseCallService svc = instance;
        if (svc != null) {
            svc.reregisterAudioRecordingCallback();
        }
    }

    // v1.16: Reset button - clears the voice-gate timestamp and the
    // stored "Last" result, so a stuck skip (e.g. a false "call
    // already active") can be cleared without reinstalling. Does not
    // change any setting and does not turn the service off.
    public static void resetGate() {
        MuseCallService svc = instance;
        if (svc != null) {
            svc.lastVoiceSignalMs = 0L;
            svc.lastAssistantOverlayAppearedMs = 0L;
            // v1.195: Reset also clears the post-call cooldown and
            // the call-seen state, so a stuck skip can be cleared
            // without reinstalling.
            svc.callCooldownUntilMs = 0L;
            svc.lastCallActiveSeenMs = 0L;
            svc.callSeenActive = false;
            svc.notInCallStreak = 0;
            svc.getPrefs().edit().remove(KEY_LAST_RESULT).apply();
            Log.i(TAG, "Reset: voice gate cleared, Last result cleared");
        }
    }

    // v1.17: Unload button - turns the Accessibility service
    // completely off (disableSelf), so it stops firing and won't
    // interfere with the voice-launcher app. The app stays installed
    // and settings are kept; re-enable in Settings > Accessibility
    // to turn it back on. Double-confirmed by Pascal Dec 4 (v1.16
    // was hard-locked).
    public static void unload() {
        MuseCallService svc = instance;
        if (svc != null) {
            svc.lastVoiceSignalMs = 0L;
            svc.callCooldownUntilMs = 0L;
            svc.getPrefs().edit().remove(KEY_LAST_RESULT).apply();
            Log.i(TAG, "Unload: disabling accessibility service");
            svc.disableSelf();
        }
    }

    // v1.19: stamp the 12-second voice gate directly from the
    // CallRedirectionService when a dummy "call Leiliana" is
    // intercepted while Google Maps is navigating. Same static
    // instance pattern as resetGate()/unload() above; the reason
    // string is required by stampVoiceSignal(String).
    public static void stampVoiceTriggerNow() {
        MuseCallService svc = instance;
        if (svc != null) {
            svc.stampVoiceSignal("CallRedirection");
        }
    }

    // v1.192: Assistant call-confirmation auto-tap. Phone test showed
    // the "call Leiliana" redirection works, but Google pops a Call
    // confirmation card that must be tapped on screen before the call
    // goes through - so it is not hands-free while driving. When the
    // card is showing, tap it for the user.
    // v1.194: the Gemini card has NO Call button - the tappable thing
    // is the Phone contact row. The v1.192 code only looked for a
    // "Call" label, and the only "call" on the card is the header
    // sentence, whose nearest clickable is the useless card container,
    // so the tap did nothing and the card sat there. Now the tap
    // target is the contact row carrying the trigger text, with a real
    // Call button as fallback - the container is never tapped.
    //
    // CONDITIONAL BY DESIGN: the tap only fires when the confirmation
    // card is actually on screen. If a user's settings already
    // auto-dial, no card ever appears, so nothing is tapped and this
    // does nothing. Presence of the card IS the detection - there is
    // no settings toggle and no attempt to read the user's settings.
    //
    // SCOPING (v1.18 lesson - the "leave" false positive came from
    // unscoped word-matching across a whole window tree): the tap only
    // happens when ALL of these hold - (1) the window is the Google
    // Assistant overlay, (2) the overlay names the dummy trigger
    // ("leiliana" or the digits 5550199), (3) the tapped node is the
    // contact row carrying the trigger text, or a Call label that is
    // itself the clickable button (hang-up words rejected; the card
    // container is never tapped), (4) no call is already active, (5)
    // at least 10 s since the last auto-tap. A card for any other
    // contact (e.g. "call Mom") fails (2) and is never tapped -
    // tapping it would place a real call.
    private static final String ASSISTANT_TRIGGER_NAME = "leiliana";
    private static final String ASSISTANT_TRIGGER_DIGITS = "5550199";
    private static final long ASSISTANT_CONFIRM_TAP_GUARD_MS = 10_000L;
    private static final long ASSISTANT_CONFIRM_SCAN_THROTTLE_MS = 500L;
    private volatile long lastAssistantConfirmTapMs = 0L;
    private volatile long lastAssistantConfirmScanMs = 0L;

    // v1.194 gate guard: a confirmation card sitting on screen kept
    // firing TYPE_WINDOWS_CHANGED, and stamping the 12 s voice gate
    // on every one kept the window fresh forever, so a manual Muse
    // open passed the gate and tapped Call. These two timestamps tell
    // a fresh overlay appearance from a lingering one: lastSeen is
    // refreshed whenever an Assistant window is observed (the
    // confirm-tap scans do it), lastAppeared only when a fresh
    // appearance stamps. A new voice command after the card is gone
    // has a stale lastSeen and stamps again.
    private static final long ASSISTANT_OVERLAY_FRESH_GAP_MS = 2_000L;
    private volatile long lastAssistantOverlaySeenMs = 0L;
    private volatile long lastAssistantOverlayAppearedMs = 0L;

    // Root of the Google Assistant overlay window, or null. The caller
    // owns the returned node and must recycle it.
    private AccessibilityNodeInfo getAssistantWindowRoot() {
        try {
            List<android.view.accessibility.AccessibilityWindowInfo> windows = getWindows();
            if (windows == null) return null;
            for (android.view.accessibility.AccessibilityWindowInfo win : windows) {
                if (win == null) continue;
                AccessibilityNodeInfo root = win.getRoot();
                if (root == null) continue;
                if (isAssistantPackage(root.getPackageName())) {
                    lastAssistantOverlaySeenMs = System.currentTimeMillis();
                    return root;
                }
                root.recycle();
            }
        } catch (Exception e) {
            Log.d(TAG, "getAssistantWindowRoot failed", e);
        }
        return null;
    }

    // True when any node in this tree names the dummy trigger: the
    // contact name, or the number (digits only, so "555-0199" and the
    // "804-555-0199" fallback both match). Recycling rule: the input
    // node is never recycled here - the caller owns it; children are
    // recycled after visiting, same as collectCallSignals.
    private boolean overlayHasTriggerText(AccessibilityNodeInfo node) {
        if (node == null) return false;
        String d = node.getContentDescription() == null ? "" : node.getContentDescription().toString().toLowerCase(Locale.US);
        String t = node.getText() == null ? "" : node.getText().toString().toLowerCase(Locale.US);
        if (d.contains(ASSISTANT_TRIGGER_NAME) || t.contains(ASSISTANT_TRIGGER_NAME)) return true;
        if (digitsOnly(d).contains(ASSISTANT_TRIGGER_DIGITS) || digitsOnly(t).contains(ASSISTANT_TRIGGER_DIGITS)) return true;
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child == null) continue;
            boolean found = overlayHasTriggerText(child);
            child.recycle();
            if (found) return true;
        }
        return false;
    }

    private static String digitsOnly(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= '0' && c <= '9') b.append(c);
        }
        return b.toString();
    }

    // v1.194: the Gemini confirmation card has NO "Call" button - the
    // tappable thing is the Phone contact row ("Lei Liana / Mobile -
    // 555-0199"). The v1.192 code only looked for a "Call" label, and
    // the only "call" on the card is the header sentence, whose nearest
    // clickable is the useless card container. So find the DEEPEST
    // clickable node that carries the trigger text - that is the
    // contact row, not the card. "Carries" means the trigger is in
    // the node's own text/description or in a DIRECT child's - the
    // row's children are the "Lei Liana" / "555-0199" lines, while the
    // card container only holds the trigger several levels down, so
    // the container can never be returned. The header sentence itself
    // is never the target (it is not clickable). Returns null when no
    // such row exists. Same recycling discipline as the other walkers:
    // the input root is never recycled here; children are recycled
    // after visiting; the returned node stays alive for the caller.
    // (A returned node stays valid when an ancestor is recycled - the
    // existing findCallButton relies on the same thing when it keeps
    // a clickable ancestor and recycles the nodes below it.)
    private AccessibilityNodeInfo findAssistantTriggerRow(AccessibilityNodeInfo node) {
        if (node == null) return null;
        // Children first - a deeper match (the row) beats a shallower
        // one (the card container).
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child == null) continue;
            AccessibilityNodeInfo found = findAssistantTriggerRow(child);
            if (found != null) {
                if (found != child) child.recycle();
                return found;
            }
            child.recycle();
        }
        if (!node.isClickable()) return null;
        if (nodeHasDenyWord(node)) return null;
        if (nodeCarriesTrigger(node)) return node;
        return null;
    }

    // True when the trigger name or digits are in this node's own
    // text/description, or in a direct child's. Each getChild() call
    // returns a new node object, so nothing is recycled twice.
    private boolean nodeCarriesTrigger(AccessibilityNodeInfo node) {
        if (nodeTextHasTrigger(node)) return true;
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child == null) continue;
            boolean hit = nodeTextHasTrigger(child);
            child.recycle();
            if (hit) return true;
        }
        return false;
    }

    private boolean nodeTextHasTrigger(AccessibilityNodeInfo node) {
        String d = node.getContentDescription() == null ? "" : node.getContentDescription().toString().toLowerCase(Locale.US);
        String t = node.getText() == null ? "" : node.getText().toString().toLowerCase(Locale.US);
        if (d.contains(ASSISTANT_TRIGGER_NAME) || t.contains(ASSISTANT_TRIGGER_NAME)) return true;
        return digitsOnly(d).contains(ASSISTANT_TRIGGER_DIGITS)
                || digitsOnly(t).contains(ASSISTANT_TRIGGER_DIGITS);
    }

    // A row carrying a hang-up word is never a dial target, even if
    // it also names the trigger (same denylist as the Call labels).
    private boolean nodeHasDenyWord(AccessibilityNodeInfo node) {
        String d = node.getContentDescription() == null ? "" : node.getContentDescription().toString().toLowerCase(Locale.US);
        String t = node.getText() == null ? "" : node.getText().toString().toLowerCase(Locale.US);
        if (d.contains("hang up") || t.contains("hang up")) return true;
        return hasWord(d, DENY_WORDS) || hasWord(t, DENY_WORDS);
    }

    // The confirmation card's Call button - but ONLY when the Call
    // label IS itself the clickable button. v1.194: the v1.192
    // fallback (topmost clickable when no label was itself a button)
    // is gone - on the Gemini card the only "call" text is the header
    // sentence, and its nearest clickable is the useless card
    // container, so the fallback tapped the card and nothing happened.
    // A label inside a real button is not accepted here either; the
    // trigger-row path above covers the card that has no Call button
    // at all. The winner stays alive for the caller to tap and recycle.
    private AccessibilityNodeInfo findAssistantConfirmButton(AccessibilityNodeInfo root) {
        List<AccessibilityNodeInfo> labelled = new ArrayList<>();
        collectCallLabels(root, labelled);
        AccessibilityNodeInfo best = null;
        Rect bestRect = null;
        for (AccessibilityNodeInfo node : labelled) {
            if (!node.isClickable()) continue;
            Rect r = new Rect();
            node.getBoundsInScreen(r);
            if (best == null || r.top < bestRect.top) {
                best = node;
                bestRect = r;
            }
        }
        for (AccessibilityNodeInfo node : labelled) {
            if (node != best) node.recycle();
        }
        return best;
    }

    // One attempt at the confirmation auto-tap. Cheap gates first so
    // the frequent content-changed events from the overlay cost almost
    // nothing: auto-call enabled, 10 s since the last auto-tap, at
    // most one scan per 500 ms, a fresh voice signal (the card only
    // exists right after a voice command), no call already active.
    // Then two fresh passes over the overlay root (each traversal
    // needs its own root): pass 1 checks the trigger text, pass 2
    // finds and clicks the tap target. v1.194 priority: (a) the
    // contact row carrying the trigger text (the Gemini card has no
    // Call button - the Phone row is the dial action); (b) a Call
    // label that IS itself the clickable button (a real Call button,
    // for cards that have one); (c) nothing - the card container is
    // never tapped.
    private void tryAssistantConfirmTap() {
        if (!getPrefs().getBoolean(KEY_ENABLED, true)) return;
        long now = System.currentTimeMillis();
        if (now - lastAssistantConfirmTapMs < ASSISTANT_CONFIRM_TAP_GUARD_MS) return;
        if (now - lastAssistantConfirmScanMs < ASSISTANT_CONFIRM_SCAN_THROTTLE_MS) return;
        if (now - lastVoiceSignalMs > VOICE_WINDOW_MS) return;
        lastAssistantConfirmScanMs = now;
        if (isCallActiveNow()) {
            Log.i(TAG, "AssistantConfirmTap skipped: call already active");
            return;
        }
        AccessibilityNodeInfo root = getAssistantWindowRoot();
        if (root == null) return;
        boolean trigger;
        try {
            trigger = overlayHasTriggerText(root);
        } finally {
            root.recycle();
        }
        if (!trigger) return;
        AccessibilityNodeInfo root2 = getAssistantWindowRoot();
        if (root2 == null) return;
        AccessibilityNodeInfo button = null;
        String what = "";
        try {
            button = findAssistantTriggerRow(root2);
            if (button != null) {
                what = "contact row";
            } else {
                button = findAssistantConfirmButton(root2);
                if (button != null) what = "Call button";
            }
            if (button == null) {
                Log.i(TAG, "AssistantConfirmTap: trigger text present but no tappable row or Call button found");
                return;
            }
            lastAssistantConfirmTapMs = System.currentTimeMillis();
            boolean clicked = button.performAction(AccessibilityNodeInfo.ACTION_CLICK);
            if (clicked) {
                Log.i(TAG, "AssistantConfirmTap: tapped " + what + " for Leiliana");
                setLastResult("Assistant confirmation tapped for Leiliana");
            } else {
                Log.i(TAG, "AssistantConfirmTap: " + what + " click returned false");
            }
        } finally {
            if (button != null) button.recycle();
            root2.recycle();
        }
    }

    // v1.194 item 6 (test button): fakes a voice-triggered Muse open
    // so the tap can be checked without talking to Google. It stamps
    // the voice gate exactly like a real voice signal, then launches
    // Muse - the real onAccessibilityEvent Muse-open path then runs
    // with all its guards (Bluetooth, signature, call-active, 8 s
    // guard) and the real tryTap. The only "fake" part is the stamp
    // reason; the tap path itself is the real one. Returns false when
    // the service is not running or Muse cannot be launched.
    public static boolean testVoiceOpen() {
        MuseCallService svc = instance;
        if (svc == null) return false;
        svc.stampVoiceSignal("TestButton");
        String target = svc.getPrefs().getString(KEY_MUSE_PACKAGE, DEFAULT_MUSE_PACKAGE);
        Intent launch = svc.getPackageManager().getLaunchIntentForPackage(target);
        if (launch == null) {
            svc.setLastResult("Test failed: Muse app not found");
            return false;
        }
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            svc.startActivity(launch);
            svc.setLastResult("Test: opened Muse with a voice stamp - watch for the tap");
            return true;
        } catch (Exception e) {
            Log.w(TAG, "Test launch failed", e);
            svc.setLastResult("Test failed: could not open Muse");
            return false;
        }
    }

    // v1.194 item 4 (calls auto-dialed counter): one more tap on the
    // tally, persisted so it survives restarts. Called on every real
    // Call tap (label tap and fallback tap both start a call).
    private void incrementCallCount() {
        SharedPreferences p = getPrefs();
        // v1.3.0 item 2: the timer starts at the auto-tap.
        // v1.3.0 item 7: tally the hour for favorite-times stats.
        int[] hours = new int[24];
        String[] parts = p.getString(KEY_HOUR_STATS, "").split(",");
        for (int i = 0; i < 24 && i < parts.length; i++) {
            try { hours[i] = Integer.parseInt(parts[i].trim()); }
            catch (NumberFormatException ignored) { }
        }
        hours[java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)]++;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 24; i++) {
            if (i > 0) sb.append(',');
            sb.append(hours[i]);
        }
        p.edit().putInt(KEY_CALL_COUNT, p.getInt(KEY_CALL_COUNT, 0) + 1)
                .putLong(KEY_CALL_START_MS, System.currentTimeMillis())
                .putString(KEY_HOUR_STATS, sb.toString())
                .apply();
    }

    // v1.194 item 3 (chime on auto-tap): a short two-note chime when
    // the app taps Call, so Pascal knows it fired without looking at
    // the screen. ToneGenerator on the music stream - a silenced phone
    // stays quiet, like other media. Created on demand and released
    // after the chime, so nothing is held open. Guarded by the chime
    // setting (on by default).
    private void playChime() {
        if (!getPrefs().getBoolean(KEY_CHIME, true)) return;
        try {
            final ToneGenerator tg = new ToneGenerator(AudioManager.STREAM_MUSIC, 70);
            tg.startTone(ToneGenerator.TONE_CDMA_PIP, 150);
            handler.postDelayed(() -> tg.startTone(ToneGenerator.TONE_PROP_BEEP, 200), 180);
            handler.postDelayed(tg::release, 1200);
        } catch (Exception e) {
            Log.w(TAG, "Chime failed", e);
        }
    }

    private void reregisterAudioRecordingCallback() {
        if (audioManager == null) {
            audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        }
        if (audioManager == null) return;
        if (recordingCallback != null) {
            try {
                audioManager.unregisterAudioRecordingCallback(recordingCallback);
            } catch (Exception ignored) {
            }
            recordingCallback = null;
        }
        registerAudioRecordingCallbackInternal();
        pollActiveVoiceRecording();
    }

    private void registerAudioRecordingCallbackInternal() {
        if (audioManager == null || recordingCallback != null) return;
        recordingCallback = new AudioManager.AudioRecordingCallback() {
            @Override
            public void onRecordingConfigChanged(List<AudioRecordingConfiguration> configs) {
                if (configs == null) return;
                for (AudioRecordingConfiguration cfg : configs) {
                    int src = cfg.getClientAudioSource();
                    String dev = recordingDeviceLabel(cfg);
                    Log.i(GATE_TAG, "AudioRecordingConfig changed: source=" + src + " " + dev);
                    if (isVoiceRecordingSource(src)) {
                        stampVoiceSignal("AudioSource:" + src + " " + dev);
                    }
                }
            }
        };
        try {
            audioManager.registerAudioRecordingCallback(
                    recordingCallback, new Handler(Looper.getMainLooper()));
            Log.i(GATE_TAG, "AudioRecordingCallback registered (hasMic=" + hasMicPermission() + ")");
        } catch (SecurityException e) {
            Log.w(TAG, "Could not register audio recording callback", e);
            recordingCallback = null;
        }
    }

    @Override
    public void onDestroy() {
        if (instance == this) instance = null;
        handler.removeCallbacks(backgroundCheck);
        callStartedByUs = false;
        if (audioManager != null && recordingCallback != null) {
            audioManager.unregisterAudioRecordingCallback(recordingCallback);
            recordingCallback = null;
        }
        if (scoReceiver != null) {
            try {
                unregisterReceiver(scoReceiver);
            } catch (IllegalArgumentException e) {
                Log.w(TAG, "SCO receiver was not registered", e);
            }
            scoReceiver = null;
        }
        super.onDestroy();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // v1.1992 item 1 (safety consent screen): no consent, no
        // auto-tap - the service stays quiet until the user accepts
        // the terms in the app.
        if (!ConsentManager.hasAcceptedConsent(this)) {
            return;
        }
        if (event == null) return;
        CharSequence eventPkg = event.getPackageName();
        int eventType = event.getEventType();

        if (isAssistantPackage(eventPkg)) {
            if (eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                    || eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED) {
                CharSequence cls = event.getClassName();
                String clsName = cls != null ? cls.toString() : "";
                // Ignore passive Google Feed / Discover scrolling; stamp on Assistant/Voice overlay or activity
                if (eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                        || clsName.contains("Assistant")
                        || clsName.contains("Voice")
                        || clsName.contains("Opa")
                        || clsName.contains("Nga")
                        || clsName.isEmpty()) {
                    // v1.194 gate guard: stamp ONLY on a fresh overlay
                    // appearance - the overlay was not seen in the last
                    // 2 s. A card sitting on screen keeps firing
                    // WINDOWS_CHANGED, and stamping on every one kept
                    // the 12 s voice window fresh forever, so a manual
                    // Muse open passed the gate and tapped Call. The
                    // confirm-tap scans keep lastSeen current while
                    // the overlay is up, so a lingering card cannot
                    // re-stamp; a new voice command after the card is
                    // gone has a stale lastSeen and stamps again. The
                    // recording poll stays unconditional - an active
                    // recording is a genuine voice signal, not a
                    // lingering overlay.
                    long nowMs = System.currentTimeMillis();
                    if (nowMs - lastAssistantOverlaySeenMs > ASSISTANT_OVERLAY_FRESH_GAP_MS) {
                        lastAssistantOverlayAppearedMs = nowMs;
                        stampVoiceSignal("AssistantWindow:" + eventPkg + "/" + clsName);
                    }
                    pollActiveVoiceRecording();
                }
                // v1.192: the confirmation card can arrive with the
                // window change itself - check for it here too.
                tryAssistantConfirmTap();
                return;
            }
            if (eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
                // v1.192: the card usually arrives as a content change
                // inside the existing overlay window. No voice stamp
                // here - the tap check gates on the recent voice signal
                // itself, so stamping on every content change would
                // keep the gate fresh indefinitely.
                tryAssistantConfirmTap();
                return;
            }
            return;
        }
        if (event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return;
        if (event.getPackageName() == null || event.getClassName() == null) return;
        String pkg = event.getPackageName().toString();
        SharedPreferences p = getPrefs();
        if (!p.getBoolean(KEY_ENABLED, true)) return;
        String target = p.getString(KEY_MUSE_PACKAGE, DEFAULT_MUSE_PACKAGE);
        if (!target.equals(pkg)) return;
        // v1.15 anti-piracy: refuse to call if this copy was
        // re-signed with a different key (a copied/tampered build).
        // The MainActivity status also shows a warning in that case.
        if (!isSignatureValid(this)) {
            Log.w(TAG, "Signature check failed - not the People Software build, auto-call disabled");
            setLastResult("Signature check failed - this copy is not the original, auto-call disabled");
            return;
        }
        long now = System.currentTimeMillis();
        // v1.195: post-call cooldown - after a call ends, no
        // auto-call for 60 s, whatever the stamps say. A lingering
        // Gemini overlay, a still-listed recording config, or a
        // reconnecting SCO can all make the gate look fresh after
        // hang-up; the cooldown outranks all of them. It runs its
        // full length - a voice command after it works normally.
        if (now < callCooldownUntilMs) {
            long left = (callCooldownUntilMs - now + 999) / 1000;
            Log.i(TAG, "Skipped: post-call cooldown (" + left + "s left)");
            setLastResult("Skipped: post-call cooldown (" + left + "s left)");
            return;
        }
        if (now - lastAttemptMs < GUARD_MS) return;

        if (p.getBoolean(KEY_REQUIRE_BT, true) && !isHeadsetConnected()) {
            setLastResult("Skipped: Muse opened but no Bluetooth headset connected");
            return;
        }
        // Voice gate (v1.5, v1.9 phone-mic): only a recent voice signal
        // opens the gate. Manual taps set no signal, so they are
        // skipped here. The signal is consumed on pass, so a post-call
        // return to Muse's home screen does not re-fire (this covers
        // the old B1 re-call). v1.9: the signal can come from the
        // headset (SCO), from an Assistant recording heard via the
        // phone mic (needs the mic permission), or from a live
        // recording poll - all three stamp the same single timestamp,
        // so a headset open that fires both SCO and recording still
        // counts once.
        long elapsed = now - lastVoiceSignalMs;
        if (elapsed > VOICE_WINDOW_MS && !pollActiveVoiceRecording() && !isAssistantWindowVisible()) {
            String hint = hasMicPermission()
                    ? ""
                    : " (mic permission not granted - phone-mic voice detection needs it)";
            Log.i(GATE_TAG, "Skipped: Muse opened manually (last voice signal " + elapsed + "ms ago, reason=" + lastVoiceSignalReason + ")" + hint);
            setLastResult("Skipped: Muse opened manually (no recent voice signal)" + hint);
            return;
        }
        elapsed = now - lastVoiceSignalMs;
        // v1.8: never start a second call while one is already active.
        // Re-opening Muse mid-call (voice "open Muse app") fires a
        // fresh-open event; tapping Call then would end the call in
        // progress. Skip without consuming the voice signal or
        // touching the 8 s guard, so a later real open still works.
        if (isCallActiveNow()) {
            // v1.195: remember we saw a call in progress - if the
            // next open finds it gone, that is the call ending, and
            // the cooldown starts there (covers the case where the
            // background check never observed the end, e.g. the user
            // left Muse mid-call).
            lastCallActiveSeenMs = now;
            Log.i(TAG, "Skipped: call already active - not starting another");
            setLastResult("Skipped: call already active");
            return;
        }
        // v1.195: the call was active recently and is gone now - it
        // just ended. Start the post-call cooldown and treat this
        // open as manual, even if a stamp is fresh (a lingering
        // overlay can re-stamp the window after hang-up).
        if (lastCallActiveSeenMs != 0L && now - lastCallActiveSeenMs < CALL_ACTIVE_MEMORY_MS) {
            lastCallActiveSeenMs = 0L;
            noteCallEnded();
            Log.i(TAG, "Skipped: call just ended - post-call cooldown");
            setLastResult("Skipped: call just ended (post-call cooldown)");
            return;
        }
        lastCallActiveSeenMs = 0L;
        lastAttemptMs = now;
        Log.i(GATE_TAG, "Allowed: Voice-initiated Muse open (" + elapsed + "ms after " + lastVoiceSignalReason + ")");
        lastVoiceSignalMs = 0L; // Consume signal so post-call return to Muse home does not re-trigger
        // v1.7: a fresh call attempt cancels any pending background
        // check from a previous call.
        handler.removeCallbacks(backgroundCheck);
        callStartedByUs = false;
        // v1.195: fresh attempt - the backgrounding streak starts over.
        callSeenActive = false;
        notInCallStreak = 0;
        int waitMs = p.getInt(KEY_WAIT_MS, 2000);
        handler.postDelayed(() -> tryTap(0), waitMs);
    }

    private void tryTap(int attempt) {
        // S3: the wait may have outlived a settings change - re-check
        // enabled and the headset before touching the screen. Each
        // retry re-enters here, so this covers retries too.
        SharedPreferences p0 = getPrefs();
        if (!p0.getBoolean(KEY_ENABLED, true)) {
            Log.i(TAG, "tryTap aborted: auto-call disabled while waiting");
            setLastResult("Skipped: auto-call turned off before tap");
            return;
        }
        // v1.15 anti-piracy backstop: never tap on a re-signed copy.
        if (!isSignatureValid(this)) {
            Log.w(TAG, "tryTap aborted: signature check failed");
            setLastResult("Skipped: signature check failed - this copy is not the original");
            return;
        }
        if (p0.getBoolean(KEY_REQUIRE_BT, true) && !isHeadsetConnected()) {
            Log.i(TAG, "tryTap aborted: headset disconnected while waiting");
            setLastResult("Skipped: headset disconnected before tap");
            return;
        }
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) {
            retryOrGiveUp(attempt, "no active window yet");
            return;
        }
        try {
            SharedPreferences p = getPrefs();
            String target = p.getString(KEY_MUSE_PACKAGE, DEFAULT_MUSE_PACKAGE);
            CharSequence rootPkg = root.getPackageName();
            if (rootPkg == null || !target.equals(rootPkg.toString())) {
                // Muse is not the foreground window yet (or anymore); never tap blindly.
                retryOrGiveUp(attempt, "foreground window is not Muse");
                return;
            }
            AccessibilityNodeInfo button = null;
            // v1.8: never tap Call while a call is already active.
            // Backstop for a mid-call re-open: the gate above should
            // have skipped it, but if the call started after the gate
            // passed, this stops the tap from ending it. Uses its own
            // fresh root - isCallActive recycles the tree it walks.
            if (isCallActiveNow()) {
                Log.i(TAG, "tryTap aborted: call already active - not tapping");
                setLastResult("Skipped: call already active");
                return;
            }
            button = findCallButton(root);
            if (button != null) {
                try {
                    learnFallbackSpot(button);
                    Log.i(TAG, "Found Call button, clicking it");
                    boolean clicked = button.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                    setLastResult("Tapped the Call button");
                    if (clicked) {
                        // v1.194 item 3: chime so Pascal knows the
                        // tap fired without looking at the screen.
                        playChime();
                        // v1.194 item 4: count the call.
                        incrementCallCount();
                        // v1.7: we started a call - watch for it
                        // ending so we can background Muse afterwards.
                        // First check after the 8 s guard has passed.
                        callStartedByUs = true;
                        // v1.195: the call just started - the
                        // backgrounding streak starts over.
                        callSeenActive = false;
                        notInCallStreak = 0;
                        handler.removeCallbacks(backgroundCheck);
                        handler.postDelayed(backgroundCheck, GUARD_MS + 2000);
                    }
                } finally {
                    button.recycle();
                }
                return;
            }
            if (attempt + 1 < MAX_ATTEMPTS) {
                handler.postDelayed(() -> tryTap(attempt + 1), RETRY_DELAY_MS);
            } else {
                Log.i(TAG, "Call button not found by description, tapping fallback coordinates");
                tapAtFallbackCoords();
            }
        } finally {
            root.recycle();
        }
    }

    private void retryOrGiveUp(int attempt, String reason) {
        if (attempt + 1 < MAX_ATTEMPTS) {
            Log.i(TAG, "Retrying (" + reason + ")");
            handler.postDelayed(() -> tryTap(attempt + 1), RETRY_DELAY_MS);
        } else {
            Log.i(TAG, "Giving up (" + reason + ")");
            setLastResult("Gave up: " + reason);
        }
    }

    // Finds the Call button: any on-screen element labelled "call",
    // then its nearest clickable ancestor. If several match, the
    // highest one on screen wins (the top-bar phone icon). Losing
    // nodes are recycled; the winner stays alive for the caller to
    // tap and recycle (N3). A clickable from getParent() is only
    // recycled here if it is not one of the labelled nodes - those
    // are recycled in the final loop, so nothing is recycled twice.
    private AccessibilityNodeInfo findCallButton(AccessibilityNodeInfo root) {
        List<AccessibilityNodeInfo> labelled = new ArrayList<>();
        collectCallLabels(root, labelled);
        AccessibilityNodeInfo best = null;
        Rect bestRect = null;
        for (AccessibilityNodeInfo node : labelled) {
            AccessibilityNodeInfo clickable = nearestClickable(node);
            if (clickable == null) continue;
            Rect r = new Rect();
            clickable.getBoundsInScreen(r);
            if (best == null || r.top < bestRect.top) {
                if (best != null && best != clickable && !labelled.contains(best)) {
                    best.recycle();
                }
                best = clickable;
                bestRect = r;
            } else if (clickable != best && !labelled.contains(clickable)) {
                clickable.recycle();
            }
        }
        for (AccessibilityNodeInfo node : labelled) {
            if (node != best) node.recycle();
        }
        return best;
    }

    private AccessibilityNodeInfo nearestClickable(AccessibilityNodeInfo node) {
        AccessibilityNodeInfo cur = node;
        while (cur != null && !cur.isClickable()) {
            AccessibilityNodeInfo parent = cur.getParent();
            if (cur != node) cur.recycle();
            cur = parent;
        }
        return cur;
    }

    private void collectCallLabels(AccessibilityNodeInfo node, List<AccessibilityNodeInfo> out) {
        if (node == null) return;
        if (isCallLabel(node.getContentDescription(), node.getText())) out.add(node);
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child == null) continue;
            int before = out.size();
            collectCallLabels(child, out);
            // Recycle the child unless it was itself added to the list
            // (it is added at entry, before its own children, so it
            // sits at index "before" when it was added).
            if (out.size() == before || out.get(before) != child) child.recycle();
        }
    }

    // "Call" in a few common languages, so non-English phones find the
    // button by label too. Matched as whole words, not substrings, and
    // any label carrying a hang-up word is rejected first - so "End
    // call" can never be tapped as the Call button (S2). A hang-up word
    // in either field wins over a call word in the other, so the
    // description is never trusted over a hang-up text, or vice versa.
    private static final String[] CALL_WORDS =
            {"call", "appeler", "llamar", "anrufen", "chiamare", "ligar"};
    private static final String[] DENY_WORDS =
            {"end", "decline", "cancel", "missed", "reject"};

    private boolean isCallLabel(CharSequence desc, CharSequence text) {
        String d = desc == null ? "" : desc.toString().toLowerCase(Locale.US);
        String t = text == null ? "" : text.toString().toLowerCase(Locale.US);
        if (hasWord(d, DENY_WORDS) || hasWord(t, DENY_WORDS)) return false;
        if (d.contains("hang up") || t.contains("hang up")) return false;
        return hasWord(d, CALL_WORDS) || hasWord(t, CALL_WORDS);
    }

    private boolean hasWord(String s, String[] words) {
        for (String token : s.split("[^a-z]+")) {
            if (token.isEmpty()) continue;
            for (String w : words) {
                if (token.equals(w)) return true;
            }
        }
        return false;
    }

    // Learns the fallback spot from a successful label tap: saves the
    // button's position as fractions of the screen, so the fallback is
    // already right for this phone if the label ever disappears.
    private void learnFallbackSpot(AccessibilityNodeInfo button) {
        Rect r = new Rect();
        button.getBoundsInScreen(r);
        DisplayMetrics dm = getResources().getDisplayMetrics();
        if (dm.widthPixels <= 0 || dm.heightPixels <= 0) return;
        float fx = (float) r.centerX() / dm.widthPixels;
        float fy = (float) r.centerY() / dm.heightPixels;
        getPrefs().edit().putFloat(KEY_TAP_FX, fx).putFloat(KEY_TAP_FY, fy).apply();
    }

    private void tapAtFallbackCoords() {
        SharedPreferences p = getPrefs();
        float fx = p.getFloat(KEY_TAP_FX, DEFAULT_TAP_FX);
        float fy = p.getFloat(KEY_TAP_FY, DEFAULT_TAP_FY);
        DisplayMetrics dm = getResources().getDisplayMetrics();
        float x = fx * dm.widthPixels;
        float y = fy * dm.heightPixels;
        Path path = new Path();
        path.moveTo(x, y);
        GestureDescription.StrokeDescription stroke =
                new GestureDescription.StrokeDescription(path, 0, 50);
        dispatchGesture(new GestureDescription.Builder().addStroke(stroke).build(), null, null);
        setLastResult("Call button not found by name, tapped fallback spot (" + Math.round(fx * 100) + "%, " + Math.round(fy * 100) + "%)");
        // v1.194 item 3: the fallback tap starts a call too, so it
        // chimes like the label tap.
        playChime();
        // v1.194 item 4: count the call.
        incrementCallCount();
        // v1.7: the fallback tap aims at the Call button, so treat it
        // as a call start too.
        callStartedByUs = true;
        // v1.195: the call just started - the backgrounding streak
        // starts over.
        callSeenActive = false;
        notInCallStreak = 0;
        handler.removeCallbacks(backgroundCheck);
        handler.postDelayed(backgroundCheck, GUARD_MS + 2000);
    }

    private boolean isHeadsetConnected() {
        try {
            BluetoothManager manager =
                    (BluetoothManager) getSystemService(Context.BLUETOOTH_SERVICE);
            BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
            if (adapter == null || !adapter.isEnabled()) return false;
            return adapter.getProfileConnectionState(BluetoothProfile.HEADSET)
                    == BluetoothProfile.STATE_CONNECTED;
        } catch (SecurityException e) {
            Log.w(TAG, "Missing BLUETOOTH_CONNECT permission", e);
            return false;
        }
    }

    private void setLastResult(String result) {
        String time = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
        getPrefs().edit().putString(KEY_LAST_RESULT, time + " - " + result).apply();
    }

    private SharedPreferences getPrefs() {
        return getSharedPreferences(PREFS, MODE_PRIVATE);
    }

    @Override
    public void onInterrupt() {
    }
}
