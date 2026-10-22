package com.example.verifyid;

import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import java.util.List;

public class HistoryActivity extends AppCompatActivity {

    private DatabaseHelper dbHelper;
    private LinearLayout historyListLayout;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_history);

        dbHelper = new DatabaseHelper(this);

        View historyContainer = findViewById(R.id.historyContainer);
        if (historyContainer != null) {
            ViewCompat.setOnApplyWindowInsetsListener(historyContainer, (v, insets) -> {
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

        historyListLayout = findViewById(R.id.historyListLayout);
        populateHistoryRecords();
    }

    private void populateHistoryRecords() {
        if (historyListLayout == null) return;
        historyListLayout.removeAllViews();

        List<DatabaseHelper.HistoryRecord> records = dbHelper.getAllHistory();
        LayoutInflater inflater = LayoutInflater.from(this);

        for (DatabaseHelper.HistoryRecord record : records) {
            View itemView = inflater.inflate(R.layout.dialog_verification_report, historyListLayout, false);
            // We can dynamically add custom card views
            View cardView = createHistoryCardView(inflater, record);
            historyListLayout.addView(cardView);
        }
    }

    private View createHistoryCardView(LayoutInflater inflater, DatabaseHelper.HistoryRecord record) {
        View view = inflater.inflate(R.layout.activity_dashboard, historyListLayout, false);
        // Instead, build a clean card view programmatically or inflate a custom item layout
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_card_white);
        int p = (int) (16 * getResources().getDisplayMetrics().density);
        card.setPadding(p, p, p, p);

        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        params.bottomMargin = (int) (12 * getResources().getDisplayMetrics().density);
        card.setLayoutParams(params);

        TextView tvTitle = new TextView(this);
        tvTitle.setText(record.document);
        tvTitle.setTextSize(15);
        tvTitle.setTextColor(getResources().getColor(R.color.text_primary));
        tvTitle.setTypeface(null, Typeface.BOLD);

        TextView tvSub = new TextView(this);
        tvSub.setText("Score: " + record.score + " • " + record.date + " • Status: " + record.status);
        tvSub.setTextSize(12.5f);
        tvSub.setTextColor(getResources().getColor(R.color.text_secondary));

        card.addView(tvTitle);
        card.addView(tvSub);

        card.setOnClickListener(v -> {
            Intent intent = new Intent(HistoryActivity.this, VerificationReportActivity.class);
            intent.putExtra("DOCUMENT_NAME", record.document);
            intent.putExtra("SCORE", record.score);
            intent.putExtra("STATUS", record.status);
            startActivity(intent);
        });

        return card;
    }
}
