package com.example.verifyid;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

public class VerificationReportActivity extends AppCompatActivity {

    private String docName = "PAN Card";
    private int score = 98;
    private String status = "Verified";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_verification_report);

        if (getIntent().hasExtra("DOCUMENT_NAME")) {
            docName = getIntent().getStringExtra("DOCUMENT_NAME");
        }
        if (getIntent().hasExtra("SCORE")) {
            score = getIntent().getIntExtra("SCORE", 98);
        }
        if (getIntent().hasExtra("STATUS")) {
            status = getIntent().getStringExtra("STATUS");
        }

        View reportContainer = findViewById(R.id.reportContainer);
        if (reportContainer != null) {
            ViewCompat.setOnApplyWindowInsetsListener(reportContainer, (v, insets) -> {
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

        TextView tvReportDocType = findViewById(R.id.tvReportDocType);
        TextView tvReportPill = findViewById(R.id.tvReportPill);
        TextView tvScoreNumber = findViewById(R.id.tvScoreNumber);

        if (tvReportDocType != null) {
            tvReportDocType.setText(docName + " • ABCDE1234F");
        }

        if (tvScoreNumber != null) {
            tvScoreNumber.setText(String.valueOf(score));
        }

        if (tvReportPill != null) {
            if ("Verified".equalsIgnoreCase(status)) {
                tvReportPill.setText("🟢 Verified");
                tvReportPill.setBackgroundResource(R.drawable.bg_pill_green);
                tvReportPill.setTextColor(0xFF166534);
            } else if ("Needs Review".equalsIgnoreCase(status) || "Review Required".equalsIgnoreCase(status)) {
                tvReportPill.setText("🟡 Needs Review");
                tvReportPill.setBackgroundResource(R.drawable.bg_pill_yellow);
                tvReportPill.setTextColor(0xFF854D0E);
            } else {
                tvReportPill.setText("🔴 Rejected");
                tvReportPill.setBackgroundResource(R.drawable.bg_pill_yellow);
                tvReportPill.setTextColor(0xFF991B1B);
            }
        }

        Button btnDownloadReport = findViewById(R.id.btnDownloadReport);
        if (btnDownloadReport != null) {
            btnDownloadReport.setOnClickListener(v -> 
                Toast.makeText(this, "Verification Report Saved to Downloads!", Toast.LENGTH_LONG).show()
            );
        }

        Button btnDoneReport = findViewById(R.id.btnDoneReport);
        if (btnDoneReport != null) {
            btnDoneReport.setOnClickListener(v -> {
                Intent intent = new Intent(VerificationReportActivity.this, DashboardActivity.class);
                intent.setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                startActivity(intent);
                finish();
            });
        }
    }
}
