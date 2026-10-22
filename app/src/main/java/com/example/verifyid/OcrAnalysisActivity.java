package com.example.verifyid;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

public class OcrAnalysisActivity extends AppCompatActivity {

    private String docName = "Document";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_ocr_analysis);

        if (getIntent().hasExtra("DOCUMENT_NAME")) {
            docName = getIntent().getStringExtra("DOCUMENT_NAME");
        }

        View ocrContainer = findViewById(R.id.ocrContainer);
        if (ocrContainer != null) {
            ViewCompat.setOnApplyWindowInsetsListener(ocrContainer, (v, insets) -> {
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

        Button btnContinueToFace = findViewById(R.id.btnContinueToFace);
        if (btnContinueToFace != null) {
            btnContinueToFace.setOnClickListener(v -> {
                Intent intent = new Intent(OcrAnalysisActivity.this, FaceVerificationActivity.class);
                intent.putExtra("DOCUMENT_NAME", docName);
                startActivity(intent);
            });
        }
    }
}
