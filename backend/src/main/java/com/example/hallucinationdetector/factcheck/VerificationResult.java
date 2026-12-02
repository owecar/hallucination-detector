package com.example.hallucinationdetector.factcheck;

public class VerificationResult {
    public final String bestSource;
    public final double score;
    private final String label;
    public final String explanation;

    public VerificationResult(String bestSource, double score, String label) {
        this(bestSource, score, label, "");
    }

    public VerificationResult(String bestSource, double score, String label, String explanation) {
        this.bestSource = bestSource;
        this.score = score;
        this.label = label;
        this.explanation = explanation;
    }

    public String label() { return label; }
}
