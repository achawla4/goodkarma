package com.llmsuite.worker;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;

final class MeasuredWorkloadM {
    private MeasuredWorkloadM() {
    }

    static Result run(JSONObject weightsObj, double biasVal, JSONArray samplesArray, int maxSteps, double learningRate, int targetDurationMs) {
        int stepLimit = Math.max(10, Math.min(maxSteps, 100_000_000));
        long durationLimitNs = Math.max(1_000L, Math.min(targetDurationMs, 10 * 60 * 1000)) * 1_000_000L;
        
        // Parse sparse weights
        HashMap<Integer, Float> weights = new HashMap<>();
        Iterator<String> keys = weightsObj.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            try {
                weights.put(Integer.parseInt(key), (float) weightsObj.getDouble(key));
            } catch (JSONException e) {
                // ignore
            }
        }

        // Parse sparse samples
        int numSamples = samplesArray != null ? samplesArray.length() : 0;
        int[][] xIndices = new int[numSamples][];
        float[] yData = new float[numSamples];

        for (int s = 0; s < numSamples; s++) {
            try {
                JSONObject sample = samplesArray.getJSONObject(s);
                JSONArray idxArray = sample.getJSONArray("indices");
                yData[s] = (float) sample.getDouble("y");
                xIndices[s] = new int[idxArray.length()];
                for (int i = 0; i < idxArray.length(); i++) {
                    xIndices[s][i] = idxArray.getInt(i);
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
        float bias = (float) biasVal;

        HashMap<Integer, Float> gradientW = new HashMap<>();

        while (stepsCompleted < stepLimit && System.nanoTime() - startedNs < durationLimitNs) {
            gradientW.clear();
            float gradientB = 0f;
            double loss = 0.0;

            // Calculate predictions, gradients, and loss over the entire shard batch
            for (int s = 0; s < numSamples; s++) {
                float prediction = bias;
                for (int idx : xIndices[s]) {
                    prediction += weights.getOrDefault(idx, 0f);
                }
                
                float error = prediction - yData[s];
                loss += error * error;

                // Accumulate gradients
                gradientB += error;
                for (int idx : xIndices[s]) {
                    gradientW.put(idx, gradientW.getOrDefault(idx, 0f) + error);
                }
            }

            // Normalize loss and gradients
            if (numSamples > 0) {
                loss = loss / numSamples;
                gradientB = (2.0f * gradientB) / numSamples;
                for (Map.Entry<Integer, Float> entry : gradientW.entrySet()) {
                    gradientW.put(entry.getKey(), (2.0f * entry.getValue()) / numSamples);
                }
            }

            // Apply update rules
            bias -= lr * gradientB;
            for (Map.Entry<Integer, Float> entry : gradientW.entrySet()) {
                int idx = entry.getKey();
                float val = weights.getOrDefault(idx, 0f) - lr * entry.getValue();
                weights.put(idx, val);
            }

            lastLoss = loss;
            if (stepsCompleted == 0) {
                firstLoss = lastLoss;
            }
            stepsCompleted++;
        }

        long elapsedMs = Math.max(1L, (System.nanoTime() - startedNs) / 1_000_000L);
        
        // Output format: weights object and bias
        JSONObject updatedWeights = new JSONObject();
        for (Map.Entry<Integer, Float> entry : weights.entrySet()) {
            try {
                updatedWeights.put(entry.getKey().toString(), Double.parseDouble(String.format(Locale.US, "%.6f", entry.getValue())));
            } catch (JSONException ex) {
                throw new IllegalStateException("failed to encode workload weight", ex);
            }
        }
        
        JSONObject update = new JSONObject();
        try {
            update.put("weights", updatedWeights);
            update.put("bias", Double.parseDouble(String.format(Locale.US, "%.6f", bias)));
        } catch (JSONException ex) {
            throw new IllegalStateException("failed to encode workload update", ex);
        }

        return new Result(stepsCompleted, numSamples, elapsedMs, firstLoss, lastLoss, update);
    }

    static final class Result {
        final int steps;
        final int batchSize;
        final long elapsedMs;
        final double lossBefore;
        final double lossAfter;
        final JSONObject update;

        Result(int steps, int batchSize, long elapsedMs, double lossBefore, double lossAfter, JSONObject update) {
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
