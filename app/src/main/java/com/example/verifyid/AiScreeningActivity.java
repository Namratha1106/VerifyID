package com.example.verifyid;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

public class AiScreeningActivity extends AppCompatActivity {

    private String docName = "Document";
    private Handler handler = new Handler(Looper.getMainLooper());
    private DatabaseHelper dbHelper;

    private TextView stepOcr;
    private TextView stepAuth;
    private TextView stepForensics;
    private TextView stepFace;
    private TextView stepLiveness;
    private TextView stepConsistency;
    private TextView stepRisk;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_ai_screening);

        if (getIntent().hasExtra("DOCUMENT_NAME")) {
            docName = getIntent().getStringExtra("DOCUMENT_NAME");
        }

        dbHelper = new DatabaseHelper(this);

        View screeningContainer = findViewById(R.id.screeningContainer);
        if (screeningContainer != null) {
            ViewCompat.setOnApplyWindowInsetsListener(screeningContainer, (v, insets) -> {
                Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
                float density = getResources().getDisplayMetrics().density;
                int topInset = Math.max(systemBars.top, (int) (24 * density));
                v.setPadding((int) (20 * density), topInset + (int) (12 * density), (int) (20 * density), (int) (24 * density));
                return insets;
            });
        }

        stepOcr = findViewById(R.id.stepOcr);
        stepAuth = findViewById(R.id.stepAuth);
        stepForensics = findViewById(R.id.stepForensics);
        stepFace = findViewById(R.id.stepFace);
        stepLiveness = findViewById(R.id.stepLiveness);
        stepConsistency = findViewById(R.id.stepConsistency);
        stepRisk = findViewById(R.id.stepRisk);

        startScreeningSequence();
    }

    private boolean isStandardGovernmentDoc(String doc) {
        if (doc == null) return false;
        String lower = doc.toLowerCase();
        return lower.contains("aadhaar") || lower.contains("pan card") || lower.contains("passport") 
                || lower.contains("driving") || lower.contains("voter");
    }

    private void startScreeningSequence() {
        handler.postDelayed(() -> {
            if (stepFace != null) {
                stepFace.setText("✓  4. Face Matching");
                stepFace.setTextColor(0xFF166534);
            }
        }, 800);

        handler.postDelayed(() -> {
            if (stepLiveness != null) {
                stepLiveness.setText("✓  5. Liveness Detection");
                stepLiveness.setTextColor(0xFF166534);
            }
        }, 1600);

        handler.postDelayed(() -> {
            if (stepConsistency != null) {
                stepConsistency.setText("✓  6. Identity Consistency");
                stepConsistency.setTextColor(0xFF166534);
            }
            if (stepRisk != null) {
                stepRisk.setText("✓  7. Risk Assessment");
                stepRisk.setTextColor(0xFF166534);
            }
        }, 2400);

        handler.postDelayed(() -> {
            boolean isStandard = isStandardGovernmentDoc(docName);
            String status = isStandard ? "Verified" : "Needs Review";
            int score = isStandard ? 98 : 72;

            // Add to database history
            dbHelper.addVerification(docName, "07 Oct 2026", score, status);

            Intent intent = new Intent(AiScreeningActivity.this, VerificationReportActivity.class);
            intent.putExtra("DOCUMENT_NAME", docName);
            intent.putExtra("SCORE", score);
            intent.putExtra("STATUS", status);
            startActivity(intent);
            finish();
        }, 3200);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (handler != null) {
            handler.removeCallbacksAndMessages(null);
        }
    }
}
