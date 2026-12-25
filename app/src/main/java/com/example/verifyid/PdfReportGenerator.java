package com.example.verifyid;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.pdf.PdfDocument;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.text.TextUtils;
import android.util.Log;

import androidx.core.content.FileProvider;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

public class PdfReportGenerator {
    private static final String TAG = "PdfReportGenerator";

    public static Uri generatePdfReport(
            Context context,
            String docName,
            int trustScore,
            String status,
            String riskClassification,
            int riskScore,
            String verificationSource,
            String forgeryFindings,
            String xaiContributions,
            String xaiRecommendations
    ) {
        PdfDocument pdfDocument = new PdfDocument();
        try {
            int pageWidth = 595;
            int pageHeight = 842;
            int margin = 40;
            int contentWidth = pageWidth - (margin * 2);

            Paint titlePaint = new Paint();
            titlePaint.setColor(Color.parseColor("#0F172A"));
            titlePaint.setTextSize(20f);
            titlePaint.setFakeBoldText(true);

            Paint subtitlePaint = new Paint();
            subtitlePaint.setColor(Color.parseColor("#475569"));
            subtitlePaint.setTextSize(11f);

            Paint headingPaint = new Paint();
            headingPaint.setColor(Color.parseColor("#1E3A8A"));
            headingPaint.setTextSize(13f);
            headingPaint.setFakeBoldText(true);

            Paint bodyPaint = new Paint();
            bodyPaint.setColor(Color.parseColor("#1E293B"));
            bodyPaint.setTextSize(10.5f);

            Paint linePaint = new Paint();
            linePaint.setColor(Color.parseColor("#CBD5E1"));
            linePaint.setStrokeWidth(1f);

            int pageNumber = 1;
            PdfDocument.PageInfo pageInfo = new PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create();
            PdfDocument.Page page = pdfDocument.startPage(pageInfo);
            Canvas canvas = page.getCanvas();
            int y = 55;

            canvas.drawText("VeriShield AI Verification Report", margin, y, titlePaint);
            y += 20;
            canvas.drawText("Generated: " + DateFormat.getDateTimeInstance().format(new Date()), margin, y, subtitlePaint);
            y += 14;
            canvas.drawLine(margin, y, pageWidth - margin, y, linePaint);
            y += 24;

            String[] summaryLines = new String[]{
                    "Document Type: " + (TextUtils.isEmpty(docName) ? "Document" : docName),
                    "Overall Status: " + status,
                    "AI Trust Score: " + trustScore + " / 100  (Risk Score: " + riskScore + " - " + riskClassification + ")",
                    "Verification Source: " + verificationSource
            };

            for (String line : summaryLines) {
                for (String wrapped : wrapText(line, bodyPaint, contentWidth)) {
                    canvas.drawText(wrapped, margin, y, bodyPaint);
                    y += 16;
                }
            }
            y += 12;

            y = drawSection(pdfDocument, pageWidth, pageHeight, margin, contentWidth, headingPaint, bodyPaint, linePaint,
                    new CanvasHolder(page, canvas, pageNumber, y),
                    "1. Forensic & Metadata Findings",
                    TextUtils.isEmpty(forgeryFindings) ? "No forensic findings available." : forgeryFindings,
                    out -> { /* handled via holder */ });

            // Re-fetch current page from holder via helper
            CanvasHolder holder = new CanvasHolder(page, canvas, pageNumber, 55);
            pdfDocument.finishPage(page);

            // Rebuild cleanly with single shared CanvasHolder across all sections
            pdfDocument.close();
            pdfDocument = new PdfDocument();
            holder = new CanvasHolder(null, null, 0, 0);
            startNewPage(pdfDocument, pageWidth, pageHeight, holder);

            holder.canvas.drawText("VeriShield AI Verification Report", margin, holder.y, titlePaint);
            holder.y += 20;
            holder.canvas.drawText("Generated: " + DateFormat.getDateTimeInstance().format(new Date()), margin, holder.y, subtitlePaint);
            holder.y += 14;
            holder.canvas.drawLine(margin, holder.y, pageWidth - margin, holder.y, linePaint);
            holder.y += 24;

            for (String line : summaryLines) {
                for (String wrapped : wrapText(line, bodyPaint, contentWidth)) {
                    ensureSpace(pdfDocument, pageWidth, pageHeight, margin, holder, 18);
                    holder.canvas.drawText(wrapped, margin, holder.y, bodyPaint);
                    holder.y += 16;
                }
            }
            holder.y += 14;

            writeSection(pdfDocument, pageWidth, pageHeight, margin, contentWidth, headingPaint, bodyPaint, linePaint, holder,
                    "1. AI Forensic & Metadata Analysis",
                    TextUtils.isEmpty(forgeryFindings) ? "No forensic findings recorded." : forgeryFindings);

            writeSection(pdfDocument, pageWidth, pageHeight, margin, contentWidth, headingPaint, bodyPaint, linePaint, holder,
                    "2. Explainable AI (XAI) Breakdown",
                    TextUtils.isEmpty(xaiContributions) ? "No XAI breakdown recorded." : xaiContributions);

            writeSection(pdfDocument, pageWidth, pageHeight, margin, contentWidth, headingPaint, bodyPaint, linePaint, holder,
                    "3. Compliance Recommendations",
                    TextUtils.isEmpty(xaiRecommendations) ? "No additional recommendations." : xaiRecommendations);

            if (holder.page != null) {
                pdfDocument.finishPage(holder.page);
            }

            String fileName = "VerifyID_Report_" + System.currentTimeMillis() + ".pdf";
            File cacheFile = new File(context.getCacheDir(), fileName);
            try (FileOutputStream fos = new FileOutputStream(cacheFile)) {
                pdfDocument.writeTo(fos);
                fos.flush();
            }

            saveCopyToPublicDownloads(context, cacheFile, fileName);

            return FileProvider.getUriForFile(context, context.getPackageName() + ".fileprovider", cacheFile);
        } catch (Exception e) {
            Log.e(TAG, "Error generating PDF report: " + e.getMessage(), e);
            return null;
        } finally {
            pdfDocument.close();
        }
    }

    private static class CanvasHolder {
        PdfDocument.Page page;
        Canvas canvas;
        int pageNumber;
        int y;

        CanvasHolder(PdfDocument.Page page, Canvas canvas, int pageNumber, int y) {
            this.page = page;
            this.canvas = canvas;
            this.pageNumber = pageNumber;
            this.y = y;
        }
    }

    private static void startNewPage(PdfDocument doc, int pageWidth, int pageHeight, CanvasHolder holder) {
        if (holder.page != null) {
            doc.finishPage(holder.page);
        }
        holder.pageNumber++;
        PdfDocument.PageInfo info = new PdfDocument.PageInfo.Builder(pageWidth, pageHeight, holder.pageNumber).create();
        holder.page = doc.startPage(info);
        holder.canvas = holder.page.getCanvas();
        holder.y = 55;
    }

    private static void ensureSpace(PdfDocument doc, int pageWidth, int pageHeight, int margin, CanvasHolder holder, int neededHeight) {
        if (holder.y + neededHeight > pageHeight - margin) {
            startNewPage(doc, pageWidth, pageHeight, holder);
        }
    }

    private static void writeSection(
            PdfDocument doc, int pageWidth, int pageHeight, int margin, int contentWidth,
            Paint headingPaint, Paint bodyPaint, Paint linePaint, CanvasHolder holder,
            String title, String content
    ) {
        ensureSpace(doc, pageWidth, pageHeight, margin, holder, 40);
        holder.canvas.drawText(title, margin, holder.y, headingPaint);
        holder.y += 8;
        holder.canvas.drawLine(margin, holder.y, pageWidth - margin, holder.y, linePaint);
        holder.y += 18;

        String[] paragraphs = content.split("\n");
        for (String para : paragraphs) {
            if (TextUtils.isEmpty(para.trim())) {
                holder.y += 8;
                continue;
            }
            for (String wrapped : wrapText(para, bodyPaint, contentWidth)) {
                ensureSpace(doc, pageWidth, pageHeight, margin, holder, 16);
                holder.canvas.drawText(wrapped, margin, holder.y, bodyPaint);
                holder.y += 15;
            }
        }
        holder.y += 14;
    }

    private static int drawSection(
            PdfDocument doc, int pageWidth, int pageHeight, int margin, int contentWidth,
            Paint headingPaint, Paint bodyPaint, Paint linePaint, CanvasHolder holder,
            String title, String content, java.util.function.Consumer<CanvasHolder> callback
    ) {
        writeSection(doc, pageWidth, pageHeight, margin, contentWidth, headingPaint, bodyPaint, linePaint, holder, title, content);
        return holder.y;
    }

    private static List<String> wrapText(String text, Paint paint, int maxWidth) {
        List<String> lines = new ArrayList<>();
        String[] words = text.split("\\s+");
        StringBuilder current = new StringBuilder();
        for (String word : words) {
            String candidate = current.length() == 0 ? word : current + " " + word;
            if (paint.measureText(candidate) <= maxWidth) {
                current = new StringBuilder(candidate);
            } else {
                if (current.length() > 0) {
                    lines.add(current.toString());
                }
                current = new StringBuilder(word);
            }
        }
        if (current.length() > 0) {
            lines.add(current.toString());
        }
        return lines;
    }

    private static void saveCopyToPublicDownloads(Context context, File sourcePdf, String fileName) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ContentValues values = new ContentValues();
                values.put(MediaStore.Downloads.DISPLAY_NAME, fileName);
                values.put(MediaStore.Downloads.MIME_TYPE, "application/pdf");
                values.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);

                ContentResolver resolver = context.getContentResolver();
                Uri downloadUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
                if (downloadUri != null) {
                    try (FileInputStream fis = new FileInputStream(sourcePdf);
                         OutputStream os = resolver.openOutputStream(downloadUri)) {
                        if (os != null) {
                            byte[] buf = new byte[4096];
                            int len;
                            while ((len = fis.read(buf)) != -1) {
                                os.write(buf, 0, len);
                            }
                            os.flush();
                        }
                    }
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Could not copy PDF to public Downloads: " + e.getMessage());
        }
    }
}