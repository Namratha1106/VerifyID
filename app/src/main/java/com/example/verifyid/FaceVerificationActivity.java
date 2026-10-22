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

public class FaceVerificationActivity extends AppCompatActivity {

    private String docName = "Document";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_face_verification);

        if (getIntent().hasExtra("DOCUMENT_NAME")) {
            docName = getIntent().getStringExtra("DOCUMENT_NAME");
        }

        View faceContainer = findViewById(R.id.faceContainer);
        if (faceContainer != null) {
            ViewCompat.setOnApplyWindowInsetsListener(faceContainer, (v, insets) -> {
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

        Button btnStartLiveness = findViewById(R.id.btnStartLiveness);
        if (btnStartLiveness != null) {
            btnStartLiveness.setOnClickListener(v -> {
                Intent intent = new Intent(FaceVerificationActivity.this, LivenessCheckActivity.class);
                intent.putExtra("DOCUMENT_NAME", docName);
                startActivity(intent);
            });
        }
    }
}
