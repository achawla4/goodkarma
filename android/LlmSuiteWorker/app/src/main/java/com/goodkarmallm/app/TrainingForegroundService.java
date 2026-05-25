package com.goodkarmallm.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.BatteryManager;
import android.content.IntentFilter;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class TrainingForegroundService extends Service {
    private static final String PREFS = "llmsuite-worker-1m";
    private static final String CHANNEL_ID = "gkl2_training_channel";
    private static final int NOTIFICATION_ID = 8821;
    
    public static final String ACTION_START = "START";
    public static final String ACTION_STOP = "STOP";

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private boolean isRunning = false;
    private SharedPreferences prefs;
    private PowerManager.WakeLock wakeLock;

    private int tasksCompletedCount = 0;

    @Override
    public void onCreate() {
        super.onCreate();
        prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        createNotificationChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopTraining();
            return START_NOT_STICKY;
        }

        if (!isRunning) {
            isRunning = true;
            acquireWakeLock();
            startForeground(NOTIFICATION_ID, buildNotification("Initializing training engine..."));
            startTrainingLoop();
        }
        return START_STICKY;
    }

    private void startTrainingLoop() {
        executor.execute(() -> {
            while (isRunning) {
                try {
                    String serverUrl = prefs.getString("server_url", "http://10.0.2.2:5001");
                    String token = prefs.getString("token", "");
                    String deviceId = prefs.getString("device_id", "");
                    
                    ApiClient client = new ApiClient(serverUrl, token);
                    
                    // 1. Register if needed
                    if (token.isEmpty() || deviceId.isEmpty()) {
                        updateStatus("Registering device on server...", "", "", "");
                        JSONObject body = new JSONObject();
                        body.put("name", Build.MODEL);
                        body.put("device_class", "B0");
                        body.put("ram_mb", 6144);
                        body.put("battery_mah", 5000);
                        body.put("thermal_profile", "stable");
                        body.put("runtime", "android-java-measured-cpu-gkl2");
                        
                        JSONObject response = client.post("/api/devices/register", body);
                        deviceId = response.getString("device_id");
                        token = response.getString("token");
                        
                        prefs.edit()
                                .putString("device_id", deviceId)
                                .putString("token", token)
                                .apply();
                        client = new ApiClient(serverUrl, token);
                        updateProgress(response);
                    }
                    
                    // 2. Send heartbeat
                    updateStatus("Sending heartbeat...", "", "", "");
                    JSONObject hbBody = new JSONObject();
                    hbBody.put("charging", isCharging());
                    hbBody.put("wifi", true);
                    hbBody.put("battery_percent", batteryPercent());
                    hbBody.put("thermal", "stable");
                    JSONObject hbRes = client.post("/api/devices/heartbeat", hbBody);
                    updateProgress(hbRes);
                    
                    // 3. Lease next task
                    updateStatus("Requesting next task...", "", "", "");
                    JSONObject taskRes = client.get("/api/tasks/next");
                    updateProgress(taskRes);
                    
                    JSONObject task = taskRes.optJSONObject("task");
                    if (task == null) {
                        updateStatus("Idle (No tasks available)", "", "", "");
                        Thread.sleep(10000);
                        continue;
                    }
                    
                    String taskId = task.getString("task_id");
                    updateStatus("Training task " + taskId + "...", taskId, "", "");
                    
                    JSONObject payload = task.optJSONObject("payload");
                    if (payload == null) {
                        Thread.sleep(5000);
                        continue;
                    }
                    
                    JSONObject weights = payload.optJSONObject("weights");
                    double bias = payload.optDouble("bias", 0.0);
                    JSONArray samples = payload.optJSONArray("samples");
                    
                    if (weights == null || samples == null) {
                        Thread.sleep(5000);
                        continue;
                    }
                    
                    int maxSteps = task.optInt("max_steps", 2000);
                    double lr = task.optDouble("learning_rate", 0.01);
                    int targetDurationMs = task.optInt("target_duration_ms", 30_000);
                    
                    // Run sparse training workload
                    int batteryBefore = batteryPercent();
                    MeasuredWorkload.Result workload = MeasuredWorkload.run(
                            weights,
                            bias,
                            samples,
                            maxSteps,
                            lr,
                            targetDurationMs
                    );
                    int batteryAfter = batteryPercent();
                    
                    // Build metrics payload
                    JSONObject metrics = new JSONObject();
                    metrics.put("steps", workload.steps);
                    metrics.put("batch_size", workload.batchSize);
                    metrics.put("samples_processed", workload.steps * workload.batchSize);
                    metrics.put("elapsed_ms", workload.elapsedMs);
                    metrics.put("target_duration_ms", targetDurationMs);
                    metrics.put("task_profile", task.optString("profile", "unknown"));
                    metrics.put("samples_per_second", Double.parseDouble(String.format(Locale.US, "%.2f", workload.samplesPerSecond())));
                    metrics.put("loss_before", Double.parseDouble(String.format(Locale.US, "%.6f", workload.lossBefore)));
                    metrics.put("loss_after", Double.parseDouble(String.format(Locale.US, "%.6f", workload.lossAfter)));
                    metrics.put("battery_before_percent", batteryBefore);
                    metrics.put("battery_after_percent", batteryAfter);
                    metrics.put("battery_delta_percent", batteryBefore - batteryAfter);
                    metrics.put("runtime", "gkl2-background-training");
                    
                    JSONObject body = new JSONObject();
                    body.put("metrics", metrics);
                    body.put("update", workload.update);
                    
                    String lossStr = String.format(Locale.US, "%.4f -> %.4f", workload.lossBefore, workload.lossAfter);
                    String speedStr = String.format(Locale.US, "%.0f samples/s", workload.samplesPerSecond());
                    updateStatus("Submitting results...", taskId, lossStr, speedStr);
                    
                    // 4. Submit results
                    JSONObject response = client.post("/api/tasks/" + taskId + "/result", body);
                    updateProgress(response);
                    
                    if ("accepted".equals(response.optString("status"))) {
                        tasksCompletedCount++;
                        int karma = prefs.getInt("karma_points", 0) + 100;
                        prefs.edit().putInt("karma_points", karma).apply();
                    }
                    
                } catch (InterruptedException e) {
                    break;
                } catch (Exception e) {
                    updateStatus("Error: " + e.getMessage(), "", "", "");
                    try {
                        Thread.sleep(5000);
                    } catch (InterruptedException ie) {
                        break;
                    }
                }
            }
        });
    }

    private void stopTraining() {
        isRunning = false;
        executor.shutdownNow();
        releaseWakeLock();
        stopForeground(true);
        updateStatus("Stopped", "", "", "");
        stopSelf();
    }

    @Override
    public void onDestroy() {
        stopTraining();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    "GoodKarmaLLM v2 Background Service",
                    NotificationManager.IMPORTANCE_LOW
            );
            channel.setDescription("Shows training state of GKL2");
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) {
                manager.createNotificationChannel(channel);
            }
        }
    }

    private Notification buildNotification(String text) {
        Intent stopIntent = new Intent(this, TrainingForegroundService.class);
        stopIntent.setAction(ACTION_STOP);
        
        // Flag configuration for PendingIntent matching Android 12+ (SDK 31+) requirements
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        
        PendingIntent stopPendingIntent = PendingIntent.getService(this, 0, stopIntent, flags);

        Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder = new Notification.Builder(this, CHANNEL_ID);
        } else {
            builder = new Notification.Builder(this);
        }

        builder.setContentTitle("GoodKarmaLLMv2 Active")
                .setContentText(text)
                .setSmallIcon(android.R.drawable.stat_notify_sync)
                .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop Training", stopPendingIntent);

        return builder.build();
    }

    private void updateNotification(String text) {
        NotificationManager manager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager != null) {
            manager.notify(NOTIFICATION_ID, buildNotification(text));
        }
    }

    private void updateStatus(String statusMsg, String taskId, String loss, String speed) {
        updateNotification(statusMsg);
        prefs.edit()
                .putString("status_msg", statusMsg)
                .putString("last_task_id", taskId)
                .putString("last_loss", loss)
                .putString("last_speed", speed)
                .apply();
    }

    private void updateProgress(JSONObject response) {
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

    private void acquireWakeLock() {
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (pm != null) {
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "gkl2:training_wakelock");
            wakeLock.acquire(10 * 60 * 60 * 1000L); // Max 10 hours
        }
    }

    private void releaseWakeLock() {
        if (wakeLock != null && wakeLock.isHeld()) {
            wakeLock.release();
            wakeLock = null;
        }
    }

    private int batteryPercent() {
        Intent intent = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (intent == null) return -1;
        int level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
        if (level < 0 || scale <= 0) return -1;
        return Math.round(level * 100f / scale);
    }

    private boolean isCharging() {
        Intent intent = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (intent == null) return false;
        int status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
        return status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL;
    }
}
