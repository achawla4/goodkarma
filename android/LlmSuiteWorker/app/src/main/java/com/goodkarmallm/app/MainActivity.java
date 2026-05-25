package com.goodkarmallm.app;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.ProgressBar;
import android.widget.Toast;
import org.json.JSONObject;

import java.util.Locale;

public class MainActivity extends Activity {
    private static final String PREFS = "llmsuite-worker-1m";
    private final Handler main = new Handler(Looper.getMainLooper());

    private EditText serverUrl;
    private TextView tokenView;
    private TextView statusView;
    private SharedPreferences prefs;
    private Button startBtn;
    private Button stopBtn;
    private Button registerBtn;
    private Button heartbeatBtn;
    private Button inviteBtn;
    private TextView karmaView;
    private ProgressBar progressBar;
    private TextView progressLabel;

    private TextView taskInfoView;
    private TextView lossView;
    private TextView speedView;
    private TextView deviceCountView;
    private TextView completedTasksView;
    private TextView totalSamplesView;
    
    private final Runnable statusRefresher = new Runnable() {
        @Override
        public void run() {
            refreshLabels();
            main.postDelayed(this, 2000); // refresh every 2 seconds
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        setContentView(buildUi());
    }

    @Override
    protected void onResume() {
        super.onResume();
        main.post(statusRefresher);
    }

    @Override
    protected void onPause() {
        super.onPause();
        main.removeCallbacks(statusRefresher);
    }

    private View buildUi() {
        float density = getResources().getDisplayMetrics().density;
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(0xFF121212);
        
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(40, 40, 40, 40);
        scroll.addView(root);

        TextView title = text("GoodKarmaLLMv2", 28, true);
        title.setTextColor(Color.WHITE);
        root.addView(title);
        
        TextView subtitle = text("Federated Learning Engine (GKL2)", 14, false);
        subtitle.setTextColor(0xFF888888);
        root.addView(subtitle);

        // Divider
        View divider = new View(this);
        divider.setMinimumHeight(4);
        root.addView(divider);

        // Karma Points Banner
        karmaView = text("Karma Balance: 0 pts 🌟", 18, true);
        karmaView.setTextColor(0xFF00E676);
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

        // Live Dashboard Card
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(roundedRect(0xFF1E1E1E, 12));
        card.setPadding((int)(16 * density), (int)(16 * density), (int)(16 * density), (int)(16 * density));
        
        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        );
        cardParams.setMargins(0, 0, 0, (int)(16 * density));
        card.setLayoutParams(cardParams);
        
        TextView sectionTitle = text("Live Dashboard Stats", 15, true);
        sectionTitle.setTextColor(Color.WHITE);
        card.addView(sectionTitle);
        
        statusView = text("Status: Idle", 13, false);
        statusView.setTextColor(0xFF00E676);
        card.addView(statusView);
        
        taskInfoView = text("Current Task: None", 13, false);
        taskInfoView.setTextColor(0xFFCCCCCC);
        card.addView(taskInfoView);
        
        lossView = text("Last Loss Delta: -", 13, false);
        lossView.setTextColor(0xFFCCCCCC);
        card.addView(lossView);
        
        speedView = text("Last Training Speed: -", 13, false);
        speedView.setTextColor(0xFFCCCCCC);
        card.addView(speedView);
        
        View hr = new View(this);
        hr.setBackgroundColor(0xFF333333);
        LinearLayout.LayoutParams hrParams = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            (int)(1 * density)
        );
        hrParams.setMargins(0, (int)(8 * density), 0, (int)(8 * density));
        hr.setLayoutParams(hrParams);
        card.addView(hr);
        
        deviceCountView = text("Active Devices in Mesh: -", 13, false);
        deviceCountView.setTextColor(0xFFBBBBBB);
        card.addView(deviceCountView);
        
        completedTasksView = text("Total Completed Tasks: -", 13, false);
        completedTasksView.setTextColor(0xFFBBBBBB);
        card.addView(completedTasksView);
        
        totalSamplesView = text("Total Samples Trained: -", 13, false);
        totalSamplesView.setTextColor(0xFFBBBBBB);
        card.addView(totalSamplesView);
        
        root.addView(card);

        serverUrl = new EditText(this);
        serverUrl.setSingleLine(true);
        serverUrl.setInputType(InputType.TYPE_TEXT_VARIATION_URI);
        serverUrl.setText(prefs.getString("server_url", "http://10.0.2.2:5001"));
        serverUrl.setTextColor(Color.WHITE);
        serverUrl.setBackground(roundedRect(0xFF1E1E1E, 8));
        serverUrl.setPadding((int)(16 * density), (int)(12 * density), (int)(16 * density), (int)(12 * density));
        
        TextView urlLabel = label("Coordinator Backend URL");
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
        root.addView(tokenView);

        startBtn = button("Start Background Training", this::startService);
        stopBtn = button("Stop Training Service", this::stopService);
        registerBtn = button("Register Device", this::registerDevice);
        heartbeatBtn = button("Send Heartbeat", this::sendHeartbeat);
        inviteBtn = button("Invite a Friend 🤝", this::inviteFriend);

        LinearLayout.LayoutParams btnParams = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        );
        btnParams.setMargins(0, (int)(12 * density), 0, 0);

        startBtn.setLayoutParams(btnParams);
        stopBtn.setLayoutParams(btnParams);
        registerBtn.setLayoutParams(btnParams);
        heartbeatBtn.setLayoutParams(btnParams);
        inviteBtn.setLayoutParams(btnParams);

        root.addView(startBtn);
        root.addView(stopBtn);
        root.addView(registerBtn);
        root.addView(heartbeatBtn);
        root.addView(inviteBtn);

        // Branding footer
        View spacing = new View(this);
        spacing.setMinimumHeight((int)(40 * density));
        root.addView(spacing);

        TextView footer = text("Research Enlightenment And Life Institute, Gurugram", 12, true);
        footer.setTextColor(0xFF888888);
        footer.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        footer.setPadding(0, 20, 0, 20);
        root.addView(footer);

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

    private void startService() {
        prefs.edit().putString("server_url", serverUrl.getText().toString()).apply();
        Intent intent = new Intent(this, TrainingForegroundService.class);
        intent.setAction(TrainingForegroundService.ACTION_START);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent);
        } else {
            startService(intent);
        }
        refreshLabels();
    }

    private void stopService() {
        Intent intent = new Intent(this, TrainingForegroundService.class);
        intent.setAction(TrainingForegroundService.ACTION_STOP);
        startService(intent);
        refreshLabels();
    }

    private void refreshLabels() {
        boolean registered = !prefs.getString("token", "").isEmpty();
        tokenView.setText("Device ID: " + prefs.getString("device_id", "not registered"));
        
        int karma = prefs.getInt("karma_points", 0);
        karmaView.setText(String.format(Locale.US, "Karma Balance: %d pts 🌟", karma));

        int progress = prefs.getInt("goal_progress", 10);
        progressBar.setProgress(progress);
        progressLabel.setText(String.format(Locale.US, "Goal Progress: %d%% (Training 1M Parameter Model)", progress));

        statusView.setText("Service Status: " + prefs.getString("status_msg", "Stopped"));
        
        String lastTaskId = prefs.getString("last_task_id", "");
        taskInfoView.setText("Current Task: " + (lastTaskId.isEmpty() ? "None" : lastTaskId));
        
        String lossVal = prefs.getString("last_loss", "");
        lossView.setText("Last Loss Delta: " + (lossVal.isEmpty() ? "-" : lossVal));
        
        String speedVal = prefs.getString("last_speed", "");
        speedView.setText("Last Training Speed: " + (speedVal.isEmpty() ? "-" : speedVal));
        
        int devCount = prefs.getInt("device_count", 0);
        deviceCountView.setText(String.format(Locale.US, "Active Devices in Mesh: %d", devCount));
        
        int complTasks = prefs.getInt("completed_tasks", 0);
        completedTasksView.setText(String.format(Locale.US, "Total Completed Tasks: %d", complTasks));
        
        int totalS = prefs.getInt("total_samples", 0);
        totalSamplesView.setText(String.format(Locale.US, "Total Samples Trained: %,d", totalS));

        styleButton(startBtn, 0xFF2E7D32, Color.WHITE); // Deep green
        styleButton(stopBtn, 0xFFC62828, Color.WHITE);  // Deep red
        styleButton(registerBtn, 0xFFE65100, Color.WHITE); // Deep Orange
        styleButton(heartbeatBtn, 0xFF006064, Color.WHITE); // Dark Teal
        styleButton(inviteBtn, 0xFF1565C0, Color.WHITE); // Deep blue
    }

    private void styleButton(Button btn, int color, int textColor) {
        if (btn == null) return;
        float density = getResources().getDisplayMetrics().density;
        btn.setBackground(roundedRect(color, 12));
        btn.setTextColor(textColor);
        btn.setPadding((int)(16 * density), (int)(14 * density), (int)(16 * density), (int)(14 * density));
    }

    private GradientDrawable roundedRect(int color, float radiusDp) {
        float density = getResources().getDisplayMetrics().density;
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(color);
        gd.setCornerRadius(radiusDp * density);
        return gd;
    }

    private void registerDevice() {
        final String url = serverUrl.getText().toString();
        prefs.edit().putString("server_url", url).apply();
        
        new Thread(() -> {
            try {
                ApiClient client = new ApiClient(url, "");
                JSONObject body = new JSONObject();
                body.put("name", Build.MODEL);
                body.put("device_class", "B0");
                body.put("ram_mb", 6144);
                body.put("battery_mah", 5000);
                body.put("thermal_profile", "stable");
                body.put("runtime", "android-java-measured-cpu-gkl2");
                
                JSONObject response = client.post("/api/devices/register", body);
                final String deviceId = response.getString("device_id");
                final String token = response.getString("token");
                
                prefs.edit()
                        .putString("device_id", deviceId)
                        .putString("token", token)
                        .apply();
                        
                saveStats(response);
                
                main.post(() -> {
                    Toast.makeText(MainActivity.this, "Registered successfully!", Toast.LENGTH_SHORT).show();
                    refreshLabels();
                });
            } catch (Exception e) {
                final String errMsg = e.getMessage();
                main.post(() -> {
                    Toast.makeText(MainActivity.this, "Registration failed: " + errMsg, Toast.LENGTH_LONG).show();
                });
            }
        }).start();
    }

    private void sendHeartbeat() {
        final String url = serverUrl.getText().toString();
        final String token = prefs.getString("token", "");
        if (token.isEmpty()) {
            Toast.makeText(this, "Please register first!", Toast.LENGTH_SHORT).show();
            return;
        }
        
        new Thread(() -> {
            try {
                ApiClient client = new ApiClient(url, token);
                JSONObject body = new JSONObject();
                body.put("charging", false);
                body.put("wifi", true);
                body.put("battery_percent", 100);
                body.put("thermal", "stable");
                
                JSONObject response = client.post("/api/devices/heartbeat", body);
                
                saveStats(response);
                
                main.post(() -> {
                    Toast.makeText(MainActivity.this, "Heartbeat sent successfully!", Toast.LENGTH_SHORT).show();
                    refreshLabels();
                });
            } catch (Exception e) {
                final String errMsg = e.getMessage();
                main.post(() -> {
                    Toast.makeText(MainActivity.this, "Heartbeat failed: " + errMsg, Toast.LENGTH_LONG).show();
                });
            }
        }).start();
    }

    private void saveStats(JSONObject response) {
        if (response == null) return;
        SharedPreferences.Editor editor = prefs.edit();
        
        int progress = response.optInt("goal_progress", -1);
        if (progress != -1) {
            editor.putInt("goal_progress", progress);
        }
        
        int deviceCount = response.optInt("device_count", -1);
        if (deviceCount != -1) {
            editor.putInt("device_count", deviceCount);
        }
        
        int completedTasks = response.optInt("completed_tasks", -1);
        if (completedTasks != -1) {
            editor.putInt("completed_tasks", completedTasks);
        }
        
        int totalSamples = response.optInt("total_samples", -1);
        if (totalSamples != -1) {
            editor.putInt("total_samples", totalSamples);
        }
        
        editor.apply();
    }

    private void inviteFriend() {
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_SUBJECT, "Join GoodKarmaLLM!");
        intent.putExtra(Intent.EXTRA_TEXT, "Hey! Help train the 1M parameter open-source AI model directly on your phone with GoodKarmaLLM. Download the app and start earning karma: https://github.com/yourusername/GoodKarmaLLM");
        startActivity(Intent.createChooser(intent, "Share GoodKarmaLLM via"));
    }
}
