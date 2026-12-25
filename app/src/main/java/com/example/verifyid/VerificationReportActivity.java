package com.example.verifyid;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.pdf.PdfRenderer;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.text.TextUtils;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import java.io.File;
import java.io.InputStream;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class VerificationReportActivity extends AppCompatActivity {

    private static final String TAG = "VerificationReport";
    private static final int MAX_ANALYSIS_DIMENSION_PX = 2048;

    private SessionManager sessionManager;
    private DatabaseHelper dbHelper;
    private ExecutorService ioExecutor;

    private long activeUserId = -1L;
    private String docName = "Document";
    private String status = "Unable to Verify";
    private String imageUriStr = "";
    private long documentId = -1L;
    private String sessionId = "";
    private boolean livenessPassed = false;
    private boolean qrVerified = false;
    private boolean qrCryptoVerified = false;
    private String qrRawPayload = "";
    private boolean hasValidationExtra = false;
    private boolean isDocumentValid = false;
    private String validationStatus = "";
    private String validationReason = "";

    private TextView tvReportDocType, tvReportName, tvReportPill;
    private TextView tvScoreNumber, tvRiskClassificationLabel, tvScoreExplanation;
    private TextView tvForgeryStatusPill, tvForgeryFindings;
    private TextView tvAuthStatusPill, tvAuthSource, tvAuthEvidence;
    private TextView tvFaceStatusPill, tvFaceDetails;
    private TextView tvWorkflowModeTitle, tvWorkflowCount, tvWorkflowFindings;
    private TextView tvXaiContributions, tvXaiRecommendations;
    private Button btnDownloadReport, btnShareReport;

    private ReportSnapshot currentSnapshot;
    private Uri cachedPdfUri;
    private boolean isGeneratingPdf = false;

    private static class ReportSnapshot {
        String docName = "Document";
        String displayDocNumber = "Not Extracted";
        String displayHolderName = "Not Extracted";
        String status = "Unable to Verify";
        int trustScore = -1;
        int riskScore = -1;
        String riskClassificationDisplay = "Insufficient Evidence";
        String riskExplanation = "Insufficient data to compute trust score.";
        RiskScoringManager.RiskClassification classification =
                RiskScoringManager.RiskClassification.INSUFFICIENT_EVIDENCE;

        ForgeryAnalysisResult forgeryResult;
        AuthenticityVerificationResult authResult;
        FaceMatchingManager.FaceVerificationResult faceResult;
        CrossVerificationResult crossResult;
        XAIExplanationManager.XAIReport xaiReport;

        String forgeryFindingsText = "";
        String authSourceText = "";
        String authEvidenceText = "";
        String faceDetailsText = "";
        String workflowFindingsText = "";
        String xaiContributionsText = "";
        String xaiRecommendationsText = "";
        boolean livenessPassed = false;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        sessionManager = new SessionManager(this);
        if (!ensureAuthenticated()) {
            return;
        }

        Intent incoming = getIntent();
        int extraScore = -1;
        if (incoming != null) {
            String extraDocName = incoming.getStringExtra("DOCUMENT_NAME");
            if (!TextUtils.isEmpty(extraDocName)) docName = extraDocName;
            String extraStatus = incoming.getStringExtra("STATUS");
            if (!TextUtils.isEmpty(extraStatus)) status = extraStatus;
            String extraImageUri = incoming.getStringExtra("IMAGE_URI");
            if (extraImageUri != null) imageUriStr = extraImageUri;
            documentId = incoming.getLongExtra("DOCUMENT_ID", -1L);
            String extraSessionId = incoming.getStringExtra("SESSION_ID");
            if (extraSessionId != null) sessionId = extraSessionId;
            livenessPassed = incoming.getBooleanExtra("LIVENESS_PASSED", false);
            extraScore = incoming.getIntExtra("SCORE", -1);
            qrVerified = incoming.getBooleanExtra("QR_VERIFIED", false);
            qrCryptoVerified = incoming.getBooleanExtra("QR_CRYPTO_VERIFIED", false);
            String extraQrPayload = incoming.getStringExtra("QR_RAW_PAYLOAD");
            qrRawPayload = extraQrPayload != null ? extraQrPayload : "";
            hasValidationExtra = incoming.hasExtra("VALIDATION_STATUS") || incoming.hasExtra("IS_DOCUMENT_VALID");
            isDocumentValid = incoming.getBooleanExtra("IS_DOCUMENT_VALID", false);
            String extraValidationStatus = incoming.getStringExtra("VALIDATION_STATUS");
            validationStatus = extraValidationStatus != null ? extraValidationStatus : "";
            String extraValidationReason = incoming.getStringExtra("VALIDATION_REASON");
            validationReason = extraValidationReason != null ? extraValidationReason : "";
        }

        setContentView(R.layout.activity_verification_report);
        dbHelper = DatabaseHelper.getInstance(this);
        ioExecutor = Executors.newSingleThreadExecutor();

        View reportContainer = findViewById(R.id.reportContainer);
        if (reportContainer != null) {
            ViewCompat.setOnApplyWindowInsetsListener(reportContainer, (v, insets) -> {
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
        if (ivBack != null) ivBack.setOnClickListener(v -> finish());

        tvReportDocType = findViewById(R.id.tvReportDocType);
        tvReportName = findViewById(R.id.tvReportName);
        tvReportPill = findViewById(R.id.tvReportPill);
        tvScoreNumber = findViewById(R.id.tvScoreNumber);
        tvRiskClassificationLabel = findViewById(R.id.tvRiskClassificationLabel);
        tvScoreExplanation = findViewById(R.id.tvScoreExplanation);
        tvForgeryStatusPill = findViewById(R.id.tvForgeryStatusPill);
        tvForgeryFindings = findViewById(R.id.tvForgeryFindings);
        tvAuthStatusPill = findViewById(R.id.tvAuthStatusPill);
        tvAuthSource = findViewById(R.id.tvAuthSource);
        tvAuthEvidence = findViewById(R.id.tvAuthEvidence);
        tvFaceStatusPill = findViewById(R.id.tvFaceStatusPill);
        tvFaceDetails = findViewById(R.id.tvFaceDetails);
        tvWorkflowModeTitle = findViewById(R.id.tvWorkflowModeTitle);
        tvWorkflowCount = findViewById(R.id.tvWorkflowCount);
        tvWorkflowFindings = findViewById(R.id.tvWorkflowFindings);
        tvXaiContributions = findViewById(R.id.tvXaiContributions);
        tvXaiRecommendations = findViewById(R.id.tvXaiRecommendations);
        btnDownloadReport = findViewById(R.id.btnDownloadReport);
        btnShareReport = findViewById(R.id.btnShareReport);
        Button btnDoneReport = findViewById(R.id.btnDoneReport);

        setPdfButtonsEnabled(false);

        if (btnDownloadReport != null) btnDownloadReport.setOnClickListener(v -> exportPdfAsync(false));
        if (btnShareReport != null) btnShareReport.setOnClickListener(v -> exportPdfAsync(true));
        if (btnDoneReport != null) {
            btnDoneReport.setOnClickListener(v -> {
                Intent intent = new Intent(VerificationReportActivity.this, DashboardActivity.class);
                intent.setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                startActivity(intent);
                finish();
            });
        }

        boolean isDebuggable = (getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
        if (documentId <= 0 && TextUtils.isEmpty(sessionId)) {
            if (isDebuggable) {
                renderDebugSamplePreview(extraScore);
            } else {
                Toast.makeText(this, "No verification session found.", Toast.LENGTH_SHORT).show();
                finish();
            }
            return;
        }

        loadReportInBackground();
    }

    @Override
    protected void onResume() {
        super.onResume();
        ensureAuthenticated();
    }

    private boolean ensureAuthenticated() {
        if (sessionManager == null || !sessionManager.isLoggedIn() || sessionManager.getUserId() <= 0) {
            Intent intent = new Intent(VerificationReportActivity.this, AuthActivity.class);
            intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(intent);
            finish();
            return false;
        }
        activeUserId = sessionManager.getUserId();
        return true;
    }

    private void renderDebugSamplePreview(int sampleTrustScore) {
        ReportSnapshot sample = new ReportSnapshot();
        sample.docName = docName;
        sample.displayDocNumber = "Sample Preview";
        sample.displayHolderName = "Demo Mode";
        sample.status = status;
        sample.trustScore = sampleTrustScore >= 0 ? Math.min(100, sampleTrustScore) : -1;
        sample.riskScore = sample.trustScore >= 0 ? (100 - sample.trustScore) : -1;
        sample.riskClassificationDisplay = status;
        sample.riskExplanation = "Debug-only sample report preview. No document data was verified.";
        sample.classification = RiskScoringManager.RiskClassification.HIGH_RISK;
        sample.authSourceText = "Sample Preview (No registry lookup)";
        sample.forgeryFindingsText = "• Sample preview only — run a real scan for forensic findings.";
        sample.xaiRecommendationsText = "Recommendations:\n• Debug preview mode.";
        currentSnapshot = sample;
        bindSnapshot(sample);
    }

    private void loadReportInBackground() {
        final long currentUserId = activeUserId;

        ioExecutor.execute(() -> {
            try {
                if (documentId > 0) {
                    DatabaseHelper.DocumentRecordModel docModel = dbHelper.getDocumentById(documentId, currentUserId);
                    if (docModel == null) {
                        abortWithMessage("Document not found for your account.");
                        return;
                    }
                    if (!TextUtils.isEmpty(docModel.documentType)) docName = docModel.documentType;
                    if (!TextUtils.isEmpty(docModel.fileReference)) imageUriStr = docModel.fileReference;
                } else if (!VerificationSessionManager.isPlaceholderSessionId(sessionId)) {
                    List<DatabaseHelper.DocumentRecordModel> sessionDocs = dbHelper.getDocumentsForSession(sessionId);
                    if (sessionDocs != null) {
                        for (DatabaseHelper.DocumentRecordModel candidate : sessionDocs) {
                            if (candidate != null && dbHelper.getDocumentById(candidate.documentId, currentUserId) != null) {
                                documentId = candidate.documentId;
                                if (!TextUtils.isEmpty(candidate.documentType)) docName = candidate.documentType;
                                if (!TextUtils.isEmpty(candidate.fileReference)) imageUriStr = candidate.fileReference;
                                break;
                            }
                        }
                    }
                }

                VerificationSessionManager.SessionData sessionData =
                        !VerificationSessionManager.isPlaceholderSessionId(sessionId)
                                ? VerificationSessionManager.getSession(sessionId, currentUserId)
                                : null;

                if (sessionData != null && sessionData.documentId > 0 && documentId > 0
                        && sessionData.documentId != documentId) {
                    sessionData = null;
                }

                DatabaseHelper.OcrRecordModel ocrRecord = (sessionData != null && sessionData.ocrRecord != null)
                        ? sessionData.ocrRecord
                        : (documentId > 0 ? dbHelper.getOcrResultForDocument(documentId, currentUserId) : null);

                String extractedName = (ocrRecord != null && ocrRecord.extractedName != null) ? ocrRecord.extractedName : "";
                String extractedDob = (ocrRecord != null && ocrRecord.extractedDob != null) ? ocrRecord.extractedDob : "";
                String extractedDocNumber = (ocrRecord != null && ocrRecord.extractedDocNumber != null) ? ocrRecord.extractedDocNumber : "";
                String rawText = (ocrRecord != null && ocrRecord.rawText != null) ? ocrRecord.rawText : "";
                boolean hasOcrData = ocrRecord != null
                        && !TextUtils.isEmpty(rawText)
                        && (isUsableField(extractedName) || isUsableField(extractedDocNumber));

                String effectiveQrPayload = (sessionData != null && !TextUtils.isEmpty(sessionData.qrRawPayload))
                        ? sessionData.qrRawPayload : qrRawPayload;
                boolean effectiveLiveness = livenessPassed || (sessionData != null && sessionData.livenessPassed);
                boolean effectiveHasValidation = hasValidationExtra || (sessionData != null && sessionData.hasValidationExtra);
                boolean effectiveDocValid = isDocumentValid || (sessionData != null && sessionData.isDocumentValid);
                String effectiveValidationStatus = !TextUtils.isEmpty(validationStatus)
                        ? validationStatus
                        : (sessionData != null && sessionData.validationStatus != null ? sessionData.validationStatus : "");
                String effectiveValidationReason = !TextUtils.isEmpty(validationReason)
                        ? validationReason
                        : (sessionData != null && sessionData.validationReason != null ? sessionData.validationReason : "");
                boolean effectiveQrCrypto = qrCryptoVerified || (sessionData != null && sessionData.qrCryptoVerified);

                CrossVerificationResult crossResult = (sessionData != null && sessionData.crossResult != null)
                        ? sessionData.crossResult
                        : CrossDocumentVerifier.verifyDocuments(this, sessionId, documentId, currentUserId);

                Uri uri = !TextUtils.isEmpty(imageUriStr) ? Uri.parse(imageUriStr) : null;
                Bitmap docBitmap = sessionData != null ? sessionData.docBitmap : null;
                if (docBitmap == null && uri != null && isAllowedUri(uri)) {
                    docBitmap = loadDocumentBitmap(uri, imageUriStr);
                }

                ForgeryAnalysisResult analysisResult = (sessionData != null && sessionData.forgeryResult != null)
                        ? sessionData.forgeryResult : null;
                if (analysisResult == null) {
                    if (docBitmap != null) {
                        analysisResult = ForgeryDetectionManager.analyzeDocument(
                                this, uri, docBitmap, docName, extractedDocNumber, rawText, effectiveQrPayload
                        );
                    } else {
                        analysisResult = new ForgeryAnalysisResult();
                        analysisResult.setRiskCategory(ForgeryAnalysisResult.RiskCategory.UNABLE_TO_ANALYZE);
                        analysisResult.addForensicsFinding("Unable to Analyze: Document image unavailable or unreadable.");
                    }
                }

                AuthenticityVerificationResult authResult = (sessionData != null && sessionData.authResult != null)
                        ? sessionData.authResult
                        : DocumentSourceVerifier.verifyDocument(
                        docName, extractedName, extractedDob, extractedDocNumber, effectiveQrPayload
                );

                Bitmap liveFaceBmp = sessionData != null ? sessionData.liveFaceBitmap : null;
                FaceMatchingManager.FaceVerificationResult faceResult =
                        (sessionData != null && sessionData.faceResult != null)
                                ? sessionData.faceResult
                                : FaceMatchingManager.verifyFace(this, docBitmap, liveFaceBmp, effectiveLiveness);

                RiskScoringManager.RiskScoreResult riskResult =
                        (sessionData != null && sessionData.riskResult != null)
                                ? sessionData.riskResult
                                : RiskScoringManager.computeRiskScore(
                                analysisResult, authResult, faceResult, hasOcrData, crossResult
                        );

                int riskScore = riskResult != null ? riskResult.getRiskScore() : -1;
                XAIExplanationManager.XAIReport xaiReport =
                        (sessionData != null && sessionData.xaiReport != null)
                                ? sessionData.xaiReport
                                : XAIExplanationManager.generateExplanation(
                                analysisResult, authResult, faceResult, crossResult, hasOcrData, riskScore
                        );

                ReportSnapshot snapshot = buildSnapshot(
                        docName, extractedName, extractedDocNumber,
                        analysisResult, authResult, faceResult, crossResult, riskResult, xaiReport,
                        effectiveLiveness, effectiveQrCrypto, effectiveHasValidation,
                        effectiveDocValid, effectiveValidationStatus, effectiveValidationReason
                );

                if (!VerificationSessionManager.isPlaceholderSessionId(sessionId)) {
                    VerificationSessionManager.SessionData cache =
                            VerificationSessionManager.createOrGetSession(sessionId, currentUserId);
                    cache.documentId = documentId;
                    cache.docName = docName;
                    cache.imageUriStr = imageUriStr;
                    cache.docBitmap = docBitmap;
                    cache.ocrRecord = ocrRecord;
                    cache.forgeryResult = analysisResult;
                    cache.authResult = authResult;
                    cache.faceResult = faceResult;
                    cache.crossResult = crossResult;
                    cache.riskResult = riskResult;
                    cache.xaiReport = xaiReport;
                    cache.livenessPassed = effectiveLiveness;
                }

                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    cachedPdfUri = null;
                    currentSnapshot = snapshot;
                    bindSnapshot(snapshot);
                    setPdfButtonsEnabled(true);
                });
            } catch (Throwable t) {
                Log.e(TAG, "Report preparation failed: " + t.getMessage());
                abortWithMessage("Unable to load verification report. Please try again.");
            }
        });
    }

    private ReportSnapshot buildSnapshot(
            String resolvedDocName,
            String extractedName,
            String extractedDocNumber,
            ForgeryAnalysisResult analysisResult,
            AuthenticityVerificationResult authResult,
            FaceMatchingManager.FaceVerificationResult faceResult,
            CrossVerificationResult crossResult,
            RiskScoringManager.RiskScoreResult riskResult,
            XAIExplanationManager.XAIReport xaiReport,
            boolean effectiveLiveness,
            boolean effectiveQrCrypto,
            boolean effectiveHasValidation,
            boolean effectiveDocValid,
            String effectiveValidationStatus,
            String effectiveValidationReason
    ) {
        ReportSnapshot s = new ReportSnapshot();
        s.docName = !TextUtils.isEmpty(resolvedDocName) ? resolvedDocName : "Document";
        s.displayDocNumber = isUsableField(extractedDocNumber)
                ? maskSensitiveDocNumber(s.docName, extractedDocNumber) : "Not Extracted";
        s.displayHolderName = isUsableField(extractedName) ? extractedName.trim() : "Not Extracted";
        s.forgeryResult = analysisResult;
        s.authResult = authResult;
        s.faceResult = faceResult;
        s.crossResult = crossResult;
        s.xaiReport = xaiReport;
        s.livenessPassed = effectiveLiveness;

        if (riskResult != null) {
            s.riskScore = riskResult.getRiskScore();
            s.classification = riskResult.getClassification() != null
                    ? riskResult.getClassification()
                    : RiskScoringManager.RiskClassification.INSUFFICIENT_EVIDENCE;
            s.riskClassificationDisplay = s.classification.getDisplayName();
            s.riskExplanation = !TextUtils.isEmpty(riskResult.getExplanation())
                    ? riskResult.getExplanation() : "Verification analysis completed.";
            s.trustScore = s.riskScore >= 0 ? Math.max(0, Math.min(100, 100 - s.riskScore)) : -1;
        }

        if (s.classification == RiskScoringManager.RiskClassification.LOW_RISK) {
            s.status = "Verified";
        } else if (s.classification == RiskScoringManager.RiskClassification.MEDIUM_RISK) {
            s.status = "Needs Manual Review";
        } else if (s.classification == RiskScoringManager.RiskClassification.HIGH_RISK) {
            s.status = "Rejected";
        } else {
            s.status = "Unable to Verify";
        }

        if (analysisResult != null) {
            StringBuilder sb = new StringBuilder();
            for (String f : analysisResult.getMetadataFindings()) sb.append("• ").append(f).append("\n");
            for (String f : analysisResult.getForensicsFindings()) sb.append("• ").append(f).append("\n");
            for (String f : analysisResult.getTextConsistencyFindings()) sb.append("• ").append(f).append("\n");
            for (String f : analysisResult.getFindings()) sb.append("• ").append(f).append("\n");
            s.forgeryFindingsText = sb.toString().trim();
        }

        if (authResult != null) {
            s.authSourceText = !TextUtils.isEmpty(authResult.getVerificationSource())
                    ? authResult.getVerificationSource() : "Official Registry / Authorized Source (Unavailable)";
            StringBuilder evSb = new StringBuilder();
            for (String ev : authResult.getEvidenceList()) evSb.append("• ").append(ev).append("\n");
            for (String mis : authResult.getMismatchList()) evSb.append("⚠ ").append(mis).append("\n");
            if (effectiveQrCrypto) {
                evSb.append("• Upstream QR cryptographic signature check succeeded.\n");
            }
            if (effectiveHasValidation && !TextUtils.isEmpty(effectiveValidationStatus)) {
                evSb.append("• Upstream validation: ").append(effectiveValidationStatus);
                if (!effectiveDocValid) evSb.append(" (Flagged)");
                if (!TextUtils.isEmpty(effectiveValidationReason)) {
                    evSb.append(" — ").append(effectiveValidationReason);
                }
                evSb.append("\n");
            }
            s.authEvidenceText = evSb.toString().trim();
        }

        if (faceResult != null) {
            s.faceDetailsText = "• " + faceResult.getDetails()
                    + "\n• Liveness status: " + (effectiveLiveness ? "Confirmed via Camera" : "Not Confirmed");
        } else {
            s.faceDetailsText = "• Biometric comparison unavailable.\n• Liveness status: "
                    + (effectiveLiveness ? "Confirmed via Camera" : "Not Confirmed");
        }

        if (crossResult != null) {
            StringBuilder cwSb = new StringBuilder();
            if (crossResult.getMode() == CrossVerificationResult.Mode.SINGLE_DOCUMENT) {
                cwSb.append("• Not Applicable – Only one document available in current session.");
            } else {
                for (String f : crossResult.getAnalysisFindings()) cwSb.append("• ").append(f).append("\n");
                for (String d : crossResult.getCrossDocumentDiscrepancies()) cwSb.append("⚠ ").append(d).append("\n");
            }
            s.workflowFindingsText = cwSb.toString().trim();
        }

        if (xaiReport != null) {
            StringBuilder xaiSb = new StringBuilder();
            for (XAIExplanationManager.FeatureContribution fc : xaiReport.contributions) {
                String signedPts = fc.weightPoints > 0 ? ("+" + fc.weightPoints) : String.valueOf(fc.weightPoints);
                xaiSb.append("• ").append(fc.featureName)
                        .append(" [").append(fc.impact).append(", ").append(signedPts).append(" pts]: ")
                        .append(fc.explanation).append("\n\n");
            }
            s.xaiContributionsText = xaiSb.toString().trim();

            StringBuilder recSb = new StringBuilder("Recommendations:\n");
            for (String rec : xaiReport.recommendations) recSb.append("• ").append(rec).append("\n");
            s.xaiRecommendationsText = recSb.toString().trim();
        }

        return s;
    }

    private void bindSnapshot(ReportSnapshot s) {
        if (tvReportDocType != null) tvReportDocType.setText(s.docName + " • " + s.displayDocNumber);
        if (tvReportName != null) tvReportName.setText(s.displayHolderName);

        if (tvWorkflowModeTitle != null) {
            tvWorkflowModeTitle.setText(s.crossResult != null
                    ? s.crossResult.getMode().getDisplayName() : "Single Document Analysis");
        }
        if (tvWorkflowCount != null) {
            int count = s.crossResult != null ? s.crossResult.getDocumentCount() : 1;
            tvWorkflowCount.setText(count + (count == 1 ? " Document" : " Documents"));
        }
        if (tvWorkflowFindings != null) tvWorkflowFindings.setText(s.workflowFindingsText);

        if (tvForgeryStatusPill != null) {
            ForgeryAnalysisResult.RiskCategory cat = s.forgeryResult != null
                    ? s.forgeryResult.getRiskCategory() : ForgeryAnalysisResult.RiskCategory.UNABLE_TO_ANALYZE;
            tvForgeryStatusPill.setText(cat.getDisplayName());
            if (cat == ForgeryAnalysisResult.RiskCategory.NO_SUSPICIOUS_INDICATORS) {
                tvForgeryStatusPill.setBackgroundResource(R.drawable.bg_pill_green);
                tvForgeryStatusPill.setTextColor(0xFF166534);
            } else if (cat == ForgeryAnalysisResult.RiskCategory.POTENTIALLY_SUSPICIOUS) {
                tvForgeryStatusPill.setBackgroundResource(R.drawable.bg_pill_yellow);
                tvForgeryStatusPill.setTextColor(0xFF991B1B);
            } else if (cat == ForgeryAnalysisResult.RiskCategory.UNABLE_TO_ANALYZE) {
                tvForgeryStatusPill.setBackgroundResource(R.drawable.bg_pill_yellow);
                tvForgeryStatusPill.setTextColor(0xFF64748B);
            } else {
                tvForgeryStatusPill.setBackgroundResource(R.drawable.bg_pill_yellow);
                tvForgeryStatusPill.setTextColor(0xFF854D0E);
            }
        }
        if (tvForgeryFindings != null) tvForgeryFindings.setText(s.forgeryFindingsText);

        if (tvAuthStatusPill != null) {
            AuthenticityVerificationResult.Status st = s.authResult != null
                    ? s.authResult.getStatus() : AuthenticityVerificationResult.Status.UNABLE_TO_VERIFY;
            tvAuthStatusPill.setText(st.getDisplayName());
            if (st == AuthenticityVerificationResult.Status.VERIFIED) {
                tvAuthStatusPill.setBackgroundResource(R.drawable.bg_pill_green);
                tvAuthStatusPill.setTextColor(0xFF166534);
            } else if (st == AuthenticityVerificationResult.Status.MISMATCH_FOUND) {
                tvAuthStatusPill.setBackgroundResource(R.drawable.bg_pill_yellow);
                tvAuthStatusPill.setTextColor(0xFF991B1B);
            } else if (st == AuthenticityVerificationResult.Status.NEEDS_MANUAL_REVIEW) {
                tvAuthStatusPill.setBackgroundResource(R.drawable.bg_pill_yellow);
                tvAuthStatusPill.setTextColor(0xFF854D0E);
            } else {
                tvAuthStatusPill.setBackgroundResource(R.drawable.bg_pill_yellow);
                tvAuthStatusPill.setTextColor(0xFF64748B);
            }
        }
        if (tvAuthSource != null) tvAuthSource.setText("Source: " + s.authSourceText);
        if (tvAuthEvidence != null) tvAuthEvidence.setText(s.authEvidenceText);

        if (tvFaceStatusPill != null) {
            if (s.faceResult != null) {
                tvFaceStatusPill.setText(s.faceResult.getStatus().getDisplayName()
                        + " (" + s.faceResult.getSimilarityScore() + "%)");
                if (s.faceResult.getStatus() == FaceMatchingManager.FaceMatchStatus.MATCH) {
                    tvFaceStatusPill.setBackgroundResource(R.drawable.bg_pill_green);
                    tvFaceStatusPill.setTextColor(0xFF166534);
                } else if (s.faceResult.getStatus() == FaceMatchingManager.FaceMatchStatus.NO_MATCH) {
                    tvFaceStatusPill.setBackgroundResource(R.drawable.bg_pill_yellow);
                    tvFaceStatusPill.setTextColor(0xFF991B1B);
                } else {
                    tvFaceStatusPill.setBackgroundResource(R.drawable.bg_pill_yellow);
                    tvFaceStatusPill.setTextColor(0xFF854D0E);
                }
            } else {
                tvFaceStatusPill.setText("Unavailable");
                tvFaceStatusPill.setBackgroundResource(R.drawable.bg_pill_yellow);
                tvFaceStatusPill.setTextColor(0xFF64748B);
            }
        }
        if (tvFaceDetails != null) tvFaceDetails.setText(s.faceDetailsText);

        if (tvReportPill != null) {
            if ("Verified".equalsIgnoreCase(s.status)) {
                tvReportPill.setText("🟢 Verified");
                tvReportPill.setBackgroundResource(R.drawable.bg_pill_green);
                tvReportPill.setTextColor(0xFF166534);
            } else if ("Needs Manual Review".equalsIgnoreCase(s.status)) {
                tvReportPill.setText("🟡 Needs Manual Review");
                tvReportPill.setBackgroundResource(R.drawable.bg_pill_yellow);
                tvReportPill.setTextColor(0xFF854D0E);
            } else if ("Unable to Verify".equalsIgnoreCase(s.status)) {
                tvReportPill.setText("⚪ Unable to Verify");
                tvReportPill.setBackgroundResource(R.drawable.bg_pill_yellow);
                tvReportPill.setTextColor(0xFF64748B);
            } else {
                tvReportPill.setText("🔴 Rejected");
                tvReportPill.setBackgroundResource(R.drawable.bg_pill_yellow);
                tvReportPill.setTextColor(0xFF991B1B);
            }
        }

        if (s.trustScore < 0) {
            if (tvScoreNumber != null) tvScoreNumber.setText("N/A");
            if (tvScoreExplanation != null) tvScoreExplanation.setText("Insufficient data to compute trust score.");
        } else {
            if (tvScoreNumber != null) tvScoreNumber.setText(String.valueOf(s.trustScore));
            if (tvScoreExplanation != null) tvScoreExplanation.setText(s.riskExplanation);
        }

        if (tvRiskClassificationLabel != null) tvRiskClassificationLabel.setText(s.riskClassificationDisplay);
        if (tvXaiContributions != null) tvXaiContributions.setText(s.xaiContributionsText);
        if (tvXaiRecommendations != null) tvXaiRecommendations.setText(s.xaiRecommendationsText);
    }

    private void exportPdfAsync(boolean shareAfter) {
        if (isGeneratingPdf || currentSnapshot == null || ioExecutor == null || ioExecutor.isShutdown()) return;
        final ReportSnapshot snap = currentSnapshot;
        if (snap.trustScore < 0 || snap.riskScore < 0) {
            Toast.makeText(
                    this,
                    "Report export is unavailable when evidence is insufficient to score.",
                    Toast.LENGTH_SHORT
            ).show();
            return;
        }
        final Uri existingUri = cachedPdfUri;
        if (existingUri != null) {
            handleExportResult(existingUri, shareAfter);
            return;
        }

        isGeneratingPdf = true;
        setPdfButtonsEnabled(false);

        ioExecutor.execute(() -> {
            Uri generated = null;
            try {
                generated = PdfReportGenerator.generatePdfReport(
                        this,
                        snap.docName,
                        Math.max(0, snap.trustScore),
                        snap.status,
                        snap.riskClassificationDisplay,
                        Math.max(0, snap.riskScore),
                        snap.authSourceText,
                        snap.forgeryFindingsText,
                        snap.xaiContributionsText,
                        snap.xaiRecommendationsText
                );
            } catch (Throwable t) {
                Log.e(TAG, "PDF generation failed: " + t.getMessage());
            }

            final Uri finalUri = generated;
            runOnUiThread(() -> {
                isGeneratingPdf = false;
                if (isFinishing() || isDestroyed()) return;
                setPdfButtonsEnabled(true);
                if (finalUri != null) cachedPdfUri = finalUri;
                handleExportResult(finalUri, shareAfter);
            });
        });
    }

    private void handleExportResult(Uri pdfUri, boolean shareAfter) {
        if (pdfUri == null) {
            Toast.makeText(
                    this,
                    shareAfter ? "Unable to generate report for sharing." : "Failed to generate PDF report.",
                    Toast.LENGTH_SHORT
            ).show();
            return;
        }
        if (shareAfter) {
            try {
                Intent shareIntent = new Intent(Intent.ACTION_SEND);
                shareIntent.setType("application/pdf");
                shareIntent.putExtra(Intent.EXTRA_STREAM, pdfUri);
                shareIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(Intent.createChooser(shareIntent, "Share XAI Verification Report PDF"));
            } catch (ActivityNotFoundException e) {
                Toast.makeText(this, "No app available to share PDF reports.", Toast.LENGTH_SHORT).show();
            }
        } else {
            Toast.makeText(this, "PDF XAI Verification Report saved successfully!", Toast.LENGTH_LONG).show();
        }
    }

    private void setPdfButtonsEnabled(boolean enabled) {
        if (btnDownloadReport != null) btnDownloadReport.setEnabled(enabled);
        if (btnShareReport != null) btnShareReport.setEnabled(enabled);
    }

    private void abortWithMessage(String message) {
        runOnUiThread(() -> {
            if (!isFinishing() && !isDestroyed()) {
                Toast.makeText(this, message, Toast.LENGTH_LONG).show();
                finish();
            }
        });
    }

    private boolean isAllowedUri(Uri uri) {
        if (uri == null || TextUtils.isEmpty(uri.getScheme())) return false;
        String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
        if ("content".equals(scheme)) return true;
        if ("file".equals(scheme)) {
            String path = uri.getPath();
            if (TextUtils.isEmpty(path)) return false;
            try {
                String canonicalTarget = new File(path).getCanonicalPath();
                String filesRoot = getFilesDir().getCanonicalPath() + File.separator;
                String cacheRoot = getCacheDir().getCanonicalPath() + File.separator;
                return canonicalTarget.startsWith(filesRoot) || canonicalTarget.startsWith(cacheRoot);
            } catch (Exception e) {
                return false;
            }
        }
        return false;
    }

    private Bitmap loadDocumentBitmap(Uri uri, String uriStr) {
        String mimeType = null;
        try {
            mimeType = getContentResolver().getType(uri);
        } catch (Exception ignored) {}

        boolean isPdf = (mimeType != null && mimeType.toLowerCase(Locale.ROOT).contains("pdf"))
                || (uriStr != null && uriStr.toLowerCase(Locale.ROOT).endsWith(".pdf"));

        if (isPdf) {
            PdfRenderer renderer = null;
            PdfRenderer.Page page = null;
            try (ParcelFileDescriptor pfd = getContentResolver().openFileDescriptor(uri, "r")) {
                if (pfd == null) return null;
                renderer = new PdfRenderer(pfd);
                if (renderer.getPageCount() > 0) {
                    page = renderer.openPage(0);
                    int srcW = Math.max(1, page.getWidth());
                    int srcH = Math.max(1, page.getHeight());
                    float scale = Math.min(2.0f, (float) MAX_ANALYSIS_DIMENSION_PX / Math.max(srcW, srcH));
                    Bitmap rendered = Bitmap.createBitmap(
                            Math.max(1, Math.round(srcW * scale)),
                            Math.max(1, Math.round(srcH * scale)),
                            Bitmap.Config.ARGB_8888
                    );
                    Canvas canvas = new Canvas(rendered);
                    canvas.drawColor(Color.WHITE);
                    page.render(rendered, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                    return rendered;
                }
            } catch (Throwable t) {
                return null;
            } finally {
                if (page != null) {
                    try { page.close(); } catch (Exception ignored) {}
                }
                if (renderer != null) {
                    try { renderer.close(); } catch (Exception ignored) {}
                }
            }
            return null;
        }

        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            try (InputStream is = getContentResolver().openInputStream(uri)) {
                if (is == null) return null;
                BitmapFactory.decodeStream(is, null, bounds);
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;

            int inSampleSize = 1;
            int maxSide = Math.max(bounds.outWidth, bounds.outHeight);
            while ((maxSide / inSampleSize) > MAX_ANALYSIS_DIMENSION_PX) {
                inSampleSize *= 2;
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = inSampleSize;
            opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
            Bitmap bmp;
            try (InputStream is = getContentResolver().openInputStream(uri)) {
                if (is == null) return null;
                bmp = BitmapFactory.decodeStream(is, null, opts);
            }
            if (bmp != null && "file".equalsIgnoreCase(uri.getScheme()) && !TextUtils.isEmpty(uri.getPath())) {
                try {
                    ExifInterface exif = new ExifInterface(uri.getPath());
                    int orientation = exif.getAttributeInt(
                            ExifInterface.TAG_ORIENTATION,
                            ExifInterface.ORIENTATION_NORMAL
                    );
                    float degrees = 0f;
                    if (orientation == ExifInterface.ORIENTATION_ROTATE_90) degrees = 90f;
                    else if (orientation == ExifInterface.ORIENTATION_ROTATE_180) degrees = 180f;
                    else if (orientation == ExifInterface.ORIENTATION_ROTATE_270) degrees = 270f;
                    if (degrees != 0f) {
                        Matrix m = new Matrix();
                        m.postRotate(degrees);
                        Bitmap rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.getWidth(), bmp.getHeight(), m, true);
                        if (rotated != bmp) bmp.recycle();
                        bmp = rotated;
                    }
                } catch (Throwable ignored) {}
            }
            return bmp;
        } catch (Throwable t) {
            return null;
        }
    }

    private static boolean isUsableField(String value) {
        if (TextUtils.isEmpty(value)) return false;
        String upper = value.trim().toUpperCase(Locale.ROOT);
        return !"NOT DETECTED".equals(upper)
                && !"N/A".equals(upper)
                && !"NA".equals(upper)
                && !"UNKNOWN".equals(upper);
    }

    private static String maskSensitiveDocNumber(String docName, String rawNumber) {
        String trimmed = rawNumber.trim();
        String compact = trimmed.replaceAll("[^A-Za-z0-9*]", "");
        String upperDoc = docName != null ? docName.toUpperCase(Locale.ROOT) : "";
        boolean isAadhaar = upperDoc.contains("AADHAAR")
                || upperDoc.contains("AADHAR")
                || compact.matches("^[0-9]{12}$");
        if (isAadhaar) {
            if (compact.length() >= 4) {
                return "XXXX XXXX " + compact.substring(compact.length() - 4);
            }
            return "[REDACTED]";
        }
        return trimmed;
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (ioExecutor != null && !ioExecutor.isShutdown()) {
            ioExecutor.shutdownNow();
        }
    }
}