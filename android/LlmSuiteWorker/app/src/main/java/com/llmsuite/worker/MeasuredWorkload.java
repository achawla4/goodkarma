package com.llmsuite.worker;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.Locale;

final class MeasuredWorkload {
    private MeasuredWorkload() {
    }

    static Result run(JSONArray weightsArray, double biasVal, JSONArray shardDataArray, int maxSteps, double learningRate, int targetDurationMs) {
        int stepLimit = Math.max(10, Math.min(maxSteps, 100_000_000));
        long durationLimitNs = Math.max(1_000L, Math.min(targetDurationMs, 10 * 60 * 1000)) * 1_000_000L;
        
        int numParameters = 1024;
        float[] weights = new float[numParameters];
        float bias = (float) biasVal;

        // Parse weights
        for (int i = 0; i < numParameters; i++) {
            weights[i] = (float) weightsArray.optDouble(i, 0.0);
        }

        // Parse shard data
        int numSamples = shardDataArray != null ? shardDataArray.length() : 0;
        float[][] xData = new float[numSamples][numParameters];
        float[] yData = new float[numSamples];

        for (int s = 0; s < numSamples; s++) {
            try {
                JSONObject sample = shardDataArray.getJSONObject(s);
                JSONArray xArray = sample.getJSONArray("x");
                yData[s] = (float) sample.getDouble("y");
                for (int i = 0; i < numParameters; i++) {
                    xData[s][i] = (float) xArray.getDouble(i);
                }
            } catch (JSONException e) {
                throw new IllegalStateException("Failed to parse training sample", e);
            }
        }

        long startedNs = System.nanoTime();
        double firstLoss = 0.0;
        double lastLoss = 0.0;
        float lr = (float) learningRate;
        int stepsCompleted = 0;

        while (stepsCompleted < stepLimit && System.nanoTime() - startedNs < durationLimitNs) {
            float[] gradientW = new float[numParameters];
            float gradientB = 0f;
            double loss = 0.0;

            // Calculate predictions, gradients, and loss over the entire shard batch
            for (int s = 0; s < numSamples; s++) {
                float prediction = bias;
                for (int i = 0; i < numParameters; i++) {
                    prediction += xData[s][i] * weights[i];
                }
                
                float error = prediction - yData[s];
                loss += error * error;

                // Accumulate gradients
                gradientB += error;
                for (int i = 0; i < numParameters; i++) {
                    gradientW[i] += error * xData[s][i];
                }
            }

            // Normalize loss and gradients
            if (numSamples > 0) {
                loss = loss / numSamples;
                gradientB = (2.0f * gradientB) / numSamples;
                for (int i = 0; i < numParameters; i++) {
                    gradientW[i] = (2.0f * gradientW[i]) / numSamples;
                }
            }

            // Apply update rules
            bias -= lr * gradientB;
            for (int i = 0; i < numParameters; i++) {
                weights[i] -= lr * gradientW[i];
            }

            lastLoss = loss;
            if (stepsCompleted == 0) {
                firstLoss = lastLoss;
            }
            stepsCompleted++;
        }

        long elapsedMs = Math.max(1L, (System.nanoTime() - startedNs) / 1_000_000L);
        
        // Output format: weights (1024 floats) followed by bias (1 float) = 1025 elements in total
        JSONArray update = new JSONArray();
        for (int i = 0; i < numParameters; i++) {
            try {
                update.put(Double.parseDouble(String.format(Locale.US, "%.6f", weights[i])));
            } catch (JSONException ex) {
                throw new IllegalStateException("failed to encode workload weight", ex);
            }
        }
        try {
            update.put(Double.parseDouble(String.format(Locale.US, "%.6f", bias)));
        } catch (JSONException ex) {
            throw new IllegalStateException("failed to encode workload bias", ex);
        }

        return new Result(stepsCompleted, numSamples, elapsedMs, firstLoss, lastLoss, update);
    }

    static final class Result {
        final int steps;
        final int batchSize;
        final long elapsedMs;
        final double lossBefore;
        final double lossAfter;
        final JSONArray update;

        Result(int steps, int batchSize, long elapsedMs, double lossBefore, double lossAfter, JSONArray update) {
            this.steps = steps;
            this.batchSize = batchSize;
            this.elapsedMs = elapsedMs;
            this.lossBefore = lossBefore;
            this.lossAfter = lossAfter;
            this.update = update;
        }

        double samplesPerSecond() {
            if (elapsedMs == 0) return 0.0;
            return (steps * batchSize * 1000.0) / elapsedMs;
        }
    }
}
