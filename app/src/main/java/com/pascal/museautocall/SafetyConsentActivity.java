package com.pascal.museautocall;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;

// v1.1992 item 1 (safety consent screen): the clickwrap gate -
// the user must tick the checkbox and tap "I Agree & Continue"
// before MainActivity or either service will run. Plain
// android.app.Activity, not AppCompatActivity: this project has no
// androidx dependency at all (dependencies {} in build.gradle), so
// the handoff's AppCompat import was adapted, not the build.
public class SafetyConsentActivity extends Activity {

    public static final String EXTRA_VIEW_ONLY = "extra_view_only";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        // Same night-mode pick as MainActivity, before the layout
        // inflates, so the terms screen matches the saved mode.
        if (getSharedPreferences(MuseCallService.PREFS, Context.MODE_PRIVATE)
                .getBoolean(MuseCallService.KEY_NIGHT_MODE, false)) {
            setTheme(android.R.style.Theme_Material);
        }
        super.onCreate(savedInstanceState);

        boolean viewOnly = getIntent().getBooleanExtra(EXTRA_VIEW_ONLY, false);

        if (!viewOnly && ConsentManager.hasAcceptedConsent(this)) {
            proceedToMain();
            return;
        }

        setContentView(R.layout.activity_safety_consent);

        CheckBox checkboxAcknowledge = findViewById(R.id.checkbox_acknowledge);
        Button btnAccept = findViewById(R.id.btn_accept_terms);
        Button btnDecline = findViewById(R.id.btn_decline_terms);

        if (viewOnly) {
            checkboxAcknowledge.setVisibility(View.GONE);
            btnDecline.setVisibility(View.GONE);
            btnAccept.setEnabled(true);
            btnAccept.setText("Close");
            btnAccept.setOnClickListener(v -> finish());
            return;
        }

        btnAccept.setEnabled(false);

        checkboxAcknowledge.setOnCheckedChangeListener((buttonView, isChecked) -> {
            btnAccept.setEnabled(isChecked);
        });

        btnAccept.setOnClickListener(v -> {
            ConsentManager.setConsentAccepted(this, true);
            proceedToMain();
        });

        btnDecline.setOnClickListener(v -> {
            ConsentManager.setConsentAccepted(this, false);
            finishAffinity();
        });
    }

    private void proceedToMain() {
        Intent intent = new Intent(this, MainActivity.class);
        startActivity(intent);
        finish();
    }
}
