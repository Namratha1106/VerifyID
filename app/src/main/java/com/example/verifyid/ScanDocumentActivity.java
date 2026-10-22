package com.example.verifyid;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;

public class ScanDocumentActivity extends AppCompatActivity {

    private String docName = "Document";
    private ImageView ivPreviewImage;
    private TextView tvDocTitle;
    private ActivityResultLauncher<String> galleryLauncher;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_scan_document);

        if (getIntent().hasExtra("DOCUMENT_NAME")) {
            docName = getIntent().getStringExtra("DOCUMENT_NAME");
        }

        tvDocTitle = findViewById(R.id.tvDocTitle);
        if (tvDocTitle != null) {
            tvDocTitle.setText("Scan " + docName);
        }

        ivPreviewImage = findViewById(R.id.ivPreviewImage);

        ImageView ivBack = findViewById(R.id.ivBack);
        if (ivBack != null) {
            ivBack.setOnClickListener(v -> finish());
        }

        View btnFlash = findViewById(R.id.btnFlash);
        if (btnFlash != null) {
            btnFlash.setOnClickListener(v -> 
                Toast.makeText(this, "Flashlight toggled", Toast.LENGTH_SHORT).show()
            );
        }

        View btnCapture = findViewById(R.id.btnCapture);
        if (btnCapture != null) {
            btnCapture.setOnClickListener(v -> {
                Toast.makeText(this, "Document Captured!", Toast.LENGTH_SHORT).show();
                proceedToOcr(null);
            });
        }

        // Initialize Android Gallery Image Picker
        galleryLauncher = registerForActivityResult(
                new ActivityResultContracts.GetContent(),
                uri -> {
                    if (uri != null) {
                        Toast.makeText(this, "Document Loaded from Storage!", Toast.LENGTH_SHORT).show();
                        if (ivPreviewImage != null) {
                            ivPreviewImage.setImageURI(uri);
                        }
                        proceedToOcr(uri.toString());
                    }
                }
        );

        View btnUploadGallery = findViewById(R.id.btnUploadGallery);
        if (btnUploadGallery != null) {
            btnUploadGallery.setOnClickListener(v -> galleryLauncher.launch("image/*"));
        }
    }

    private void proceedToOcr(String imageUri) {
        Intent intent = new Intent(ScanDocumentActivity.this, OcrAnalysisActivity.class);
        intent.putExtra("DOCUMENT_NAME", docName);
        if (imageUri != null) {
            intent.putExtra("IMAGE_URI", imageUri);
        }
        startActivity(intent);
    }
}
