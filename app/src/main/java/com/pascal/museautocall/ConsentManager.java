package com.pascal.museautocall;

import android.content.Context;
import android.content.SharedPreferences;

// v1.1992 item 1 (safety consent screen): stores whether the user
// has accepted the clickwrap terms, plus when, so MainActivity and
// both services can verify consent before doing anything.
public class ConsentManager {
    private static final String PREFS_NAME = "muse_autocall_legal_prefs";
    private static final String KEY_CONSENT_ACCEPTED = "safety_consent_accepted_v1";
    private static final String KEY_CONSENT_TIMESTAMP = "safety_consent_timestamp_v1";

    public static boolean hasAcceptedConsent(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        return prefs.getBoolean(KEY_CONSENT_ACCEPTED, false);
    }

    public static void setConsentAccepted(Context context, boolean accepted) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        prefs.edit()
                .putBoolean(KEY_CONSENT_ACCEPTED, accepted)
                .putLong(KEY_CONSENT_TIMESTAMP, accepted ? System.currentTimeMillis() : 0L)
                .apply();
    }
}
