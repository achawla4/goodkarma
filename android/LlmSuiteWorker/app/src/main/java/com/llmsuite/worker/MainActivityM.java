package com.llmsuite.worker;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.BatteryManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.ProgressBar;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivityM extends Activity {
    private static final String PREFS = "llmsuite-worker-1m";
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());

    private EditText serverUrl;
    private TextView tokenView;
    private TextView taskView;
    private TextView logView;
    private SharedPreferences prefs;
    private JSONObject currentTask;
    private Button registerBtn;
    private Button heartbeatBtn;
    private Button requestBtn;
    private Button submitBtn;
    private Button inviteBtn;
    private TextView karmaView;
    private ProgressBar progressBar;
    private TextView progressLabel;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        setContentView(buildUi());
        refreshLabels();
    }

    private View buildUi() {
        float density = getResources().getDisplayMetrics().density;
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(0xFF121212);
        
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(40, 40, 40, 40);
        scroll.addView(root);

        TextView title = text("GoodKarmaLLM 1M", 28, true);
        title.setTextColor(Color.WHITE);
        root.addView(title);
        
        TextView subtitle = text("1M Parameter Distributed Training Engine", 14, false);
        subtitle.setTextColor(0xFF888888);
        root.addView(subtitle);

        // Spacing
        View divider = new View(this);
        divider.setMinimumHeight(4);
        root.addView(divider);

        // Karma Points Banner
        karmaView = text("Karma Balance: 0 pts 🌟", 18, true);
        karmaView.setTextColor(0xFF00E676); // Beautiful light green
        karmaView.setPadding(0, 16, 0, 8);
        root.addView(karmaView);

        // Goal Progress Indicator
        progressLabel = text("Goal Progress: 10% (Training 1M Parameter Model)", 13, true);
        progressLabel.setTextColor(0xFFE0E0E0);
        root.addView(progressLabel);

        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(100);
        progressBar.setProgress(10);
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.LOLLIPOP) {
            progressBar.setProgressTintList(android.content.res.ColorStateList.valueOf(0xFF00E676));
            progressBar.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(0xFF333333));
        }
        LinearLayout.LayoutParams progressParams = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            (int)(8 * density)
        );
        progressParams.setMargins(0, (int)(4 * density), 0, (int)(16 * density));
        progressBar.setLayoutParams(progressParams);
        root.addView(progressBar);

        serverUrl = new EditText(this);
        serverUrl.setSingleLine(true);
        serverUrl.setInputType(InputType.TYPE_TEXT_VARIATION_URI);
        // Default to port 5001 for 1M pipeline
        serverUrl.setText(prefs.getString("server_url", "http://10.0.2.2:5001"));
        serverUrl.setTextColor(Color.WHITE);
        serverUrl.setBackground(roundedRect(0xFF1E1E1E, 8));
        serverUrl.setPadding((int)(16 * density), (int)(12 * density), (int)(16 * density), (int)(12 * density));
        
        TextView urlLabel = label("Coordinator Backend URL (Port 5001)");
        urlLabel.setTextColor(0xFFBBBBBB);
        root.addView(urlLabel);
        
        LinearLayout.LayoutParams inputParams = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        );
        inputParams.setMargins(0, (int)(8 * density), 0, (int)(16 * density));
        serverUrl.setLayoutParams(inputParams);
        root.addView(serverUrl);

        tokenView = text("", 13, false);
        tokenView.setTextColor(0xFFCCCCCC);
        taskView = text("", 13, false);
        taskView.setTextColor(0xFFCCCCCC);
        root.addView(tokenView);
        root.addView(taskView);

        registerBtn = button("Register Device", this::registerDevice);
        heartbeatBtn = button("Send Heartbeat", this::sendHeartbeat);
        requestBtn = button("Request Task", this::requestTask);
        submitBtn = button("Run Measured Task + Submit", this::submitMeasuredResult);
        inviteBtn = button("Invite a Friend 🤝", this::inviteFriend);

        // Set vertical margins on buttons
        LinearLayout.LayoutParams btnParams = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        );
        btnParams.setMargins(0, (int)(12 * density), 0, 0);

        registerBtn.setLayoutParams(btnParams);
        heartbeatBtn.setLayoutParams(btnParams);
        requestBtn.setLayoutParams(btnParams);
        submitBtn.setLayoutParams(btnParams);
        inviteBtn.setLayoutParams(btnParams);

        root.addView(registerBtn);
        root.addView(heartbeatBtn);
        root.addView(requestBtn);
        root.addView(submitBtn);
        root.addView(inviteBtn);

        // Spacing
        View spacing = new View(this);
        spacing.setMinimumHeight((int)(20 * density));
        root.addView(spacing);

        TextView logLabel = label("System Log");
        logLabel.setTextColor(0xFFBBBBBB);
        root.addView(logLabel);
        
        logView = text("", 13, false);
        logView.setTextColor(0xFF00E676); // Green console style
        logView.setTypeface(Typeface.MONOSPACE);
        logView.setBackground(roundedRect(0xFF1E1E1E, 8));
        logView.setPadding((int)(16 * density), (int)(16 * density), (int)(16 * density), (int)(16 * density));
        
        LinearLayout.LayoutParams logParams = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        );
        logParams.setMargins(0, (int)(8 * density), 0, 0);
        logView.setLayoutParams(logParams);
        
        root.addView(logView);
        return scroll;
    }

    private TextView label(String value) {
        TextView view = text(value, 12, true);
        view.setPadding(0, 18, 0, 4);
        return view;
    }

    private TextView text(String value, int size, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        if (bold) {
            view.setTypeface(Typeface.DEFAULT_BOLD);
        }
        view.setPadding(0, 4, 0, 4);
        return view;
    }

    private Button button(String label, Runnable action) {
        Button button = new Button(this);
        button.setText(label);
        button.setAllCaps(false);
        button.setOnClickListener(v -> action.run());
        return button;
    }

    private void registerDevice() {
        saveServerUrl();
        runNetwork("register", () -> {
            JSONObject body = new JSONObject();
            body.put("name", "Lava Play Ultra");
            body.put("device_class", "B0");
            body.put("ram_mb", 6144);
            body.put("battery_mah", 5000);
            body.put("thermal_profile", "stable");
            body.put("runtime", "android-java-measured-cpu-1m");
            JSONObject response = client(null).post("/api/devices/register", body);
            updateProgress(response);
            prefs.edit()
                    .putString("device_id", response.getString("device_id"))
                    .putString("token", response.getString("token"))
                    .apply();
            log("registered " + response.getString("device_id"));
            refreshLabels();
        });
    }

    private void sendHeartbeat() {
        runNetwork("heartbeat", () -> {
            JSONObject body = new JSONObject();
            body.put("charging", isCharging());
            body.put("wifi", true);
            body.put("battery_percent", batteryPercent());
            body.put("thermal", thermalStatus());
            JSONObject response = client(token()).post("/api/devices/heartbeat", body);
            updateProgress(response);
            log("heartbeat accepted: " + response.optBoolean("accepted"));
            refreshLabels();
        });
    }

    private void requestTask() {
        runNetwork("task request", () -> {
            JSONObject response = client(token()).get("/api/tasks/next");
            updateProgress(response);
            currentTask = response.optJSONObject("task");
            if (currentTask == null) {
                log("no task available");
            } else {
                String taskId = currentTask.getString("task_id");
                log("assigned " + taskId);
                
                JSONObject payload = currentTask.optJSONObject("payload");
                if (payload != null) {
                    JSONObject weights = payload.optJSONObject("weights");
                    double bias = payload.optDouble("bias", 0.0);
                    JSONArray samples = payload.optJSONArray("samples");
                    
                    int weightsLen = weights != null ? weights.length() : 0;
                    int shardLen = samples != null ? samples.length() : 0;
                    
                    log(String.format(Locale.US, "Loaded: %d sparse weights, bias=%.4f, %d samples",
                            weightsLen, bias, shardLen));
                } else {
                    log("Warning: No task payload found!");
                }
            }
            refreshLabels();
        });
    }

    private void submitMeasuredResult() {
        if (currentTask == null) {
            log("request a task first");
            return;
        }
        runNetwork("submit", () -> {
            int batteryBefore = batteryPercent();
            String thermalBefore = thermalStatus();
            
            JSONObject payload = currentTask.optJSONObject("payload");
            if (payload == null) {
                log("Error: Task payload is missing!");
                return;
            }
            
            JSONObject weights = payload.optJSONObject("weights");
            double bias = payload.optDouble("bias", 0.0);
            JSONArray samples = payload.optJSONArray("samples");
            
            if (weights == null || samples == null) {
                log("Error: Weights or samples missing in task payload!");
                return;
            }
            
            int maxSteps = currentTask.optInt("max_steps", 2000);
            double lr = currentTask.optDouble("learning_rate", 0.01);
            int targetDurationMs = currentTask.optInt("target_duration_ms", 30_000);
            
            log("Running 1M model sparse training...");
            MeasuredWorkloadM.Result workload = MeasuredWorkloadM.run(
                    weights,
                    bias,
                    samples,
                    maxSteps,
                    lr,
                    targetDurationMs
            );
            
            int batteryAfter = batteryPercent();
            String thermalAfter = thermalStatus();

            JSONObject metrics = new JSONObject();
            metrics.put("steps", workload.steps);
            metrics.put("batch_size", workload.batchSize);
            metrics.put("samples_processed", workload.steps * workload.batchSize);
            metrics.put("elapsed_ms", workload.elapsedMs);
            metrics.put("target_duration_ms", targetDurationMs);
            metrics.put("task_profile", currentTask.optString("profile", "unknown"));
            metrics.put("samples_per_second", Double.parseDouble(String.format(Locale.US, "%.2f", workload.samplesPerSecond())));
            metrics.put("loss_before", Double.parseDouble(String.format(Locale.US, "%.6f", workload.lossBefore)));
            metrics.put("loss_after", Double.parseDouble(String.format(Locale.US, "%.6f", workload.lossAfter)));
            metrics.put("battery_before_percent", batteryBefore);
            metrics.put("battery_after_percent", batteryAfter);
            metrics.put("battery_delta_percent", batteryBefore - batteryAfter);
            metrics.put("thermal_before", thermalBefore);
            metrics.put("thermal_after", thermalAfter);
            metrics.put("runtime", "android-java-sparse-1m-training");

            JSONObject body = new JSONObject();
            body.put("metrics", metrics);
            body.put("update", workload.update);

            String taskId = currentTask.getString("task_id");
            JSONObject response = client(token()).post("/api/tasks/" + taskId + "/result", body);
            updateProgress(response);
            String status = response.optString("status");
            log(String.format(Locale.US, "Submitted %s for %s", status, taskId));
            if ("accepted".equals(status)) {
                int karma = prefs.getInt("karma_points", 0) + 100;
                prefs.edit().putInt("karma_points", karma).apply();
            }
            log(String.format(Locale.US, "Loss: %.4f -> %.4f in %d steps (%dms)", 
                    workload.lossBefore, workload.lossAfter, workload.steps, workload.elapsedMs));
            currentTask = null;
            refreshLabels();
        });
    }

    private ApiClient client(String token) {
        return new ApiClient(prefs.getString("server_url", "http://10.0.2.2:5001"), token);
    }

    private String token() {
        return prefs.getString("token", "");
    }

    private void saveServerUrl() {
        prefs.edit().putString("server_url", serverUrl.getText().toString()).apply();
    }

    private void updateProgress(JSONObject response) {
        if (response == null) return;
        int progress = response.optInt("goal_progress", -1);
        if (progress != -1) {
            prefs.edit().putInt("goal_progress", progress).apply();
        }
    }

    private void refreshLabels() {
        main.post(() -> {
            boolean registered = !token().isEmpty();
            boolean hasTask = currentTask != null;

            tokenView.setText("Device: " + prefs.getString("device_id", "not registered"));
            taskView.setText("Task: " + (currentTask == null ? "none" : currentTask.optString("task_id")));

            int karma = prefs.getInt("karma_points", 0);
            if (karmaView != null) {
                karmaView.setText(String.format(Locale.US, "Karma Balance: %d pts 🌟", karma));
            }

            int progress = prefs.getInt("goal_progress", 10);
            if (progressBar != null) {
                progressBar.setProgress(progress);
            }
            if (progressLabel != null) {
                progressLabel.setText(String.format(Locale.US, "Goal Progress: %d%% (Training 1M Parameter Model)", progress));
            }

            // Colors
            int greenColor = 0xFF2E7D32;
            int redColor = 0xFFC62828;

            styleButton(registerBtn, !registered ? greenColor : redColor, Color.WHITE);
            styleButton(heartbeatBtn, registered ? greenColor : redColor, Color.WHITE);
            styleButton(requestBtn, (registered && !hasTask) ? greenColor : redColor, Color.WHITE);
            styleButton(submitBtn, (registered && hasTask) ? greenColor : redColor, Color.WHITE);
            styleButton(inviteBtn, 0xFF1565C0, Color.WHITE);
        });
    }

    private void inviteFriend() {
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_SUBJECT, "Join GoodKarmaLLM 1M!");
        intent.putExtra(Intent.EXTRA_TEXT, "Hey! Help train the 1M parameter open-source AI model directly on your phone with GoodKarmaLLM 1M. Download the app and start earning karma: https://github.com/yourusername/GoodKarmaLLM");
        startActivity(Intent.createChooser(intent, "Share GoodKarmaLLM 1M via"));
    }

    private GradientDrawable roundedRect(int color, float radiusDp) {
        float density = getResources().getDisplayMetrics().density;
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(color);
        gd.setCornerRadius(radiusDp * density);
        return gd;
    }

    private void styleButton(Button btn, int color, int textColor) {
        if (btn == null) return;
        float density = getResources().getDisplayMetrics().density;
        btn.setBackground(roundedRect(color, 12));
        btn.setTextColor(textColor);
        btn.setPadding((int)(16 * density), (int)(14 * density), (int)(16 * density), (int)(14 * density));
    }

    private int batteryPercent() {
        Intent intent = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (intent == null) {
            return -1;
        }
        int level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
        if (level < 0 || scale <= 0) {
            return -1;
        }
        return Math.round(level * 100f / scale);
    }

    private boolean isCharging() {
        Intent intent = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (intent == null) {
            return false;
        }
        int status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
        return status == BatteryManager.BATTERY_STATUS_CHARGING
                || status == BatteryManager.BATTERY_STATUS_FULL;
    }

    private String thermalStatus() {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.Q) {
            return "unknown";
        }
        PowerManager powerManager = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (powerManager == null) {
            return "unknown";
        }
        switch (powerManager.getCurrentThermalStatus()) {
            case PowerManager.THERMAL_STATUS_NONE:
                return "none";
            case PowerManager.THERMAL_STATUS_LIGHT:
                return "light";
            case PowerManager.THERMAL_STATUS_MODERATE:
                return "moderate";
            case PowerManager.THERMAL_STATUS_SEVERE:
                return "severe";
            case PowerManager.THERMAL_STATUS_CRITICAL:
                return "critical";
            case PowerManager.THERMAL_STATUS_EMERGENCY:
                return "emergency";
            case PowerManager.THERMAL_STATUS_SHUTDOWN:
                return "shutdown";
            default:
                return "unknown";
        }
    }

    private void runNetwork(String actionName, NetworkAction action) {
        log("starting " + actionName);
        executor.execute(() -> {
            try {
                action.run();
            } catch (Exception e) {
                log(actionName + " failed: " + e.getMessage());
            }
        });
    }

    private void log(String message) {
        main.post(() -> {
            logView.append(message + "\n");
        });
    }

    @FunctionalInterface
    interface NetworkAction {
        void run() throws Exception;
    }
}
