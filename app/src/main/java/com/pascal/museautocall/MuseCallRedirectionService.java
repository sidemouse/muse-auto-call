package com.pascal.museautocall;

import android.content.Intent;
import android.net.Uri;
import android.telecom.CallRedirectionService;
import android.telecom.PhoneAccountHandle;
import android.telephony.PhoneNumberUtils;
import android.util.Log;

// v1.19: intercepts the dummy "call Leiliana" (555-0199) while
// Google Maps is navigating. The Assistant's driving layer blocks
// "open app" intents during navigation but allows "call contact",
// so this is the hands-free path in: cancel the cellular call
// before it dials, stamp the 12-second voice gate directly, and
// launch Muse over Maps. Auto Call then taps Call as usual.
// All real outgoing calls pass through untouched.
public class MuseCallRedirectionService extends CallRedirectionService {

    private static final String TAG = "MuseCallRedirection";
    private static final String TARGET_TRIGGER_DIGITS = "5550199";
    private static final String MUSE_PACKAGE = "com.facebook.aura";

    @Override
    public void onPlaceCall(
            Uri handle,
            PhoneAccountHandle initialPhoneAccount,
            boolean allowInteractiveResponse) {

        // v1.1992 item 1 (safety consent screen): no consent, no
        // interception - the call goes through unmodified. (The
        // handoff's bare stopSelf/return would leave the outgoing
        // call unanswered by the service; letting it through is the
        // safe no-intercept behavior.)
        if (!ConsentManager.hasAcceptedConsent(this)) {
            Log.i(TAG, "No safety consent - call proceeds unmodified");
            placeCallUnmodified();
            return;
        }

        if (handle == null || !"tel".equalsIgnoreCase(handle.getScheme())) {
            placeCallUnmodified();
            return;
        }

        String rawNumber = handle.getSchemeSpecificPart();
        String normalizedDigits = PhoneNumberUtils.extractNetworkPortion(rawNumber);

        // Matches 555-0199, 1-555-0199, +15550199, or 804-555-0199
        if (normalizedDigits != null && normalizedDigits.endsWith(TARGET_TRIGGER_DIGITS)) {
            Log.i(TAG, "Dummy trigger matched (" + rawNumber + "). Canceling call and launching Muse.");

            // 1. Cancel the outgoing cellular call immediately
            cancelCall();

            // 2. Stamp the 12-second voice gate directly inside MuseCallService
            MuseCallService.stampVoiceTriggerNow();

            // 3. Bring Muse (com.facebook.aura) to foreground over Google Maps
            Intent launchIntent = getPackageManager().getLaunchIntentForPackage(MUSE_PACKAGE);
            if (launchIntent != null) {
                launchIntent.addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_ACTIVITY_CLEAR_TOP
                        | Intent.FLAG_ACTIVITY_SINGLE_TOP
                );
                startActivity(launchIntent);
            } else {
                Log.e(TAG, "Launch intent null for package: " + MUSE_PACKAGE);
            }
        } else {
            // Allow all normal outgoing calls to proceed unmodified
            placeCallUnmodified();
        }
    }
}
