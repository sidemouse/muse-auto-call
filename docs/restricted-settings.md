# Allow restricted settings for the accessibility service

Android blocks sideloaded apps from turning on accessibility services until
you allow restricted settings. The order matters — trigger the pop-up FIRST.

1. Settings > Accessibility. Find Auto Call for Muse, tap it, tap OK on the
   "Restricted setting" pop-up.
2. Settings > Apps > See all apps, select Auto Call for Muse. Don't use the
   home-screen long-press shortcut to reach App Info — Android often hides
   the three-dot menu unless opened through the main Settings menu.
3. Tap the three-dot menu (top-right) on the App Info screen. Select
   "Allow restricted settings" and confirm with PIN, pattern, or
   fingerprint.
4. Return to Settings > Accessibility, select the app, toggle it on.

## If the three-dot menu is missing

- Check the install source: App Info, scroll to the bottom, App details.
  Installs via ADB or certain package installers handle restrictions
  differently than standard APK installs.
- Force stop and reboot: on the app's App Info page tap "Force stop",
  restart the phone, and try the Accessibility toggle again.

Note: Android switches the accessibility service off and re-locks restricted
settings after every app update — repeat these steps after updating.
