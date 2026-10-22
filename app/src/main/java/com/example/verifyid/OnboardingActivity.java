package com.example.verifyid;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.viewpager2.widget.ViewPager2;

public class OnboardingActivity extends AppCompatActivity {

    private ViewPager2 viewPager;
    private View dot1;
    private View dot2;
    private View dot3;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_onboarding);

        View headerLayout = findViewById(R.id.headerLayout);
        if (headerLayout != null) {
            ViewCompat.setOnApplyWindowInsetsListener(headerLayout, (v, insets) -> {
                Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
                float density = getResources().getDisplayMetrics().density;
                int topInset = Math.max(systemBars.top, (int) (24 * density));
                int extraTopPadding = (int) (16 * density);
                v.setPadding((int) (20 * density), topInset + extraTopPadding, (int) (20 * density), (int) (12 * density));
                return insets;
            });
        }

        viewPager = findViewById(R.id.viewPager);
        dot1 = findViewById(R.id.dot1);
        dot2 = findViewById(R.id.dot2);
        dot3 = findViewById(R.id.dot3);
        Button btnContinue = findViewById(R.id.btnContinue);
        TextView tvSkip = findViewById(R.id.tvSkip);

        OnboardingPagerAdapter adapter = new OnboardingPagerAdapter(this);
        viewPager.setAdapter(adapter);

        viewPager.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
            @Override
            public void onPageSelected(int position) {
                super.onPageSelected(position);
                updatePageIndicators(position);
            }
        });

        btnContinue.setOnClickListener(v -> {
            int currentPos = viewPager.getCurrentItem();
            if (currentPos < adapter.getItemCount() - 1) {
                viewPager.setCurrentItem(currentPos + 1, true);
            } else {
                navigateToAuthentication();
            }
        });

        tvSkip.setOnClickListener(v -> navigateToAuthentication());
    }

    private void navigateToAuthentication() {
        Intent intent = new Intent(OnboardingActivity.this, AuthActivity.class);
        startActivity(intent);
        finish();
    }

    private void updatePageIndicators(int position) {
        float density = getResources().getDisplayMetrics().density;

        setDotStyle(dot1, position == 0, density);
        setDotStyle(dot2, position == 1, density);
        setDotStyle(dot3, position == 2, density);
    }

    private void setDotStyle(View dotView, boolean isActive, float density) {
        LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) dotView.getLayoutParams();
        if (isActive) {
            params.width = (int) (32 * density);
            dotView.setBackgroundResource(R.drawable.dot_active);
        } else {
            params.width = (int) (8 * density);
            dotView.setBackgroundResource(R.drawable.dot_inactive);
        }
        dotView.setLayoutParams(params);
    }
}
