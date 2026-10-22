package com.example.verifyid;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

public class LivenessCheckActivity extends AppCompatActivity {

    private String docName = "Document";
    private int currentStep = 0; // 0: Look straight, 1: Turn left, 2: Turn right

    private TextView tvStepCounter;
    private TextView tvLivenessInstruction;
    private TextView statusStep1;
    private TextView statusStep2;
    private TextView statusStep3;
    private Button btnConfirmMovement;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_liveness_check);

        if (getIntent().hasExtra("DOCUMENT_NAME")) {
            docName = getIntent().getStringExtra("DOCUMENT_NAME");
        }

        View livenessContainer = findViewById(R.id.livenessContainer);
        if (livenessContainer != null) {
            ViewCompat.setOnApplyWindowInsetsListener(livenessContainer, (v, insets) -> {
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

        tvStepCounter = findViewById(R.id.tvStepCounter);
        tvLivenessInstruction = findViewById(R.id.tvLivenessInstruction);
        statusStep1 = findViewById(R.id.statusStep1);
        statusStep2 = findViewById(R.id.statusStep2);
        statusStep3 = findViewById(R.id.statusStep3);
        btnConfirmMovement = findViewById(R.id.btnConfirmMovement);

        if (btnConfirmMovement != null) {
            btnConfirmMovement.setOnClickListener(v -> advanceStep());
        }
    }

    private void advanceStep() {
        if (currentStep == 0) {
            currentStep = 1;
            if (tvStepCounter != null) tvStepCounter.setText("Step 2 / 3");
            if (tvLivenessInstruction != null) tvLivenessInstruction.setText("Turn your head left");
            if (statusStep1 != null) {
                statusStep1.setText("✓ Completed");
                statusStep1.setTextColor(0xFF166534);
            }
            if (statusStep2 != null) {
                statusStep2.setText("In Progress");
                statusStep2.setTextColor(0xFF2563EB);
            }
        } else if (currentStep == 1) {
            currentStep = 2;
            if (tvStepCounter != null) tvStepCounter.setText("Step 3 / 3");
            if (tvLivenessInstruction != null) tvLivenessInstruction.setText("Turn your head right");
            if (statusStep2 != null) {
                statusStep2.setText("✓ Completed");
                statusStep2.setTextColor(0xFF166534);
            }
            if (statusStep3 != null) {
                statusStep3.setText("In Progress");
                statusStep3.setTextColor(0xFF2563EB);
            }
            if (btnConfirmMovement != null) {
                btnConfirmMovement.setText("Complete Liveness Check  →");
            }
        } else {
            if (statusStep3 != null) {
                statusStep3.setText("✓ Completed");
                statusStep3.setTextColor(0xFF166534);
            }
            Intent intent = new Intent(LivenessCheckActivity.this, AiScreeningActivity.class);
            intent.putExtra("DOCUMENT_NAME", docName);
            startActivity(intent);
            finish();
        }
    }
}
