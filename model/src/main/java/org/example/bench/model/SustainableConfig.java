package org.example.bench.model;

/** Definition of "sustained rate": a step counts as sustained if all three conditions hold. */
public record SustainableConfig(double maxErrorRate, double maxP99OverheadMs, double minAchievedRatio) {

    public SustainableConfig {
        if (maxErrorRate <= 0) maxErrorRate = 0.001;
        if (maxP99OverheadMs <= 0) maxP99OverheadMs = 500;
        if (minAchievedRatio <= 0) minAchievedRatio = 0.95;
    }

    public static SustainableConfig defaults() {
        return new SustainableConfig(0, 0, 0);
    }
}
