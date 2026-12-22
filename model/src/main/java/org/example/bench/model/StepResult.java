package org.example.bench.model;

/** Raw result of one step of one repetition; {@code histogram} is a Base64 compressed HdrHistogram (microseconds). */
public record StepResult(int rate, int durationSeconds, StepMetrics metrics, String histogram) { }
