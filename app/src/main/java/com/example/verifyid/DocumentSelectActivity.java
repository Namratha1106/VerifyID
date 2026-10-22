package com.example.verifyid;

import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

public class DocumentSelectActivity extends AppCompatActivity {

    private LinearLayout layoutCustomDoc;
    private EditText etCustomDocName;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_document_select);

        View selectContainer = findViewById(R.id.selectContainer);
        if (selectContainer != null) {
            ViewCompat.setOnApplyWindowInsetsListener(selectContainer, (v, insets) -> {
                Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
                float density = getResources().getDisplayMetrics().density;
                int topInset = Math.max(systemBars.top, (int) (24 * density));
                v.setPadding((int) (20 * density), topInset + (int) (12 * density), (int) (20 * density), (int) (24 * density));
                return insets;
            });
        }

        ImageView ivBack = findViewById(R.id.ivBack);
        if (ivBack != null) {
            ivBack.setOnClickListener(v -> finish());
        }

        View optAadhaar = findViewById(R.id.optAadhaar);
        View optPan = findViewById(R.id.optPan);
        View optPassport = findViewById(R.id.optPassport);
        View optDrivingLicense = findViewById(R.id.optDrivingLicense);
        View optOthers = findViewById(R.id.optOthers);

        layoutCustomDoc = findViewById(R.id.layoutCustomDoc);
        etCustomDocName = findViewById(R.id.etCustomDocName);
        Button btnContinueCustomDoc = findViewById(R.id.btnContinueCustomDoc);

        if (optAadhaar != null) {
            optAadhaar.setOnClickListener(v -> {
                hideCustomDocInput();
                startScanFlow("Aadhaar Card");
            });
        }
        if (optPan != null) {
            optPan.setOnClickListener(v -> {
                hideCustomDocInput();
                startScanFlow("PAN Card");
            });
        }
        if (optPassport != null) {
            optPassport.setOnClickListener(v -> {
                hideCustomDocInput();
                startScanFlow("Passport");
            });
        }
        if (optDrivingLicense != null) {
            optDrivingLicense.setOnClickListener(v -> {
                hideCustomDocInput();
                startScanFlow("Driving License");
            });
        }

        // Handle "Others" Option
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

    private void hideCustomDocInput() {
        if (layoutCustomDoc != null) {
            layoutCustomDoc.setVisibility(View.GONE);
        }
    }

    private void validateAndStartCustomDoc() {
        if (etCustomDocName == null) return;
        String customName = etCustomDocName.getText().toString().trim();
        if (TextUtils.isEmpty(customName)) {
            etCustomDocName.setError("Please enter the document name");
            etCustomDocName.requestFocus();
            return;
        }

        startScanFlow(customName);
    }

    private void startScanFlow(String docName) {
        Intent intent = new Intent(DocumentSelectActivity.this, ScanDocumentActivity.class);
        intent.putExtra("DOCUMENT_NAME", docName);
        startActivity(intent);
    }
}
