package com.example.verifyid;

import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import java.util.Locale;
import java.util.UUID;

public class DocumentSelectActivity extends AppCompatActivity {

    private static final int MAX_CUSTOM_DOC_NAME_LEN = 80;

    private SessionManager sessionManager;
    private LinearLayout layoutCustomDoc;
    private EditText etCustomDocName;
    private boolean isLaunching = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        sessionManager = new SessionManager(this);
        if (!ensureAuthenticated()) {
            return;
        }

        setContentView(R.layout.activity_document_select);

        View selectContainer = findViewById(R.id.selectContainer);
        if (selectContainer != null) {
            ViewCompat.setOnApplyWindowInsetsListener(selectContainer, (v, insets) -> {
                Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
                float density = getResources().getDisplayMetrics().density;
                int horizontal = (int) (20 * density);
                int topInset = Math.max(systemBars.top, (int) (24 * density));
                int bottomInset = Math.max(systemBars.bottom, (int) (24 * density));
                v.setPadding(horizontal, topInset + (int) (12 * density), horizontal, bottomInset);
                return insets;
            });
        }

        ImageView ivBack = findViewById(R.id.ivBack);
        if (ivBack != null) {
            ivBack.setOnClickListener(v -> finish());
        }

        EditText etSearchDoc = findViewById(R.id.etSearchDoc);
        if (etSearchDoc != null) {
            etSearchDoc.addTextChangedListener(new TextWatcher() {
                @Override
                public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

                @Override
                public void onTextChanged(CharSequence s, int start, int before, int count) {
                    filterDocuments(s != null ? s.toString() : "");
                }

                @Override
                public void afterTextChanged(Editable s) {}
            });
        }

        setupDocClick(R.id.optAadhaar, "Aadhaar Card");
        setupDocClick(R.id.optPan, "PAN Card");
        setupDocClick(R.id.optPassport, "Passport");
        setupDocClick(R.id.optDrivingLicense, "Driving Licence");
        setupDocClick(R.id.optVoterId, "Voter ID");
        setupDocClick(R.id.optSchoolMarksheet, "School Marksheet");
        setupDocClick(R.id.optStudentId, "Student ID");
        setupDocClick(R.id.optDegreeCert, "Degree Certificate");
        setupDocClick(R.id.optEmployeeId, "Employee ID");
        setupDocClick(R.id.optExperienceCert, "Experience Certificate");
        setupDocClick(R.id.optRationCard, "Ration Card");

        layoutCustomDoc = findViewById(R.id.layoutCustomDoc);
        etCustomDocName = findViewById(R.id.etCustomDocName);
        Button btnContinueCustomDoc = findViewById(R.id.btnContinueCustomDoc);

        View optOthers = findViewById(R.id.optOthers);
        if (optOthers != null) {
            optOthers.setOnClickListener(v -> {
                if (layoutCustomDoc != null) {
                    if (layoutCustomDoc.getVisibility() == View.VISIBLE) {
                        layoutCustomDoc.setVisibility(View.GONE);
                    } else {
                        layoutCustomDoc.setVisibility(View.VISIBLE);
                        if (etCustomDocName != null) {
                            etCustomDocName.requestFocus();
                        }
                    }
                }
            });
        }

        if (btnContinueCustomDoc != null) {
            btnContinueCustomDoc.setOnClickListener(v -> validateAndStartCustomDoc());
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!ensureAuthenticated()) {
            return;
        }
        isLaunching = false;
    }

    private boolean ensureAuthenticated() {
        if (sessionManager == null || !sessionManager.isLoggedIn() || sessionManager.getUserId() <= 0) {
            Intent intent = new Intent(DocumentSelectActivity.this, AuthActivity.class);
            intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(intent);
            finish();
            return false;
        }
        return true;
    }

    private void setupDocClick(int viewId, String docName) {
        View view = findViewById(viewId);
        if (view != null) {
            view.setOnClickListener(v -> {
                hideCustomDocInput();
                startScanFlow(docName);
            });
        }
    }

    private void filterDocuments(String rawQuery) {
        String query = rawQuery != null ? rawQuery.trim().toLowerCase(Locale.ROOT) : "";

        int[] docIds = {
                R.id.optAadhaar, R.id.optPan, R.id.optPassport, R.id.optDrivingLicense, R.id.optVoterId,
                R.id.optSchoolMarksheet, R.id.optStudentId, R.id.optDegreeCert,
                R.id.optEmployeeId, R.id.optExperienceCert, R.id.optRationCard, R.id.optOthers
        };

        for (int id : docIds) {
            View view = findViewById(id);
            if (view == null) continue;

            String keywords = getKeywordsForDocId(id);
            boolean visible = TextUtils.isEmpty(query) || keywords.contains(query);
            view.setVisibility(visible ? View.VISIBLE : View.GONE);

            if (id == R.id.optOthers && !visible) {
                hideCustomDocInput();
            }
        }
    }

    private String getKeywordsForDocId(int id) {
        if (id == R.id.optAadhaar) return "aadhaar card unique identity";
        if (id == R.id.optPan) return "pan card permanent account number tax";
        if (id == R.id.optPassport) return "passport international travel mrz";
        if (id == R.id.optDrivingLicense) return "driving licence license dl";
        if (id == R.id.optVoterId) return "voter id epic election";
        if (id == R.id.optSchoolMarksheet) return "school college marksheet academic grades marks";
        if (id == R.id.optStudentId) return "student id identity";
        if (id == R.id.optDegreeCert) return "degree certificate graduation diploma";
        if (id == R.id.optEmployeeId) return "employee id staff badge";
        if (id == R.id.optExperienceCert) return "experience employment certificate tenure letter";
        if (id == R.id.optRationCard) return "ration card food security";
        if (id == R.id.optOthers) return "other custom identity document";
        return "";
    }

    private void hideCustomDocInput() {
        if (layoutCustomDoc != null) {
            layoutCustomDoc.setVisibility(View.GONE);
        }
    }

    private void validateAndStartCustomDoc() {
        if (etCustomDocName == null) return;
        String raw = etCustomDocName.getText() != null ? etCustomDocName.getText().toString() : "";
        String customName = raw.replaceAll("[\\p{Cntrl}]+", " ").replaceAll("\\s+", " ").trim();

        if (TextUtils.isEmpty(customName)) {
            etCustomDocName.setError("Please enter the document name");
            etCustomDocName.requestFocus();
            return;
        }
        if (customName.length() > MAX_CUSTOM_DOC_NAME_LEN) {
            etCustomDocName.setError("Document name must be " + MAX_CUSTOM_DOC_NAME_LEN + " characters or fewer");
            etCustomDocName.requestFocus();
            return;
        }

        startScanFlow(customName);
    }

    private void startScanFlow(String docName) {
        if (isLaunching) {
            return;
        }
        isLaunching = true;
        String sessionId = "session_" + UUID.randomUUID();
        Intent intent = new Intent(DocumentSelectActivity.this, ScanDocumentActivity.class);
        intent.putExtra("DOCUMENT_NAME", docName);
        intent.putExtra("SESSION_ID", sessionId);
        startActivity(intent);
    }
}