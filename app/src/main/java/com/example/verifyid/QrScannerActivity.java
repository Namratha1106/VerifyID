package com.example.verifyid;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;

public class QrScannerActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_qr_scanner);

        ImageView ivBack = findViewById(R.id.ivBack);
        if (ivBack != null) {
            ivBack.setOnClickListener(v -> finish());
        }

        Button btnSimulateQrScan = findViewById(R.id.btnSimulateQrScan);
        if (btnSimulateQrScan != null) {
            btnSimulateQrScan.setOnClickListener(v -> {
                Toast.makeText(this, "QR Code Decoded Successfully!", Toast.LENGTH_SHORT).show();
                Intent intent = new Intent(QrScannerActivity.this, OcrAnalysisActivity.class);
                intent.putExtra("DOCUMENT_NAME", "Aadhaar QR Code");
                startActivity(intent);
                finish();
            });
        }
    }
}
