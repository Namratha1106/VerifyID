package com.example.verifyid;

import androidx.annotation.NonNull;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.viewpager2.adapter.FragmentStateAdapter;

public class OnboardingPagerAdapter extends FragmentStateAdapter {

    public OnboardingPagerAdapter(@NonNull FragmentActivity fragmentActivity) {
        super(fragmentActivity);
    }

    @NonNull
    @Override
    public Fragment createFragment(int position) {
        switch (position) {
            case 0:
                return new OnboardingPage1Fragment();
            case 1:
                return new OnboardingPage2Fragment();
            case 2:
            default:
                return new OnboardingPage3Fragment();
        }
    }

    @Override
    public int getItemCount() {
        return 3;
    }
}
