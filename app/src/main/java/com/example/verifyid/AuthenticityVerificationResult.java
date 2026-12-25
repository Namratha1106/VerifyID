package com.example.verifyid;

import java.util.ArrayList;
import java.util.List;

public class AuthenticityVerificationResult {
    private static final String DEFAULT_SOURCE = "Official Registry / Authorized Source (Unavailable)";

    public enum Status {
        VERIFIED("Verified"),
        MISMATCH_FOUND("Mismatch Found"),
        NEEDS_MANUAL_REVIEW("Needs Manual Review"),
        UNABLE_TO_VERIFY("Unable to Verify");

        private final String displayName;

        Status(String displayName) {
            this.displayName = displayName;
        }

        public String getDisplayName() {
            return displayName;
        }
    }

    private Status status = Status.UNABLE_TO_VERIFY;
    private String verificationSource = DEFAULT_SOURCE;
    private boolean registryCheckPerformed = false;
    private boolean cryptographicallyVerified = false;
    private final List<String> evidenceList = new ArrayList<>();
    private final List<String> mismatchList = new ArrayList<>();

    public Status getStatus() {
        return status;
    }

    public void setStatus(Status status) {
        this.status = status != null ? status : Status.UNABLE_TO_VERIFY;
    }

    public String getVerificationSource() {
        return verificationSource;
    }

    public void setVerificationSource(String verificationSource) {
        if (verificationSource == null || verificationSource.trim().isEmpty()) {
            this.verificationSource = DEFAULT_SOURCE;
        } else {
            this.verificationSource = verificationSource.trim();
        }
    }

    public boolean isRegistryCheckPerformed() {
        return registryCheckPerformed;
    }

    public void setRegistryCheckPerformed(boolean registryCheckPerformed) {
        this.registryCheckPerformed = registryCheckPerformed;
    }

    public boolean isCryptographicallyVerified() {
        return cryptographicallyVerified;
    }

    public void setCryptographicallyVerified(boolean cryptographicallyVerified) {
        this.cryptographicallyVerified = cryptographicallyVerified;
    }

    public List<String> getEvidenceList() {
        return evidenceList;
    }

    public void addEvidence(String evidence) {
        if (evidence == null) {
            return;
        }
        String trimmed = evidence.trim();
        if (!trimmed.isEmpty()) {
            this.evidenceList.add(trimmed);
        }
    }

    public List<String> getMismatchList() {
        return mismatchList;
    }

    public void addMismatch(String mismatch) {
        if (mismatch == null) {
            return;
        }
        String trimmed = mismatch.trim();
        if (!trimmed.isEmpty()) {
            this.mismatchList.add(trimmed);
        }
    }

    public boolean hasMismatches() {
        return !mismatchList.isEmpty();
    }
}