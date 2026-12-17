package com.pascal.museautocall;

import android.Manifest;
import android.app.Activity;
import android.app.role.RoleManager;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.Icon;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity {
    private static final int REQ_BT = 1;
    private static final int REQ_MIC = 2;
    // v1.19: request code for the call-redirection role prompt.
    private static final int REQ_ROLE_CALL_REDIRECTION = 1001;

    private EditText packageField;
    private EditText xField;
    private EditText yField;
    private EditText waitField;
    // v1.196 item 1 (voice names): five blank entries for the names
    // the user calls their Muse, plus the five launcher-alias slots.
    private EditText[] nameFields;
    private CheckBox[] aliasBoxes;
    // The five pre-declared alias components (see the manifest).
    // Their labels are fixed at build time, so they only carry the
    // names below - the typed names become shortcuts.
    // v1.198 (queue item 1, v2 handoff): slots 3-5 carry the real
    // dictionary names Gemini recognizes (Liliana, Lilliana,
    // Leilani); slots 1-2 keep the generic Muse names.
    private static final String[] ALIAS_CLASS_NAMES = {
            ".AliasMuse", ".AliasMuseApp", ".AliasLiliana",
            ".AliasLilliana", ".AliasLeilani" };
    private static final String[] ALIAS_LABELS = {
            "Muse", "Muse App", "Liliana", "Lilliana", "Leilani" };
    private CheckBox enabledBox;
    private CheckBox requireBtBox;
    private CheckBox nightModeBox;
    private CheckBox chimeBox;
    // v1.196 item 6 (disabled states): these two buttons are only
    // enabled when their action applies - Test needs the service on,
    // Allow call redirection needs the role not yet held - so the
    // greyed state is real, not decoration.
    private Button testButton;
    private Button roleButton;
    // v1.1991 item 5 (sound icon): the speaker beside the title.
    private Button soundButton;
    private CheckBox btPermissionBox;
    private CheckBox micPermissionBox;
    private TextView statusText;
    private TextView counterText;
    private LinearLayout rootLayout;
    // v1.197 item 3 (Advanced folds away): the header toggles the
    // Advanced fields open/closed; the choice is remembered.
    private static final String KEY_ADVANCED_EXPANDED = "advanced_expanded";
    private LinearLayout advancedBody;
    private TextView advancedHeader;
    // v1.3.0: collapsible section bodies/headers (items 8+9),
    // timer/stats views (items 2+7). setupBody is special: it
    // auto-collapses once accessibility is detected on.
    private LinearLayout setupBody;
    private TextView setupHeader;
    private TextView timerText;
    private TextView statsText;
    private final Handler timerHandler = new Handler(Looper.getMainLooper());
    private final Runnable timerTick = new Runnable() {
        @Override public void run() {
            updateTimerText();
            timerHandler.postDelayed(this, 1000L);
        }
    };
    private static final String KEY_SETUP_RESET_PENDING = "setup_reset_pending";
    private static final String KEY_NOTES = "call_notes";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        // v1.194 item 2 (day / night mode): pick the base theme before
        // the layout inflates, so the whole screen comes up in the
        // saved mode. The manifest theme is the light one; night
        // switches to the dark Material theme for this activity.
        if (getSharedPreferences(MuseCallService.PREFS, Context.MODE_PRIVATE)
                .getBoolean(MuseCallService.KEY_NIGHT_MODE, false)) {
            setTheme(android.R.style.Theme_Material);
        }
        super.onCreate(savedInstanceState);
        // v1.1992 item 1 (safety consent screen): no consent, no
        // app. The five voice aliases target MainActivity directly,
        // so the gate has to live here, not in a launcher swap -
        // redirect to the clickwrap screen before inflating any UI.
        if (!ConsentManager.hasAcceptedConsent(this)) {
            startActivity(new Intent(this, SafetyConsentActivity.class));
            finish();
            return;
        }
        // v1.3.0 item 10: the action bar repeated the app name
        // above the in-layout title - hide it, keep the lower one.
        if (getActionBar() != null) getActionBar().hide();
        setContentView(R.layout.activity_main);

        packageField = findViewById(R.id.package_field);
        xField = findViewById(R.id.x_field);
        yField = findViewById(R.id.y_field);
        waitField = findViewById(R.id.wait_field);
        enabledBox = findViewById(R.id.enabled_box);
        requireBtBox = findViewById(R.id.require_bt_box);
        nightModeBox = findViewById(R.id.night_mode_box);
        chimeBox = findViewById(R.id.chime_box);
        statusText = findViewById(R.id.status_text);
        counterText = findViewById(R.id.counter_text);
        rootLayout = findViewById(R.id.root_layout);
        // v1.196 item 1 (voice names): the five name fields and the
        // five alias toggles (listeners attach after loadSettings).
        nameFields = new EditText[]{
                findViewById(R.id.name_field_1),
                findViewById(R.id.name_field_2),
                findViewById(R.id.name_field_3),
                findViewById(R.id.name_field_4),
                findViewById(R.id.name_field_5)};
        aliasBoxes = new CheckBox[]{
                findViewById(R.id.alias_box_1),
                findViewById(R.id.alias_box_2),
                findViewById(R.id.alias_box_3),
                findViewById(R.id.alias_box_4),
                findViewById(R.id.alias_box_5)};

        loadSettings();
        // v1.197 item 3 (Advanced folds away): tap the Advanced
        // header to open or close the fields; the arrow shows the
        // state, and the choice is remembered across launches.
        advancedHeader = findViewById(R.id.header_advanced);
        advancedBody = findViewById(R.id.advanced_body);
        if (advancedHeader != null && advancedBody != null) {
            setAdvancedExpanded(prefs().getBoolean(KEY_ADVANCED_EXPANDED, false));
            advancedHeader.setOnClickListener(v -> {
                playClick();
                boolean expanded = advancedBody.getVisibility() != View.VISIBLE;
                setAdvancedExpanded(expanded);
                prefs().edit().putBoolean(KEY_ADVANCED_EXPANDED, expanded).apply();
            });
        }
        // v1.194 item 7 (royal colors): paint the screen in the
        // saved mode's royal palette.
        applyRoyalTheme();

        // v1.196 item 1 (voice names): the alias toggles reflect the
        // real component state, then publish the shortcuts for the
        // saved names (only re-publishes when the names changed).
        for (int i = 0; i < aliasBoxes.length; i++) {
            final int slot = i;
            aliasBoxes[i].setChecked(isAliasEnabled(slot));
            aliasBoxes[i].setOnCheckedChangeListener((buttonView, isChecked) ->
                    setAliasEnabled(slot, isChecked));
        }
        // v1.1991 item 2 (names stick between upgrades): the typed
        // names live in SharedPreferences, which survive an in-place
        // update - but re-publish the shortcuts on the first launch
        // after an update anyway, so the launcher entries are there
        // even if the system dropped them. Clearing the saved
        // signature makes maybePublishVoiceNameShortcuts() below
        // re-publish even when the names did not change.
        int storedVersion = prefs().getInt(MuseCallService.KEY_LAST_VERSION_CODE, -1);
        int currentVersion = currentVersionCode();
        if (storedVersion != currentVersion) {
            prefs().edit().putInt(MuseCallService.KEY_LAST_VERSION_CODE, currentVersion).apply();
            prefs().edit().putString(MuseCallService.KEY_VOICE_NAMES_SIG, "").apply();
            // v1.3.0 item 9: after an update, Setup shows expanded
            // again (accessibility turns off on update anyway);
            // auto-collapse resumes once the user toggles it or
            // the service is detected on after that first look.
            prefs().edit().putBoolean(KEY_SETUP_RESET_PENDING, true)
                    .remove("section_setup_expanded").apply();
        }
        maybePublishVoiceNameShortcuts();
        wireV130Sections();

        // v1.1991 item 5 (sound icon + quieter buttons): the speaker
        // icon beside the title mutes the button sounds. Tapping it
        // flips the saved mute state; the tap's own sound follows
        // the new state, so unmuting plays the whoosh and muting
        // stays silent. First install starts unmuted.
        soundButton = findViewById(R.id.sound_button);
        updateSoundButton();
        soundButton.setOnClickListener(v -> {
            boolean muted = !prefs().getBoolean(MuseCallService.KEY_BUTTON_SOUNDS_MUTED, false);
            prefs().edit().putBoolean(MuseCallService.KEY_BUTTON_SOUNDS_MUTED, muted).apply();
            updateSoundButton();
            playClick();
        });

        // S4: the checkboxes act at once - each change saves right
        // away, so backing out without tapping Save still keeps them.
        enabledBox.setOnCheckedChangeListener((buttonView, isChecked) -> {
            prefs().edit().putBoolean(MuseCallService.KEY_ENABLED, isChecked).apply();
            refreshStatus();
        });
        requireBtBox.setOnCheckedChangeListener((buttonView, isChecked) -> {
            prefs().edit().putBoolean(MuseCallService.KEY_REQUIRE_BT, isChecked).apply();
            refreshStatus();
        });
        // v1.194 item 2 (day / night mode): save at once like the
        // other boxes, then rebuild the screen in the new mode. The
        // box is set from the saved value in loadSettings() before
        // this listener is attached, so loading never triggers a
        // rebuild on its own.
        nightModeBox.setOnCheckedChangeListener((buttonView, isChecked) -> {
            prefs().edit().putBoolean(MuseCallService.KEY_NIGHT_MODE, isChecked).apply();
            recreate();
        });
        // v1.194 item 3 (chime on auto-tap): on/off for the chime.
        chimeBox.setOnCheckedChangeListener((buttonView, isChecked) -> {
            prefs().edit().putBoolean(MuseCallService.KEY_CHIME, isChecked).apply();
            refreshStatus();
        });

        Button saveButton = findViewById(R.id.save_button);
        saveButton.setOnClickListener(v -> {
            playClick();
            saveSettings();
        });

        // v1.1992 item 1 (safety consent screen): re-open the terms
        // read-only from Advanced, so the agreed text is always
        // one tap away.
        Button safetyTermsButton = findViewById(R.id.safety_terms_button);
        safetyTermsButton.setOnClickListener(v -> {
            playClick();
            Intent intent = new Intent(this, SafetyConsentActivity.class);
            intent.putExtra(SafetyConsentActivity.EXTRA_VIEW_ONLY, true);
            startActivity(intent);
        });

        // Item 1 (Dec 7, 2026): People Software credit footer -
        // tap opens the People Software home page in the browser.
        // The underline marks it as a link; colorizeViews already
        // gives it the body color in both day and night modes.
        TextView footerCredit = findViewById(R.id.footer_credit);
        footerCredit.setPaintFlags(footerCredit.getPaintFlags() | Paint.UNDERLINE_TEXT_FLAG);
        footerCredit.setOnClickListener(v -> {
            playClick();
            startActivity(new Intent(Intent.ACTION_VIEW,
                    Uri.parse("https://peoplesoftware.app")));
        });

        Button accessButton = findViewById(R.id.accessibility_button);
        accessButton.setOnClickListener(v -> {
            playClick();
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
        });

        // v1.19: one tap to ask for the call-redirection role, so
        // "Hey Google, call Leiliana" is intercepted while Google
        // Maps is navigating. No-ops if the role is already held.
        roleButton = findViewById(R.id.call_role_button);
        roleButton.setOnClickListener(v -> {
            playClick();
            ensureCallRedirectionRole();
        });

        // v1.1991 item 4 (turn things back off in-app): the app has
        // no API to revoke its own permissions or drop the call-
        // redirection role, so these jump straight to the Settings
        // screens where the user does it - App info, then
        // Permissions, for Bluetooth and the microphone; Default
        // apps, then Call redirection app, where None turns it off.
        Button permissionsOffButton = findViewById(R.id.permissions_off_button);
        permissionsOffButton.setOnClickListener(v -> {
            playClick();
            Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            intent.setData(Uri.parse("package:" + getPackageName()));
            startActivity(intent);
        });

        Button callRoleOffButton = findViewById(R.id.call_role_off_button);
        callRoleOffButton.setOnClickListener(v -> {
            playClick();
            startActivity(new Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS));
        });

        // v1.14: the permission checkboxes are untappable once ON.
        // A box is only tappable while its permission is actually
        // off, so a tap can ask for it. Once the permission is
        // granted the box is disabled (just shows the state) and its
        // box is green; while the permission is off the box is red.
        // OnClickListener (not OnCheckedChangeListener) so the
        // programmatic setChecked() in refreshStatus() never fires it.
        btPermissionBox = findViewById(R.id.bluetooth_permission_box);
        btPermissionBox.setOnClickListener(v -> onBtPermissionBoxClicked());

        micPermissionBox = findViewById(R.id.microphone_permission_box);
        micPermissionBox.setOnClickListener(v -> onMicPermissionBoxClicked());

        Button refreshButton = findViewById(R.id.refresh_button);
        refreshButton.setOnClickListener(v -> {
            playClick();
            refreshStatus();
        });

        // v1.16: Reset clears the voice gate and the stored "Last"
        // result, so a stuck skip can be cleared. It changes no
        // setting and does not turn the service off.
        Button resetButton = findViewById(R.id.reset_button);
        resetButton.setOnClickListener(v -> {
            playClick();
            MuseCallService.resetGate();
            refreshStatus();
            Toast.makeText(this, "Reset", Toast.LENGTH_SHORT).show();
        });

        // v1.17: Unload turns the Accessibility service completely
        // off, so it stops firing and won't interfere with the
        // voice-launcher app. The app stays installed; re-enable in
        // Settings > Accessibility to turn it back on.
        Button unloadButton = findViewById(R.id.unload_button);
        unloadButton.setOnClickListener(v -> {
            playClick();
            MuseCallService.unload();
            refreshStatus();
            Toast.makeText(this, "Unloaded - turn it back on in Accessibility Settings", Toast.LENGTH_LONG).show();
        });

        // v1.194 item 6 (test button): stamps the voice gate and opens
        // Muse, so the real tap path runs without talking to Google.
        testButton = findViewById(R.id.test_button);
        testButton.setOnClickListener(v -> {
            playClick();
            boolean ok = MuseCallService.testVoiceOpen();
            Toast.makeText(this, ok
                    ? "Testing - opening Muse, watch for the tap"
                    : "Test needs the service on - switch it on in Accessibility Settings",
                    Toast.LENGTH_LONG).show();
        });

        // v1.196 item 3 ("?" help marks): one short line per
        // control, shown as a toast - no walls of text, no clutter.
        wireHelp(R.id.help_refresh,
                "Re-reads the service, headset and permission state.");
        wireHelp(R.id.help_accessibility,
                "Opens Android Accessibility Settings so you can switch the service on.");
        wireHelp(R.id.help_bt_permission,
                "Lets the app see when a Bluetooth headset connects.");
        wireHelp(R.id.help_mic_permission,
                "Lets the app hear when the Assistant is listening. It never records audio.");
        wireHelp(R.id.help_call_role,
                "Lets this app catch the dummy call number and open Muse instead.");
        wireHelp(R.id.help_enabled,
                "Master switch for auto-calling.");
        wireHelp(R.id.help_require_bt,
                "Only auto-call when a Bluetooth headset is connected.");
        wireHelp(R.id.help_night_mode,
                "Dark purple screen instead of pale lavender.");
        wireHelp(R.id.help_chime,
                "Plays a two-note chime when the app taps Call for you.");
        wireHelp(R.id.help_reset,
                "Clears the voice gate and the last result. Changes no setting.");
        wireHelp(R.id.help_unload,
                "Turns the service fully off until you switch it back on in Accessibility Settings.");
        wireHelp(R.id.help_test,
                "Pretends a voice command opened Muse, so you can test the tap without talking.");
        wireHelp(R.id.help_save,
                "Saves the package, tap point, wait time and voice names below.");
    }

    @Override
    protected void onPause() {
        super.onPause();
        timerHandler.removeCallbacks(timerTick);
        // v1.3.0 item 9: the post-update expanded Setup has been
        // seen; from the next launch, auto-collapse applies again.
        if (prefs().getBoolean(KEY_SETUP_RESET_PENDING, false)) {
            prefs().edit().putBoolean(KEY_SETUP_RESET_PENDING, false).apply();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStatus();
        timerHandler.removeCallbacks(timerTick);
        timerHandler.post(timerTick);
        // v1.194 item 7 (royal colors): re-paint in case the mode
        // changed while the app was away.
        applyRoyalTheme();
    }

    // v1.197 item 3 (Advanced folds away): show or hide the
    // Advanced fields and point the header arrow at the state.
    private void setAdvancedExpanded(boolean expanded) {
        if (advancedBody == null || advancedHeader == null) return;
        advancedBody.setVisibility(expanded ? View.VISIBLE : View.GONE);
        advancedHeader.setText(expanded ? "Advanced \u25BE" : "Advanced \u25B8");
    }

    // v1.196 item 3 ("?" help marks): tapping a "?" shows one
    // short line about that control, then goes away. The whoosh
    // plays too, so the "?" feels like any other tap.
    private void wireHelp(int helpButtonId, String text) {
        Button helpButton = findViewById(helpButtonId);
        if (helpButton == null) return;
        helpButton.setOnClickListener(v -> {
            playClick();
            Toast.makeText(this, text, Toast.LENGTH_LONG).show();
        });
    }

    // v1.1991 item 5: the speaker icon shows the button-sound state
    // - speaker with waves while sounds are on, muted speaker
    // while they are off. (Glyphs as escapes: javac here is ASCII.)
    private void updateSoundButton() {
        if (soundButton == null) return;
        boolean muted = prefs().getBoolean(MuseCallService.KEY_BUTTON_SOUNDS_MUTED, false);
        soundButton.setText(muted ? "\uD83D\uDD07" : "\uD83D\uDD0A");
    }

    // v1.196 item 4 (door whoosh): button taps sound like a Star
    // Trek Enterprise door - a short synthesized whoosh bundled in
    // the app (res/raw/whoosh.wav, made by synth-whoosh.py at build
    // time), played on the music stream so a silenced phone stays
    // quiet. A MediaPlayer is made per tap and released when the
    // sound ends, so nothing is held open. The auto-tap chime in
    // MuseCallService is a different sound and is untouched.
    // v1.1991 item 5 (sound icon + quieter buttons): the speaker
    // icon mutes the button sounds, and the whoosh plays at half
    // volume (50% quieter).
    private void playClick() {
        if (prefs().getBoolean(MuseCallService.KEY_BUTTON_SOUNDS_MUTED, false)) return;
        try {
            MediaPlayer mp = MediaPlayer.create(this, R.raw.whoosh);
            if (mp == null) return;
            mp.setVolume(0.5f, 0.5f);
            mp.setOnCompletionListener(MediaPlayer::release);
            mp.start();
        } catch (Exception e) {
            Log.w("MainActivity", "Whoosh failed", e);
        }
    }

    // v1.194 item 7 (royal colors): the whole app in a royal palette -
    // deep purple and gold. Day is a pale lavender base, night is a
    // deep royal purple base; the gold headers and purple buttons read
    // in both. Applied in code (not a theme) so it follows the
    // day/night setting. The buttons carry their own royal drawable
    // from the layout; this paints the background, headers, text, and
    // fields. The permission boxes keep their solid green/red blocks -
    // those are the grant indicator, not decoration.
    private void applyRoyalTheme() {
        boolean night = prefs().getBoolean(MuseCallService.KEY_NIGHT_MODE, false);
        int bg = night ? 0xFF1E0A38 : 0xFFF7F3FF;
        int gold = night ? 0xFFE6C25A : 0xFF8A6D00;
        int body = night ? 0xFFF0EAFB : 0xFF2A1A3A;
        int editBg = night ? 0xFF2A1845 : 0xFFFFFFFF;
        if (rootLayout != null) rootLayout.setBackgroundColor(bg);
        colorizeViews(rootLayout, gold, body, editBg);
    }

    private void colorizeViews(ViewGroup parent, int gold, int body, int editBg) {
        if (parent == null) return;
        for (int i = 0; i < parent.getChildCount(); i++) {
            View v = parent.getChildAt(i);
            if (v instanceof ViewGroup) {
                colorizeViews((ViewGroup) v, gold, body, editBg);
            } else if (v instanceof CheckBox) {
                // CheckBox extends Button, so it must be checked
                // before Button - its text takes the body color.
                ((TextView) v).setTextColor(body);
            } else if (v instanceof Button) {
                // v1.197 item 4 ("?" contrast): the gold "?" marks
                // are text on the plain background, not on a button
                // face, so they take the mode gold - dark gold on
                // pale lavender in the day (~4.6:1), bright gold on
                // deep purple at night. The plain #D4AF37 gold in
                // the layout is only ~2:1 on the light background,
                // too faint to read. Action buttons carry their own
                // royal drawable + white text and are left alone.
                if (isHelpButton(v.getId())) {
                    ((TextView) v).setTextColor(gold);
                }
            } else if (v instanceof EditText) {
                ((EditText) v).setTextColor(body);
                v.setBackgroundColor(editBg);
            } else if (v instanceof TextView) {
                int id = v.getId();
                if (id == R.id.step_tick_1
                        || id == R.id.step_tick_2
                        || id == R.id.step_tick_3
                        || id == R.id.step_tick_4
                        || id == R.id.step_tick_5) {
                    // v1.197 item 5: the green done ticks stay green
                    // in both modes - they are the state, not body
                    // text, so the royal recolor leaves them alone.
                } else if (id == R.id.title_text
                        || id == R.id.header_status
                        || id == R.id.header_setup
                        || id == R.id.header_service
                        || id == R.id.header_voice_names
                        || id == R.id.header_actions
                        || id == R.id.header_permissions
                        || id == R.id.header_additional
                        || id == R.id.header_schedule
                        || id == R.id.header_notes
                        || id == R.id.header_advanced) {
                    ((TextView) v).setTextColor(gold);
                } else {
                    ((TextView) v).setTextColor(body);
                }
            }
        }
    }

    // v1.197 item 4 ("?" contrast): the 13 gold "?" help buttons.
    private static boolean isHelpButton(int id) {
        return id == R.id.help_refresh
                || id == R.id.help_accessibility
                || id == R.id.help_bt_permission
                || id == R.id.help_mic_permission
                || id == R.id.help_call_role
                || id == R.id.help_enabled
                || id == R.id.help_require_bt
                || id == R.id.help_night_mode
                || id == R.id.help_chime
                || id == R.id.help_reset
                || id == R.id.help_unload
                || id == R.id.help_test
                || id == R.id.help_save;
    }

    private SharedPreferences prefs() {
        return getSharedPreferences(MuseCallService.PREFS, Context.MODE_PRIVATE);
    }

    // v1.196 item 1 (voice names): the five typed-name keys, in slot
    // order, so the fields, the save and the shortcuts all agree.
    private static String[] voiceNameKeys() {
        return new String[]{
                MuseCallService.KEY_VOICE_NAME_1,
                MuseCallService.KEY_VOICE_NAME_2,
                MuseCallService.KEY_VOICE_NAME_3,
                MuseCallService.KEY_VOICE_NAME_4,
                MuseCallService.KEY_VOICE_NAME_5};
    }

    // v1.196 item 1 (launcher aliases): the real on/off state of a
    // pre-declared alias slot, read from the PackageManager. The
    // manifest declares every slot disabled, so a fresh install
    // reads all five as off.
    private boolean isAliasEnabled(int slot) {
        try {
            ComponentName cn = new ComponentName(this,
                    getPackageName() + ALIAS_CLASS_NAMES[slot]);
            return getPackageManager().getComponentEnabledSetting(cn)
                    == PackageManager.COMPONENT_ENABLED_STATE_ENABLED;
        } catch (Exception e) {
            return false;
        }
    }

    private void setAliasEnabled(int slot, boolean enabled) {
        try {
            ComponentName cn = new ComponentName(this,
                    getPackageName() + ALIAS_CLASS_NAMES[slot]);
            getPackageManager().setComponentEnabledSetting(cn,
                    enabled ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                            : PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP);
            Toast.makeText(this, enabled
                    ? "Launcher entry on: " + ALIAS_LABELS[slot]
                    : "Launcher entry off: " + ALIAS_LABELS[slot],
                    Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Log.w("MainActivity", "Alias toggle failed", e);
        }
    }

    // v1.1991 item 2: the version code this install is running, read
    // from the PackageManager, so the first launch after an update
    // can be told apart from an ordinary launch.
    private int currentVersionCode() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionCode;
        } catch (Exception e) {
            return -1;
        }
    }

    // v1.196 item 1 (voice names): re-publish the name shortcuts only
    // when the typed names changed since the last publish - the
    // ShortcutManager is rate-limited, so a republish on every
    // launch would burn the budget for nothing.
    private void maybePublishVoiceNameShortcuts() {
        String sig = "";
        String[] nameKeys = voiceNameKeys();
        for (int i = 0; i < nameKeys.length; i++) {
            sig += prefs().getString(nameKeys[i], "").trim() + "|";
        }
        if (sig.equals(prefs().getString(MuseCallService.KEY_VOICE_NAMES_SIG, ""))) return;
        publishVoiceNameShortcuts(sig);
    }

    // v1.196 item 1 (voice names): the mechanism that honours the
    // typed names. Manifest alias labels are fixed at build time, so
    // a typed name can never become an alias label - but a dynamic
    // shortcut CAN carry any label at runtime. Each non-empty typed
    // name becomes one shortcut labelled with exactly that name,
    // opening Muse (or this app if Muse is not installed). Saying
    // "Hey Google, open [name]" then matches the shortcut label.
    // Dynamic shortcuts need Android 7.1+; minSdk is 26, so the
    // guard below is only a backstop.
    private void publishVoiceNameShortcuts(String sig) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N_MR1) return;
        try {
            ShortcutManager sm = getSystemService(ShortcutManager.class);
            if (sm == null) return;
            List<ShortcutInfo> list = new ArrayList<>();
            String[] nameKeys = voiceNameKeys();
            for (int i = 0; i < nameKeys.length; i++) {
                String name = prefs().getString(nameKeys[i], "").trim();
                if (name.isEmpty()) continue;
                Intent intent = getPackageManager().getLaunchIntentForPackage(
                        MuseCallService.DEFAULT_MUSE_PACKAGE);
                if (intent == null) {
                    intent = getPackageManager().getLaunchIntentForPackage(getPackageName());
                }
                if (intent == null) continue;
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                list.add(new ShortcutInfo.Builder(this, "voice_name_" + (i + 1))
                        .setShortLabel(name)
                        .setLongLabel(name)
                        .setIcon(Icon.createWithResource(this,
                                getApplicationInfo().icon))
                        .setIntent(intent)
                        .build());
            }
            sm.setDynamicShortcuts(list);
            prefs().edit().putString(MuseCallService.KEY_VOICE_NAMES_SIG, sig).apply();
        } catch (Exception e) {
            Log.w("MainActivity", "Voice-name shortcuts failed", e);
        }
    }

    private void loadSettings() {
        SharedPreferences p = prefs();
        packageField.setText(p.getString(MuseCallService.KEY_MUSE_PACKAGE, MuseCallService.DEFAULT_MUSE_PACKAGE));
        xField.setText(String.valueOf(Math.round(p.getFloat(MuseCallService.KEY_TAP_FX, MuseCallService.DEFAULT_TAP_FX) * 100)));
        yField.setText(String.valueOf(Math.round(p.getFloat(MuseCallService.KEY_TAP_FY, MuseCallService.DEFAULT_TAP_FY) * 100)));
        waitField.setText(String.valueOf(p.getInt(MuseCallService.KEY_WAIT_MS, 2000)));
        enabledBox.setChecked(p.getBoolean(MuseCallService.KEY_ENABLED, true));
        requireBtBox.setChecked(p.getBoolean(MuseCallService.KEY_REQUIRE_BT, true));
        nightModeBox.setChecked(p.getBoolean(MuseCallService.KEY_NIGHT_MODE, false));
        chimeBox.setChecked(p.getBoolean(MuseCallService.KEY_CHIME, true));
        // v1.196 item 1 (voice names): blank by default - the user
        // types their own names; nothing is baked in.
        String[] nameKeys = voiceNameKeys();
        for (int i = 0; i < nameFields.length; i++) {
            nameFields[i].setText(p.getString(nameKeys[i], ""));
        }
    }

    private void saveSettings() {
        float fx = clampPercent(parseInt(xField.getText().toString(), 75)) / 100f;
        float fy = clampPercent(parseInt(yField.getText().toString(), 10)) / 100f;
        int wait = parseInt(waitField.getText().toString(), 2000);
        String pkg = packageField.getText().toString().trim();
        if (pkg.isEmpty()) pkg = MuseCallService.DEFAULT_MUSE_PACKAGE;
        prefs().edit()
                .putString(MuseCallService.KEY_MUSE_PACKAGE, pkg)
                .putFloat(MuseCallService.KEY_TAP_FX, fx)
                .putFloat(MuseCallService.KEY_TAP_FY, fy)
                .putInt(MuseCallService.KEY_WAIT_MS, wait)
                .putBoolean(MuseCallService.KEY_ENABLED, enabledBox.isChecked())
                .putBoolean(MuseCallService.KEY_REQUIRE_BT, requireBtBox.isChecked())
                .apply();
        // v1.196 item 1 (voice names): save the typed names, then
        // publish the shortcuts if the names changed.
        SharedPreferences.Editor nameEd = prefs().edit();
        String[] nameKeys = voiceNameKeys();
        for (int i = 0; i < nameFields.length; i++) {
            nameEd.putString(nameKeys[i], nameFields[i].getText().toString().trim());
        }
        nameEd.apply();
        maybePublishVoiceNameShortcuts();
        Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show();
        refreshStatus();
    }

    private int parseInt(String s, int fallback) {
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private int clampPercent(int v) {
        if (v < 0) return 0;
        if (v > 100) return 100;
        return v;
    }

    private void requestBtPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT}, REQ_BT);
        }
        // Below Android 12 there is no Bluetooth runtime permission;
        // the box is always checked and disabled there, so this is
        // never reached from a tap.
    }

    // v1.9: the voice gate needs the mic permission to see when the
    // Google Assistant is listening via the phone mic. The app never
    // records or stores audio - it only watches for the Assistant's
    // recording signal, so "Hey Google, Open Muse App" said to the
    // phone counts as a voice open instead of reading as manual.
    private void requestMicPermission() {
        requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
    }

    // v1.19: ask for the call-redirection role (Android 14). Only
    // one app can hold it; granting it here lets this app intercept
    // the dummy "call Leiliana" (555-0199) and open Muse over Maps.
    // If the role is already held or unavailable, nothing happens.
    private void ensureCallRedirectionRole() {
        RoleManager roleManager = getSystemService(RoleManager.class);
        if (roleManager != null
                && roleManager.isRoleAvailable(RoleManager.ROLE_CALL_REDIRECTION)
                && !roleManager.isRoleHeld(RoleManager.ROLE_CALL_REDIRECTION)) {
            Intent intent = roleManager.createRequestRoleIntent(RoleManager.ROLE_CALL_REDIRECTION);
            startActivityForResult(intent, REQ_ROLE_CALL_REDIRECTION);
        } else {
            Toast.makeText(this, "Call redirection role already held or not available",
                    Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_ROLE_CALL_REDIRECTION) {
            refreshStatus();
        }
    }

    private boolean isBtPermissionGranted() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true;
        return checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                == PackageManager.PERMISSION_GRANTED;
    }

    private boolean isMicPermissionGranted() {
        return checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED;
    }

    // v1.14: the box is only tappable while the permission is off
    // (it is disabled once granted), so a tap here always means
    // "ask for it". There is no off path any more - a checked box
    // cannot be tapped, so the v1.13 Settings-page route is gone.
    private void onBtPermissionBoxClicked() {
        requestBtPermission();
    }

    private void onMicPermissionBoxClicked() {
        requestMicPermission();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_MIC) {
            boolean granted = grantResults.length > 0
                    && grantResults[0] == PackageManager.PERMISSION_GRANTED;
            if (granted) {
                MuseCallService.onMicPermissionGranted();
            }
            Toast.makeText(this, granted
                    ? "Microphone permission granted - phone-mic voice detection on"
                    : "Microphone permission denied - phone-mic voice detection stays off",
                    Toast.LENGTH_LONG).show();
        }
        refreshStatus();
    }

    private boolean isServiceEnabled() {
        String enabled = Settings.Secure.getString(getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (enabled == null) return false;
        String id = getPackageName() + "/" + MuseCallService.class.getName();
        for (String s : enabled.split(":")) {
            if (s.equalsIgnoreCase(id)) return true;
        }
        return false;
    }

    private String headsetStatus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                        != PackageManager.PERMISSION_GRANTED) {
            return "Bluetooth permission not granted yet";
        }
        BluetoothManager manager =
                (BluetoothManager) getSystemService(Context.BLUETOOTH_SERVICE);
        BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
        if (adapter == null) return "No Bluetooth adapter";
        if (!adapter.isEnabled()) return "Bluetooth is off";
        try {
            boolean connected = adapter.getProfileConnectionState(BluetoothProfile.HEADSET)
                    == BluetoothProfile.STATE_CONNECTED;
            return connected ? "Headset connected" : "No headset connected";
        } catch (SecurityException e) {
            return "Bluetooth permission not granted yet";
        }
    }

    // v1.15: the permission box itself is a SOLID color block -
    // solid green when the permission is granted, solid red when it
    // is not. The solid color IS the indicator - no tinted checkbox,
    // no checkmark. The block is a GradientDrawable set as the
    // button drawable, sized to a checkbox square, so the box
    // itself is the color. One flat color for all states: a box is
    // only disabled while it is granted, so disabled always means
    // green and enabled always means red.
    private GradientDrawable solidBoxDrawable(boolean granted) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setColor(granted ? 0xFF2E9E44 : 0xFFD32F2F);
        float density = getResources().getDisplayMetrics().density;
        int size = Math.round(28 * density);
        d.setSize(size, size);
        d.setCornerRadius(2 * density);
        return d;
    }

    private void refreshStatus() {
        String service = isServiceEnabled() ? "ON" : "OFF";
        String last = prefs().getString(MuseCallService.KEY_LAST_RESULT, "Nothing yet");
        // v1.14: the permission checkboxes carry the on/off state now,
        // so they are synced to the real grant state on every refresh
        // (and on resume and on grant, which all come through here).
        // A box is only tappable while its permission is off
        // (setEnabled(!granted)); once granted it is disabled and
        // green, just showing the state. The v1.12 BT/mic status
        // lines are gone - the box is the state.
        // v1.15: the box itself is a SOLID color block (green =
        // granted, red = not) via setButtonDrawable, not a tint.
        boolean btGranted = isBtPermissionGranted();
        boolean micGranted = isMicPermissionGranted();
        btPermissionBox.setChecked(btGranted);
        btPermissionBox.setEnabled(!btGranted);
        btPermissionBox.setButtonDrawable(solidBoxDrawable(btGranted));
        micPermissionBox.setChecked(micGranted);
        micPermissionBox.setEnabled(!micGranted);
        micPermissionBox.setButtonDrawable(solidBoxDrawable(micGranted));
        // v1.15 anti-piracy: warn in the status if this copy was
        // re-signed with a different key (the service also refuses
        // to call in that case).
        String sigWarn = MuseCallService.isSignatureValid(this) ? ""
                : "\nWARNING: This copy is not signed by People Software - auto-call is disabled";
        statusText.setText("Auto-call service: " + service + "\n" + headsetStatus() + "\nLast: " + last + sigWarn);
        // v1.194 item 4 (calls auto-dialed counter): the tally lives
        // in the Status section and updates on every refresh.
        counterText.setText("Calls auto-dialed: "
                + prefs().getInt(MuseCallService.KEY_CALL_COUNT, 0));
        // v1.196 item 6 (clear disabled states): Test only works
        // with the service on, and Allow call redirection only
        // applies while the role is not yet held - grey them out
        // otherwise, so a tap never just does nothing. refreshStatus
        // runs on every resume and every grant, so the states stay
        // true without the user tapping anything.
        if (testButton != null) testButton.setEnabled(isServiceEnabled());
        if (roleButton != null) roleButton.setEnabled(!isCallRedirectionRoleHeld());
        // v1.197 item 5 (green ticks): each setup step shows a done
        // tick when its state is satisfied, so what's left reads at
        // a glance. Step 1 (restricted settings) has no direct API
        // to check - but the accessibility toggle cannot be switched
        // on without it, so service-on proves it was done. Step 5
        // reads the battery-optimization exemption directly.
        // refreshStatus runs on every resume and every grant, so the
        // ticks stay true without the user tapping anything.
        boolean serviceOn = isServiceEnabled();
        setStepTick(R.id.step_tick_1, serviceOn);
        setStepTick(R.id.step_tick_2, serviceOn);
        setStepTick(R.id.step_tick_3, btGranted && micGranted);
        setStepTick(R.id.step_tick_4, isCallRedirectionRoleHeld());
        setStepTick(R.id.step_tick_5, isBatteryUnrestricted());
        // v1.3.0 items 2+7: timer and favorite-times readouts.
        updateTimerText();
        updateStatsText();
        // v1.3.0 item 9: Setup auto-collapses once accessibility
        // is detected on, unless an update just reset it and the
        // user has not toggled it since.
        if (setupBody != null && serviceOn
                && !prefs().getBoolean(KEY_SETUP_RESET_PENDING, false)
                && setupBody.getVisibility() == View.VISIBLE) {
            setSectionExpanded(setupHeader, setupBody, "Setup", false);
            prefs().edit().putBoolean("section_setup_expanded", false).apply();
        }
        // v1.194 item 5 (home-screen widget): push the service state
        // to the widget whenever the status refreshes.
        AutoCallWidgetProvider.updateAllWidgets(this);
    }

    // v1.197 item 5 (green ticks): show or hide one step's done tick.
    private void setStepTick(int tickId, boolean done) {
        TextView tick = findViewById(tickId);
        if (tick != null) tick.setVisibility(done ? View.VISIBLE : View.GONE);
    }

    // v1.197 item 5 (green ticks): step 5 is done when Android is
    // told not to optimize this app's battery - the "Unrestricted"
    // setting. Querying it needs no permission.
    private boolean isBatteryUnrestricted() {
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            return pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
        } catch (Exception e) {
            return false;
        }
    }

    // v1.196 item 6 (disabled states): the call-redirection role
    // only exists on Android 10+; below that it is never held, so
    // the button stays enabled there.
    private boolean isCallRedirectionRoleHeld() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false;
        try {
            RoleManager roleManager = getSystemService(RoleManager.class);
            return roleManager != null
                    && roleManager.isRoleHeld(RoleManager.ROLE_CALL_REDIRECTION);
        } catch (Exception e) {
            return false;
        }
    }
    // ---- v1.3.0 wiring (queue items 1-9) ----

    private void setSectionExpanded(TextView header, LinearLayout body,
                                    String label, boolean expanded) {
        if (body == null || header == null) return;
        body.setVisibility(expanded ? View.VISIBLE : View.GONE);
        header.setText(label + (expanded ? " \u25BE" : " \u25B8"));
    }

    // Item 8: one collapsible section. The user's last toggle is
    // remembered; defaultExpanded applies on first run.
    private void wireSection(int headerId, int bodyId, String label,
                             String prefKey, boolean defaultExpanded) {
        TextView header = findViewById(headerId);
        LinearLayout body = findViewById(bodyId);
        if (header == null || body == null) return;
        setSectionExpanded(header, body, label,
                prefs().getBoolean(prefKey, defaultExpanded));
        header.setOnClickListener(v -> {
            playClick();
            boolean expanded = body.getVisibility() != View.VISIBLE;
            setSectionExpanded(header, body, label, expanded);
            prefs().edit().putBoolean(prefKey, expanded).apply();
        });
    }

    private void wireV130Sections() {
        // Item 9: Setup - expanded by default / after an update,
        // auto-collapsed in refreshStatus when accessibility is on.
        setupHeader = findViewById(R.id.header_setup);
        setupBody = findViewById(R.id.setup_body);
        if (setupHeader != null && setupBody != null) {
            boolean expanded = prefs().getBoolean(KEY_SETUP_RESET_PENDING, false)
                    || prefs().getBoolean("section_setup_expanded", !isServiceEnabled());
            setSectionExpanded(setupHeader, setupBody, "Setup", expanded);
            setupHeader.setOnClickListener(v -> {
                playClick();
                boolean now = setupBody.getVisibility() != View.VISIBLE;
                setSectionExpanded(setupHeader, setupBody, "Setup", now);
                prefs().edit().putBoolean("section_setup_expanded", now)
                        .putBoolean(KEY_SETUP_RESET_PENDING, false).apply();
            });
        }
        // Item 8 defaults: Permissions + Service expanded;
        // Voice names, Additional Entries, Actions collapsed.
        wireSection(R.id.header_permissions, R.id.permissions_body,
                "3. Permissions", "section_permissions_expanded", true);
        wireSection(R.id.header_service, R.id.service_body,
                "Service", "section_service_expanded", true);
        wireSection(R.id.header_voice_names, R.id.voice_names_body,
                "Voice names", "section_voice_expanded", false);
        wireSection(R.id.header_additional, R.id.additional_body,
                "Additional Entries", "section_additional_expanded", false);
        wireSection(R.id.header_actions, R.id.actions_body,
                "Actions", "section_actions_expanded", false);
        wireSection(R.id.header_schedule, R.id.schedule_body,
                "Reminders & schedule", "section_schedule_expanded", false);
        wireSection(R.id.header_notes, R.id.notes_body,
                "Call notes", "section_notes_expanded", false);

        timerText = findViewById(R.id.timer_text);
        statsText = findViewById(R.id.stats_text);
        Button stopTimer = findViewById(R.id.stop_timer_button);
        if (stopTimer != null) stopTimer.setOnClickListener(v -> {
            playClick();
            long started = prefs().getLong(MuseCallService.KEY_CALL_START_MS, 0L);
            if (started > 0L) {
                prefs().edit()
                        .putLong(MuseCallService.KEY_LAST_CALL_MS,
                                System.currentTimeMillis() - started)
                        .putLong(MuseCallService.KEY_CALL_START_MS, 0L)
                        .apply();
            }
            updateTimerText();
        });

        wireRemindersAndSchedule();
        wireNotes();
        updateTimerText();
        updateStatsText();
    }

    private static String fmtDuration(long ms) {
        long sec = Math.max(0L, ms / 1000L);
        return String.format(java.util.Locale.US, "%d:%02d:%02d",
                sec / 3600, (sec % 3600) / 60, sec % 60);
    }

    // Item 2: live elapsed time from the auto-tap; last call
    // length once it ends (service closes it out) or Stop is hit.
    private void updateTimerText() {
        if (timerText == null) return;
        long started = prefs().getLong(MuseCallService.KEY_CALL_START_MS, 0L);
        long last = prefs().getLong(MuseCallService.KEY_LAST_CALL_MS, 0L);
        if (started > 0L) {
            timerText.setText("Call timer: "
                    + fmtDuration(System.currentTimeMillis() - started));
        } else if (last > 0L) {
            timerText.setText("Last call: " + fmtDuration(last));
        } else {
            timerText.setText("Call timer: not running");
        }
    }

    // Item 7: top hours by auto-dialed calls.
    private void updateStatsText() {
        if (statsText == null) return;
        int[] hours = new int[24];
        String[] parts = prefs().getString(MuseCallService.KEY_HOUR_STATS, "").split(",");
        int total = 0;
        for (int i = 0; i < 24 && i < parts.length; i++) {
            try { hours[i] = Integer.parseInt(parts[i].trim()); }
            catch (NumberFormatException ignored) { }
            total += hours[i];
        }
        if (total == 0) {
            statsText.setText("Favorite call times: no calls yet");
            return;
        }
        StringBuilder sb = new StringBuilder("Favorite call times:");
        boolean[] used = new boolean[24];
        for (int rank = 0; rank < 3; rank++) {
            int best = -1;
            for (int i = 0; i < 24; i++) {
                if (!used[i] && hours[i] > 0
                        && (best < 0 || hours[i] > hours[best])) best = i;
            }
            if (best < 0) break;
            used[best] = true;
            sb.append(String.format(java.util.Locale.US, " %02d:00 (%d)%s",
                    best, hours[best], rank < 2 ? "," : ""));
        }
        statsText.setText(sb.toString());
    }

    private void requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(
                    new String[]{Manifest.permission.POST_NOTIFICATIONS}, 3);
        }
    }

    // Parse "HH:MM" (24h). Returns {hour, minute} or null.
    private int[] parseTimeField(EditText field) {
        if (field == null) return null;
        String[] parts = field.getText().toString().trim().split(":");
        if (parts.length != 2) return null;
        try {
            int h = Integer.parseInt(parts[0].trim());
            int m = Integer.parseInt(parts[1].trim());
            if (h < 0 || h > 23 || m < 0 || m > 59) return null;
            return new int[]{h, m};
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private void refreshRemindersText() {
        TextView text = findViewById(R.id.reminders_text);
        if (text == null) return;
        String all = prefs().getString(ScheduleReceiver.KEY_REMINDERS, "");
        if (all.isEmpty()) {
            text.setText("No reminders set");
            return;
        }
        StringBuilder sb = new StringBuilder();
        java.text.SimpleDateFormat fmt = new java.text.SimpleDateFormat(
                "EEE HH:mm", java.util.Locale.US);
        for (String line : all.split("\n")) {
            int bar = line.indexOf('|');
            if (bar <= 0) continue;
            try {
                long when = Long.parseLong(line.substring(0, bar));
                if (sb.length() > 0) sb.append('\n');
                sb.append("Call ").append(line.substring(bar + 1))
                        .append(" - ").append(fmt.format(new java.util.Date(when)));
            } catch (NumberFormatException ignored) {
            }
        }
        text.setText(sb.length() == 0 ? "No reminders set" : sb.toString());
    }

    private void refreshSchedStatus() {
        TextView text = findViewById(R.id.sched_status_text);
        if (text == null) return;
        if (!prefs().getBoolean(ScheduleReceiver.KEY_SCHED_ENABLED, false)) {
            text.setText("Scheduled auto-call is off");
            return;
        }
        long next = prefs().getLong(ScheduleReceiver.KEY_SCHED_NEXT_MS, 0L);
        String[] repeats = {"Once", "Daily", "Weekly"};
        int repeat = prefs().getInt(ScheduleReceiver.KEY_SCHED_REPEAT, 0);
        text.setText("Next scheduled call: " + (next > 0L
                ? new java.text.SimpleDateFormat("EEE HH:mm", java.util.Locale.US)
                        .format(new java.util.Date(next))
                : "?") + " (" + repeats[Math.min(repeat, 2)] + ")");
    }

    // Items 1, 4, 5.
    private void wireRemindersAndSchedule() {
        EditText nameField = findViewById(R.id.reminder_name_field);
        EditText timeField = findViewById(R.id.reminder_time_field);
        Button addReminder = findViewById(R.id.add_reminder_button);
        if (addReminder != null) addReminder.setOnClickListener(v -> {
            playClick();
            int[] hm = parseTimeField(timeField);
            String name = nameField == null ? ""
                    : nameField.getText().toString().trim();
            if (hm == null || name.isEmpty()) {
                Toast.makeText(this, "Enter a name and a time like 09:00",
                        Toast.LENGTH_LONG).show();
                return;
            }
            requestNotificationPermission();
            ScheduleReceiver.addReminder(this,
                    ScheduleReceiver.nextTimeOfDay(hm[0], hm[1]), name);
            refreshRemindersText();
            Toast.makeText(this, "Reminder set: call " + name,
                    Toast.LENGTH_SHORT).show();
        });
        Button clearReminders = findViewById(R.id.clear_reminders_button);
        if (clearReminders != null) clearReminders.setOnClickListener(v -> {
            playClick();
            ScheduleReceiver.clearReminders(this);
            refreshRemindersText();
        });
        refreshRemindersText();

        CheckBox schedBox = findViewById(R.id.sched_enabled_box);
        EditText schedTime = findViewById(R.id.sched_time_field);
        Button repeatButton = findViewById(R.id.sched_repeat_button);
        String[] repeats = {"Once", "Daily", "Weekly"};
        if (schedTime != null) {
            schedTime.setText(String.format(java.util.Locale.US, "%02d:%02d",
                    prefs().getInt(ScheduleReceiver.KEY_SCHED_HOUR, 9),
                    prefs().getInt(ScheduleReceiver.KEY_SCHED_MINUTE, 0)));
        }
        if (repeatButton != null) {
            repeatButton.setText("Repeat: "
                    + repeats[prefs().getInt(ScheduleReceiver.KEY_SCHED_REPEAT, 0)]);
            repeatButton.setOnClickListener(v -> {
                playClick();
                int next = (prefs().getInt(ScheduleReceiver.KEY_SCHED_REPEAT, 0) + 1) % 3;
                prefs().edit().putInt(ScheduleReceiver.KEY_SCHED_REPEAT, next).apply();
                repeatButton.setText("Repeat: " + repeats[next]);
                if (prefs().getBoolean(ScheduleReceiver.KEY_SCHED_ENABLED, false)) {
                    ScheduleReceiver.armScheduled(this);
                }
                refreshSchedStatus();
            });
        }
        if (schedBox != null) {
            // Item 4: opt-in, off by default.
            schedBox.setChecked(
                    prefs().getBoolean(ScheduleReceiver.KEY_SCHED_ENABLED, false));
            schedBox.setOnCheckedChangeListener((buttonView, isChecked) -> {
                if (isChecked) {
                    int[] hm = parseTimeField(schedTime);
                    if (hm == null) {
                        schedBox.setChecked(false);
                        Toast.makeText(this, "Enter a time like 09:00 first",
                                Toast.LENGTH_LONG).show();
                        return;
                    }
                    prefs().edit()
                            .putInt(ScheduleReceiver.KEY_SCHED_HOUR, hm[0])
                            .putInt(ScheduleReceiver.KEY_SCHED_MINUTE, hm[1])
                            .putBoolean(ScheduleReceiver.KEY_SCHED_ENABLED, true)
                            .apply();
                    // Item 5: exact disclaimer as a toast on enable
                    // (it also stands in the section as text).
                    Toast.makeText(this,
                            "Warning: scheduled calls use Muse tokens even if you're not there.",
                            Toast.LENGTH_LONG).show();
                    requestNotificationPermission();
                } else {
                    prefs().edit()
                            .putBoolean(ScheduleReceiver.KEY_SCHED_ENABLED, false)
                            .apply();
                }
                ScheduleReceiver.armScheduled(this);
                refreshSchedStatus();
            });
        }
        refreshSchedStatus();
    }

    // Item 6: unlimited notes, newest first, search + share.
    private void showNotes(String filter) {
        TextView text = findViewById(R.id.notes_text);
        if (text == null) return;
        String all = prefs().getString(KEY_NOTES, "");
        if (all.isEmpty()) {
            text.setText("No notes yet");
            return;
        }
        if (filter == null || filter.trim().isEmpty()) {
            text.setText(all);
            return;
        }
        String needle = filter.trim().toLowerCase(java.util.Locale.US);
        StringBuilder sb = new StringBuilder();
        for (String block : all.split("\n\n")) {
            if (block.toLowerCase(java.util.Locale.US).contains(needle)) {
                if (sb.length() > 0) sb.append("\n\n");
                sb.append(block);
            }
        }
        text.setText(sb.length() == 0 ? "No notes match" : sb.toString());
    }

    private void wireNotes() {
        EditText noteField = findViewById(R.id.note_field);
        EditText searchField = findViewById(R.id.note_search_field);
        Button addNote = findViewById(R.id.add_note_button);
        if (addNote != null) addNote.setOnClickListener(v -> {
            playClick();
            String note = noteField == null ? ""
                    : noteField.getText().toString().trim();
            if (note.isEmpty()) return;
            String stamp = new java.text.SimpleDateFormat(
                    "yyyy-MM-dd HH:mm", java.util.Locale.US)
                    .format(new java.util.Date());
            String all = prefs().getString(KEY_NOTES, "");
            prefs().edit().putString(KEY_NOTES,
                    stamp + " - " + note + (all.isEmpty() ? "" : "\n\n" + all))
                    .apply();
            noteField.setText("");
            showNotes(null);
        });
        Button search = findViewById(R.id.search_notes_button);
        if (search != null) search.setOnClickListener(v -> {
            playClick();
            showNotes(searchField == null ? "" : searchField.getText().toString());
        });
        Button export = findViewById(R.id.export_notes_button);
        if (export != null) export.setOnClickListener(v -> {
            playClick();
            String all = prefs().getString(KEY_NOTES, "");
            if (all.isEmpty()) {
                Toast.makeText(this, "No notes to export", Toast.LENGTH_SHORT).show();
                return;
            }
            Intent send = new Intent(Intent.ACTION_SEND)
                    .setType("text/plain")
                    .putExtra(Intent.EXTRA_SUBJECT, "Auto Call notes")
                    .putExtra(Intent.EXTRA_TEXT, all);
            startActivity(Intent.createChooser(send, "Export notes"));
        });
        showNotes(null);
    }

}
