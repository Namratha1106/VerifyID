package com.example.verifyid;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class VerificationExplainer {

    public static final String EXTRA_EXPLANATION_JSON = "VERIFICATION_EXPLANATION_JSON";
    public static final String DB_MARKER = "\n__VERISHIELD_EXPLAIN_JSON__:";

    public static final String STATUS_PASS = "PASS";
    public static final String STATUS_WARN = "WARN";
    public static final String STATUS_FAIL = "FAIL";
    public static final String STATUS_SKIPPED = "SKIPPED";

    public static final String CHECK_DOC_FORMAT = "Document Format & Fields";
    public static final String CHECK_AI_FORGERY = "AI Forgery Check";
    public static final String CHECK_OFFLINE_TAMPER = "Offline Metadata & ELA";
    public static final String CHECK_QR_MATCH = "QR vs. OCR Cross-Check";
    public static final String CHECK_MANUAL_EDIT = "Manual Edit Integrity";
    public static final String CHECK_LIVENESS = "Face & Liveness Check";

    private static final Pattern MASK_VID_PATTERN = Pattern.compile(
            "(?<!\\d)(\\d{4})[\\s\\-]?(\\d{4})[\\s\\-]?(\\d{4})[\\s\\-]?(\\d{4})(?!\\d)");
    private static final Pattern MASK_AADHAAR_PATTERN = Pattern.compile(
            "(?<!\\d)([2-9]\\d{3})([\\s\\-]?\\d{4})([\\s\\-]?(\\d{4}))(?!\\d)");

    public static class CheckItem {
        public final String title;
        public final String status;
        public final String detail;
        public final String impact;

        public CheckItem(String title, String status, String detail, String impact) {
            this.title = title != null ? title : "Check";
            this.status = normalizeCheckStatus(status);
            this.detail = maskSensitiveDigits(detail != null ? detail : "");
            this.impact = impact != null ? impact : "";
        }
    }

    public static class ExplanationReport {
        public final String docType;
        public final String finalStatus;
        public final int confidenceScore;
        public final String headline;
        public final String recommendedAction;
        public final List<CheckItem> checks;

        public ExplanationReport(
                String docType,
                String finalStatus,
                int confidenceScore,
                String headline,
                String recommendedAction,
                List<CheckItem> checks
        ) {
            this.docType = !TextUtils.isEmpty(docType) ? docType : "Document";
            this.finalStatus = normalizeFinalStatus(finalStatus);
            this.confidenceScore = Math.max(0, Math.min(100, confidenceScore));
            this.headline = maskSensitiveDigits(headline != null ? headline : "");
            this.recommendedAction = recommendedAction != null ? recommendedAction : "";
            this.checks = checks != null
                    ? Collections.unmodifiableList(new ArrayList<>(checks))
                    : Collections.emptyList();
        }

        public CheckItem findCheck(String title) {
            if (TextUtils.isEmpty(title)) return null;
            for (CheckItem item : checks) {
                if (title.equalsIgnoreCase(item.title)) {
                    return item;
                }
            }
            return null;
        }

        /**
         * Helper ready for LivenessCheckActivity / Final Results screens to append
         * a downstream face or liveness result using the same PASS/WARN/FAIL/SKIPPED format.
         */
        public ExplanationReport withAdditionalCheck(
                CheckItem newCheck,
                String updatedFinalStatus,
                int updatedScore
        ) {
            List<CheckItem> merged = new ArrayList<>();
            for (CheckItem existing : checks) {
                if (newCheck == null || !existing.title.equalsIgnoreCase(newCheck.title)) {
                    merged.add(existing);
                }
            }
            if (newCheck != null) {
                merged.add(newCheck);
            }
            String resolvedStatus = !TextUtils.isEmpty(updatedFinalStatus)
                    ? normalizeFinalStatus(updatedFinalStatus)
                    : finalStatus;
            return new ExplanationReport(
                    docType,
                    resolvedStatus,
                    updatedScore,
                    buildHeadline(resolvedStatus, merged),
                    buildRecommendedAction(resolvedStatus),
                    merged
            );
        }

        public String toJsonString() {
            try {
                JSONObject root = new JSONObject();
                root.put("docType", docType);
                root.put("finalStatus", finalStatus);
                root.put("confidenceScore", confidenceScore);
                root.put("headline", headline);
                root.put("recommendedAction", recommendedAction);

                JSONArray arr = new JSONArray();
                for (CheckItem item : checks) {
                    JSONObject obj = new JSONObject();
                    obj.put("title", item.title);
                    obj.put("status", item.status);
                    obj.put("detail", item.detail);
                    obj.put("impact", item.impact);
                    arr.put(obj);
                }
                root.put("checks", arr);
                return root.toString();
            } catch (Exception ignored) {
                return "";
            }
        }

        public String toPlainText() {
            StringBuilder sb = new StringBuilder();
            sb.append("Verdict: ").append(displayStatusTitle(finalStatus))
                    .append(" (").append(confidenceScore).append("%)\n");
            if (!TextUtils.isEmpty(headline)) {
                sb.append(headline).append("\n");
            }
            sb.append("\n");
            for (CheckItem item : checks) {
                sb.append("[").append(item.status).append("] ").append(item.title)
                        .append(": ").append(item.detail);
                if (!TextUtils.isEmpty(item.impact)) {
                    sb.append(" (").append(item.impact).append(")");
                }
                sb.append("\n");
            }
            if (!TextUtils.isEmpty(recommendedAction)) {
                sb.append("\nNext step: ").append(recommendedAction);
            }
            return sb.toString().trim();
        }
    }

    public static ExplanationReport build(
            String docType,
            String finalStatus,
            int confidenceScore,
            String validatorBaseStatus,
            String validatorBaseReason,
            boolean qrVerified,
            boolean qrCryptoVerified,
            String qrMismatchStatus,
            String qrMismatchReason,
            boolean hasTamperResult,
            String tamperRiskLevel,
            String tamperMessage,
            ForgeryCheckHelper.Result forgeryResult,
            boolean manuallyEditedDocNumber,
            ExplanationReport restoredFallback
    ) {
        String normalizedFinal = normalizeFinalStatus(finalStatus);
        List<CheckItem> checks = new ArrayList<>();

        // 1. Document Format & Fields (original DocumentValidator verdict)
        String baseStatus = normalizeFinalStatus(validatorBaseStatus);
        String safeValidatorReason = !TextUtils.isEmpty(validatorBaseReason)
                ? validatorBaseReason
                : "Document validation did not return details.";
        if ("ACCEPTED".equals(baseStatus)) {
            String impact = "REJECTED".equals(normalizedFinal)
                    ? "Format passed, overridden by failed integrity check"
                    : "Supports acceptance";
            checks.add(new CheckItem(CHECK_DOC_FORMAT, STATUS_PASS, safeValidatorReason, impact));
        } else if ("NEEDS_MANUAL_REVIEW".equals(baseStatus)) {
            checks.add(new CheckItem(CHECK_DOC_FORMAT, STATUS_WARN, safeValidatorReason, "Requires manual review"));
        } else {
            checks.add(new CheckItem(CHECK_DOC_FORMAT, STATUS_FAIL, safeValidatorReason, "Primary rejection trigger"));
        }

        // 2. AI Forgery Check (Sightengine genai)
        if (forgeryResult != null) {
            if (!forgeryResult.success) {
                checks.add(new CheckItem(
                        CHECK_AI_FORGERY,
                        STATUS_SKIPPED,
                        "Skipped safely: " + forgeryResult.message,
                        "Not evaluated — decision uses available checks"
                ));
            } else if ("HIGH".equalsIgnoreCase(forgeryResult.riskLevel)) {
                checks.add(new CheckItem(
                        CHECK_AI_FORGERY,
                        STATUS_FAIL,
                        forgeryResult.message,
                        "Critical forgery flag"
                ));
            } else if ("MEDIUM".equalsIgnoreCase(forgeryResult.riskLevel)) {
                checks.add(new CheckItem(
                        CHECK_AI_FORGERY,
                        STATUS_WARN,
                        forgeryResult.message,
                        "Triggers manual review"
                ));
            } else {
                checks.add(new CheckItem(
                        CHECK_AI_FORGERY,
                        STATUS_PASS,
                        forgeryResult.message,
                        "Supports acceptance"
                ));
            }
        } else if (restoredFallback != null && restoredFallback.findCheck(CHECK_AI_FORGERY) != null) {
            checks.add(restoredFallback.findCheck(CHECK_AI_FORGERY));
        } else {
            checks.add(new CheckItem(
                    CHECK_AI_FORGERY,
                    STATUS_SKIPPED,
                    "AI check did not run on this scan.",
                    "Not evaluated"
            ));
        }

        // 3. Offline Metadata & ELA
        if (hasTamperResult) {
            String msg = !TextUtils.isEmpty(tamperMessage)
                    ? tamperMessage
                    : "No editing-tool metadata or strong compression anomaly detected.";
            if ("HIGH".equalsIgnoreCase(tamperRiskLevel)) {
                checks.add(new CheckItem(CHECK_OFFLINE_TAMPER, STATUS_FAIL, msg, "Editing trace detected"));
            } else if ("MEDIUM".equalsIgnoreCase(tamperRiskLevel)) {
                checks.add(new CheckItem(CHECK_OFFLINE_TAMPER, STATUS_WARN, msg, "Possible edit / compression anomaly"));
            } else {
                checks.add(new CheckItem(CHECK_OFFLINE_TAMPER, STATUS_PASS, msg, "Supports acceptance"));
            }
        } else if (restoredFallback != null && restoredFallback.findCheck(CHECK_OFFLINE_TAMPER) != null) {
            checks.add(restoredFallback.findCheck(CHECK_OFFLINE_TAMPER));
        } else {
            checks.add(new CheckItem(
                    CHECK_OFFLINE_TAMPER,
                    STATUS_SKIPPED,
                    "Offline metadata and ELA check did not run on this scan.",
                    "Not evaluated"
            ));
        }

        // 4. QR vs. OCR Cross-Check
        if (qrVerified) {
            if ("REJECTED".equalsIgnoreCase(qrMismatchStatus)) {
                checks.add(new CheckItem(
                        CHECK_QR_MATCH,
                        STATUS_FAIL,
                        !TextUtils.isEmpty(qrMismatchReason)
                                ? qrMismatchReason
                                : "Printed document details conflict with QR data.",
                        "Critical mismatch trigger"
                ));
            } else if ("NEEDS_MANUAL_REVIEW".equalsIgnoreCase(qrMismatchStatus)) {
                checks.add(new CheckItem(
                        CHECK_QR_MATCH,
                        STATUS_WARN,
                        !TextUtils.isEmpty(qrMismatchReason)
                                ? qrMismatchReason
                                : "Printed name shows low similarity with QR data.",
                        "Triggers manual review"
                ));
            } else {
                String qrDetail = qrCryptoVerified
                        ? "Cryptographically signed QR matches printed document details."
                        : "Decoded QR data is consistent with printed OCR fields.";
                checks.add(new CheckItem(CHECK_QR_MATCH, STATUS_PASS, qrDetail, "Supports acceptance"));
            }
        } else if (restoredFallback != null && restoredFallback.findCheck(CHECK_QR_MATCH) != null) {
            checks.add(restoredFallback.findCheck(CHECK_QR_MATCH));
        } else {
            checks.add(new CheckItem(
                    CHECK_QR_MATCH,
                    STATUS_SKIPPED,
                    "No QR code was scanned with this upload.",
                    "Not evaluated"
            ));
        }

        // 5. Manual Edit Integrity
        if (manuallyEditedDocNumber) {
            checks.add(new CheckItem(
                    CHECK_MANUAL_EDIT,
                    STATUS_WARN,
                    "Document number was manually edited after OCR extraction.",
                    "Triggers manual review"
            ));
        } else {
            checks.add(new CheckItem(
                    CHECK_MANUAL_EDIT,
                    STATUS_PASS,
                    "Document number was not altered after extraction.",
                    "Supports acceptance"
            ));
        }

        return new ExplanationReport(
                docType,
                normalizedFinal,
                confidenceScore,
                buildHeadline(normalizedFinal, checks),
                buildRecommendedAction(normalizedFinal),
                checks
        );
    }

    public static ExplanationReport fromJsonString(String jsonStr) {
        if (TextUtils.isEmpty(jsonStr)) return null;
        try {
            JSONObject root = new JSONObject(jsonStr.trim());
            String docType = root.optString("docType", "Document");
            String finalStatus = root.optString("finalStatus", "");
            if (TextUtils.isEmpty(finalStatus)) return null;
            int score = root.optInt("confidenceScore", 0);
            String headline = root.optString("headline", "");
            String action = root.optString("recommendedAction", "");

            List<CheckItem> checks = new ArrayList<>();
            JSONArray arr = root.optJSONArray("checks");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject obj = arr.optJSONObject(i);
                    if (obj == null) continue;
                    checks.add(new CheckItem(
                            obj.optString("title", "Check"),
                            obj.optString("status", STATUS_SKIPPED),
                            obj.optString("detail", ""),
                            obj.optString("impact", "")
                    ));
                }
            }
            if (checks.isEmpty()) return null;
            return new ExplanationReport(docType, finalStatus, score, headline, action, checks);
        } catch (Exception ignored) {
            return null;
        }
    }

    public static String attachJsonToExtras(String baseExtras, String explanationJson) {
        String cleanBase = stripJsonFromExtras(baseExtras);
        if (TextUtils.isEmpty(explanationJson)) {
            return cleanBase;
        }
        return cleanBase + DB_MARKER + explanationJson;
    }

    public static String stripJsonFromExtras(String extras) {
        if (TextUtils.isEmpty(extras)) return "";
        int idx = extras.indexOf(DB_MARKER);
        return (idx >= 0 ? extras.substring(0, idx) : extras).trim();
    }

    public static String extractJsonFromExtras(String extras) {
        if (TextUtils.isEmpty(extras)) return "";
        int idx = extras.indexOf(DB_MARKER);
        if (idx < 0) return "";
        return extras.substring(idx + DB_MARKER.length()).trim();
    }

    public static ExplanationReport extractOrBuildFallback(
            String docType,
            String finalStatus,
            int confidenceScore,
            String savedReason,
            String rawExtras
    ) {
        String json = extractJsonFromExtras(rawExtras);
        ExplanationReport parsed = fromJsonString(json);
        if (parsed != null) return parsed;

        String cleanExtras = stripJsonFromExtras(rawExtras);
        String normalizedFinal = normalizeFinalStatus(finalStatus);
        List<CheckItem> checks = new ArrayList<>();

        String docReason = !TextUtils.isEmpty(savedReason)
                ? savedReason
                : ("ACCEPTED".equals(normalizedFinal)
                   ? "Document passed saved validation checks."
                   : "Document flagged during saved validation.");
        String docCheckStatus = "ACCEPTED".equals(normalizedFinal)
                ? STATUS_PASS
                : ("NEEDS_MANUAL_REVIEW".equals(normalizedFinal) ? STATUS_WARN : STATUS_FAIL);
        String docImpact = "ACCEPTED".equals(normalizedFinal)
                ? "Supports acceptance"
                : ("NEEDS_MANUAL_REVIEW".equals(normalizedFinal) ? "Requires manual review" : "Primary rejection trigger");
        checks.add(new CheckItem(CHECK_DOC_FORMAT, docCheckStatus, docReason, docImpact));

        // Parse legacy "| AI: ..." segment if present
        String aiSegment = extractSegment(cleanExtras, "| AI:", "| Tamper:");
        if (!TextUtils.isEmpty(aiSegment)) {
            String upperAi = aiSegment.toUpperCase(Locale.ROOT);
            if (upperAi.startsWith("HIGH")) {
                checks.add(new CheckItem(CHECK_AI_FORGERY, STATUS_FAIL, aiSegment, "Critical forgery flag"));
            } else if (upperAi.startsWith("MEDIUM")) {
                checks.add(new CheckItem(CHECK_AI_FORGERY, STATUS_WARN, aiSegment, "Triggers manual review"));
            } else if (upperAi.startsWith("LOW")) {
                checks.add(new CheckItem(CHECK_AI_FORGERY, STATUS_PASS, aiSegment, "Supports acceptance"));
            } else {
                checks.add(new CheckItem(CHECK_AI_FORGERY, STATUS_SKIPPED, aiSegment, "Not evaluated"));
            }
        } else {
            checks.add(new CheckItem(CHECK_AI_FORGERY, STATUS_SKIPPED,
                    "AI score not stored on this earlier record.", "Re-run OCR to evaluate"));
        }

        // Parse legacy "| Tamper: ..." segment if present
        String tamperSegment = extractSegment(cleanExtras, "| Tamper:", null);
        if (!TextUtils.isEmpty(tamperSegment)) {
            String upperTamper = tamperSegment.toUpperCase(Locale.ROOT);
            if (upperTamper.startsWith("HIGH")) {
                checks.add(new CheckItem(CHECK_OFFLINE_TAMPER, STATUS_FAIL, tamperSegment, "Editing trace detected"));
            } else if (upperTamper.startsWith("MEDIUM")) {
                checks.add(new CheckItem(CHECK_OFFLINE_TAMPER, STATUS_WARN, tamperSegment, "Possible edit / compression anomaly"));
            } else {
                checks.add(new CheckItem(CHECK_OFFLINE_TAMPER, STATUS_PASS, tamperSegment, "Supports acceptance"));
            }
        } else {
            checks.add(new CheckItem(CHECK_OFFLINE_TAMPER, STATUS_SKIPPED,
                    "Offline metadata/ELA result not stored on this earlier record.", "Re-run OCR to evaluate"));
        }

        checks.add(new CheckItem(CHECK_QR_MATCH, STATUS_SKIPPED,
                "Historical record — QR comparison detail not stored.", "Not evaluated"));

        return new ExplanationReport(
                docType,
                normalizedFinal,
                confidenceScore,
                buildHeadline(normalizedFinal, checks),
                buildRecommendedAction(normalizedFinal),
                checks
        );
    }

    public static void showExplanationDialog(Context context, ExplanationReport report) {
        if (context == null || report == null) return;
        ScrollView scrollView = new ScrollView(context);
        int pad = dp(context, 12);
        scrollView.setPadding(pad, pad, pad, pad);
        scrollView.addView(createExplanationView(context, report));

        String dialogTitle = "ACCEPTED".equals(report.finalStatus)
                ? "Why This File Was Accepted"
                : ("NEEDS_MANUAL_REVIEW".equals(report.finalStatus)
                   ? "Why This File Needs Review"
                   : "Why This File Was Rejected");

        new AlertDialog.Builder(context)
                .setTitle(dialogTitle)
                .setView(scrollView)
                .setPositiveButton("Close", null)
                .show();
    }

    public static View createExplanationView(Context context, ExplanationReport report) {
        String bgHex;
        String borderHex;
        String accentHex;
        String sectionTitle;

        if ("ACCEPTED".equals(report.finalStatus)) {
            bgHex = "#F0FDF4";
            borderHex = "#BBF7D0";
            accentHex = "#166534";
            sectionTitle = "WHY ACCEPTED";
        } else if ("NEEDS_MANUAL_REVIEW".equals(report.finalStatus)) {
            bgHex = "#FFFBEB";
            borderHex = "#FDE68A";
            accentHex = "#92400E";
            sectionTitle = "WHY FLAGGED FOR REVIEW";
        } else {
            bgHex = "#FEF2F2";
            borderHex = "#FECACA";
            accentHex = "#991B1B";
            sectionTitle = "WHY REJECTED";
        }

        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(context, 12), dp(context, 12), dp(context, 12), dp(context, 12));
        card.setBackground(makeRoundedBox(context, Color.parseColor(bgHex), Color.parseColor(borderHex), 12, 1));

        // Top row: verdict heading + score badge
        LinearLayout headerRow = new LinearLayout(context);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView tvHeader = new TextView(context);
        tvHeader.setText(sectionTitle);
        tvHeader.setTextColor(Color.parseColor(accentHex));
        tvHeader.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        tvHeader.setTypeface(null, Typeface.BOLD);
        LinearLayout.LayoutParams headerLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        headerRow.addView(tvHeader, headerLp);

        TextView tvScore = new TextView(context);
        tvScore.setText(report.confidenceScore + "% confidence");
        tvScore.setTextColor(Color.parseColor(accentHex));
        tvScore.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        tvScore.setTypeface(null, Typeface.BOLD);
        tvScore.setPadding(dp(context, 8), dp(context, 3), dp(context, 8), dp(context, 3));
        tvScore.setBackground(makeRoundedBox(context, Color.WHITE, Color.parseColor(borderHex), 99, 1));
        headerRow.addView(tvScore);

        card.addView(headerRow);

        // One-line summary headline
        if (!TextUtils.isEmpty(report.headline)) {
            TextView tvHeadline = new TextView(context);
            tvHeadline.setText(report.headline);
            tvHeadline.setTextColor(Color.parseColor("#0F172A"));
            tvHeadline.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
            tvHeadline.setTypeface(null, Typeface.BOLD);
            LinearLayout.LayoutParams hlLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            hlLp.topMargin = dp(context, 6);
            hlLp.bottomMargin = dp(context, 10);
            card.addView(tvHeadline, hlLp);
        }

        // Individual check rows
        for (CheckItem item : report.checks) {
            card.addView(createCheckRow(context, item));
        }

        // Recommended next step
        if (!TextUtils.isEmpty(report.recommendedAction)) {
            TextView tvNext = new TextView(context);
            tvNext.setText("Next step: " + report.recommendedAction);
            tvNext.setTextColor(Color.parseColor("#334155"));
            tvNext.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            LinearLayout.LayoutParams nextLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            nextLp.topMargin = dp(context, 6);
            card.addView(tvNext, nextLp);
        }

        return card;
    }

    private static View createCheckRow(Context context, CheckItem item) {
        String badgeBg;
        String badgeFg;
        if (STATUS_PASS.equals(item.status)) {
            badgeBg = "#DCFCE7";
            badgeFg = "#166534";
        } else if (STATUS_WARN.equals(item.status)) {
            badgeBg = "#FEF3C7";
            badgeFg = "#92400E";
        } else if (STATUS_FAIL.equals(item.status)) {
            badgeBg = "#FEE2E2";
            badgeFg = "#991B1B";
        } else {
            badgeBg = "#F1F5F9";
            badgeFg = "#475569";
        }

        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(dp(context, 10), dp(context, 8), dp(context, 10), dp(context, 8));
        row.setBackground(makeRoundedBox(context, Color.WHITE, Color.parseColor("#E2E8F0"), 8, 1));
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowLp.bottomMargin = dp(context, 6);
        row.setLayoutParams(rowLp);

        LinearLayout topLine = new LinearLayout(context);
        topLine.setOrientation(LinearLayout.HORIZONTAL);
        topLine.setGravity(Gravity.CENTER_VERTICAL);

        TextView tvBadge = new TextView(context);
        tvBadge.setText(item.status);
        tvBadge.setTextColor(Color.parseColor(badgeFg));
        tvBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
        tvBadge.setTypeface(null, Typeface.BOLD);
        tvBadge.setPadding(dp(context, 7), dp(context, 2), dp(context, 7), dp(context, 2));
        tvBadge.setBackground(makeRoundedBox(context, Color.parseColor(badgeBg), Color.parseColor(badgeBg), 6, 0));
        topLine.addView(tvBadge);

        TextView tvTitle = new TextView(context);
        tvTitle.setText(item.title);
        tvTitle.setTextColor(Color.parseColor("#0F172A"));
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        tvTitle.setTypeface(null, Typeface.BOLD);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        titleLp.leftMargin = dp(context, 8);
        topLine.addView(tvTitle, titleLp);

        row.addView(topLine);

        if (!TextUtils.isEmpty(item.detail)) {
            TextView tvDetail = new TextView(context);
            tvDetail.setText(item.detail);
            tvDetail.setTextColor(Color.parseColor("#334155"));
            tvDetail.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            LinearLayout.LayoutParams detailLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            detailLp.topMargin = dp(context, 4);
            row.addView(tvDetail, detailLp);
        }

        if (!TextUtils.isEmpty(item.impact)) {
            TextView tvImpact = new TextView(context);
            tvImpact.setText("Impact: " + item.impact);
            tvImpact.setTextColor(Color.parseColor("#64748B"));
            tvImpact.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
            tvImpact.setTypeface(null, Typeface.ITALIC);
            LinearLayout.LayoutParams impactLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            impactLp.topMargin = dp(context, 2);
            row.addView(tvImpact, impactLp);
        }

        return row;
    }

    private static String buildHeadline(String finalStatus, List<CheckItem> checks) {
        List<String> failed = new ArrayList<>();
        List<String> warned = new ArrayList<>();
        int passed = 0;
        int skipped = 0;

        for (CheckItem item : checks) {
            if (STATUS_FAIL.equals(item.status)) {
                failed.add(item.title);
            } else if (STATUS_WARN.equals(item.status)) {
                warned.add(item.title);
            } else if (STATUS_PASS.equals(item.status)) {
                passed++;
            } else {
                skipped++;
            }
        }

        if ("REJECTED".equals(finalStatus)) {
            if (!failed.isEmpty()) {
                return "Rejected — " + failed.size()
                        + (failed.size() == 1 ? " critical check failed: " : " critical checks failed: ")
                        + TextUtils.join(", ", failed) + ".";
            }
            return "Rejected — document failed required verification checks.";
        }
        if ("NEEDS_MANUAL_REVIEW".equals(finalStatus)) {
            if (!warned.isEmpty()) {
                return "Manual review needed — flagged by " + TextUtils.join(", ", warned) + ".";
            }
            return "Manual review needed — borderline verification confidence.";
        }
        int evaluated = passed + failed.size() + warned.size();
        if (skipped > 0) {
            return "Accepted — passed " + passed + " of " + evaluated
                    + " evaluated checks (" + skipped + " skipped).";
        }
        return "Accepted — passed all " + passed + " integrity and format checks.";
    }

    private static String buildRecommendedAction(String finalStatus) {
        if ("REJECTED".equals(finalStatus)) {
            return "Upload an original, unaltered copy directly from the issuer or camera. Avoid screenshots or edited exports.";
        }
        if ("NEEDS_MANUAL_REVIEW".equals(finalStatus)) {
            return "Inspect the physical document carefully before approving, or re-scan in bright, even lighting.";
        }
        return "All available document checks passed — continue to face/liveness verification.";
    }

    private static String extractSegment(String text, String startToken, String endToken) {
        if (TextUtils.isEmpty(text)) return "";
        int start = text.indexOf(startToken);
        if (start < 0) return "";
        int contentStart = start + startToken.length();
        int end = (endToken != null) ? text.indexOf(endToken, contentStart) : -1;
        String slice = (end > contentStart) ? text.substring(contentStart, end) : text.substring(contentStart);
        return slice.trim();
    }

    private static String normalizeCheckStatus(String raw) {
        if (raw == null) return STATUS_SKIPPED;
        String upper = raw.toUpperCase(Locale.ROOT);
        if (STATUS_PASS.equals(upper)) return STATUS_PASS;
        if (STATUS_WARN.equals(upper)) return STATUS_WARN;
        if (STATUS_FAIL.equals(upper)) return STATUS_FAIL;
        return STATUS_SKIPPED;
    }

    private static String normalizeFinalStatus(String raw) {
        if (raw == null) return "REJECTED";
        String upper = raw.toUpperCase(Locale.ROOT);
        if (upper.contains("ACCEPT")) return "ACCEPTED";
        if (upper.contains("MANUAL") || upper.contains("REVIEW")) return "NEEDS_MANUAL_REVIEW";
        return "REJECTED";
    }

    private static String displayStatusTitle(String finalStatus) {
        if ("ACCEPTED".equals(finalStatus)) return "ACCEPTED";
        if ("NEEDS_MANUAL_REVIEW".equals(finalStatus)) return "MANUAL REVIEW";
        return "REJECTED";
    }

    private static String maskSensitiveDigits(String text) {
        if (TextUtils.isEmpty(text)) return "";
        Matcher vidMatcher = MASK_VID_PATTERN.matcher(text);
        StringBuffer vidSb = new StringBuffer();
        while (vidMatcher.find()) {
            vidMatcher.appendReplacement(vidSb, "XXXX XXXX XXXX " + vidMatcher.group(4));
        }
        vidMatcher.appendTail(vidSb);

        Matcher idMatcher = MASK_AADHAAR_PATTERN.matcher(vidSb.toString());
        StringBuffer idSb = new StringBuffer();
        while (idMatcher.find()) {
            idMatcher.appendReplacement(idSb, "XXXX XXXX " + idMatcher.group(4));
        }
        idMatcher.appendTail(idSb);
        return idSb.toString();
    }

    private static GradientDrawable makeRoundedBox(
            Context context, int fillColor, int strokeColor, int radiusDp, int strokeDp
    ) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fillColor);
        d.setCornerRadius(dp(context, radiusDp));
        if (strokeDp > 0) {
            d.setStroke(dp(context, strokeDp), strokeColor);
        }
        return d;
    }

    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}