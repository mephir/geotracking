package org.geotracking;

import android.app.*;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.location.*;
import android.os.*;
import java.io.File;
import java.io.IOException;
import org.json.JSONException;

public final class Recorder extends Service {
    static final String STOP = "org.geotracking.STOP";
    static final String CHANNEL = "recording";
    static final String INTERVAL_MS = "intervalMs";
    static final class State {
        int intervalMs;
        volatile boolean active;
        volatile long start, end, epochs, signals, fixes;
        volatile String message = "Ready";
        volatile String name = "";
    }
    // Activity and service share a process. Only this service owns session resources.
    static volatile State state = new State();
    private State current;
    private HandlerThread thread;
    private Handler worker;
    private final Handler main = new Handler(Looper.getMainLooper());
    private LocationManager manager;
    private PowerManager.WakeLock wake;
    private Session session;
    private Rows rows;
    private boolean closing;
    private volatile boolean destroyed;

    static void channel(NotificationManager notifications) {
        notifications.createNotificationChannel(new NotificationChannel(
                CHANNEL, "Recording", NotificationManager.IMPORTANCE_LOW));
    }

    private Notification notification() {
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 1,
                new Intent(this, Recorder.class).setAction(STOP), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.signal).setContentTitle("Recording GNSS and location")
                .setContentText("GeoTracking • Saving on device")
                .setWhen(System.currentTimeMillis()).setUsesChronometer(true).setShowWhen(true)
                .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true)
                .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
                .addAction(new Notification.Action.Builder(null, "Stop recording", stop).build())
                .build();
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        if (intent == null || STOP.equals(intent.getAction())) {
            if (worker == null) stopSelf();
            else worker.post(() -> finish("Saved"));
            return START_NOT_STICKY;
        }
        if (current != null) return START_NOT_STICKY;
        current = new State();
        current.intervalMs = intent.getIntExtra(INTERVAL_MS, 1000);
        long sessionStartElapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos();
        rows = new Rows(sessionStartElapsedRealtimeNanos);
        current.start = sessionStartElapsedRealtimeNanos / 1_000_000L;
        current.message = "Starting…";
        current.active = true;
        state = current;
        try {
            channel(getSystemService(NotificationManager.class));
            startForeground(1, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
            thread = new HandlerThread("GNSS writer");
            thread.start();
            worker = new Handler(thread.getLooper());
            worker.post(this::begin);
        } catch (RuntimeException e) {
            current.message = "Start failed • " + e;
            current.end = SystemClock.elapsedRealtime();
            current.active = false;
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    private void begin() {
        try {
            manager = getSystemService(LocationManager.class);
            if (!manager.isProviderEnabled(LocationManager.GPS_PROVIDER))
                throw new IOException("Enable device location");
            wake = getSystemService(PowerManager.class).newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK, "GeoTracking:recording");
            wake.acquire();
            session = new Session(new File(getFilesDir(), "sessions"), current.intervalMs);
            current.name = session.directory.getName();
            manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, current.intervalMs, 0f,
                    command -> worker.post(command), locations);
            GnssMeasurementRequest request = new GnssMeasurementRequest.Builder()
                    .setIntervalMillis(current.intervalMs).build();
            if (!manager.registerGnssMeasurementsCallback(request, command -> worker.post(command), measurements))
                throw new IOException("GNSS measurement registration failed");
            current.message = "Recording";
        } catch (IOException | RuntimeException e) {
            finish("Recording failed • " + e);
        }
    }

    private final LocationListener locations = new LocationListener() {
        @Override public void onLocationChanged(Location fix) {
            if (closing) return;
            long received = SystemClock.elapsedRealtimeNanos();
            try {
                session.append(false, rows.location(fix, received).toString());
                current.fixes++;
            } catch (IOException | JSONException | RuntimeException e) {
                finish("Location write failed • " + e);
            }
        }

        @Override public void onProviderDisabled(String provider) {
            finish("Stopped • GPS disabled");
        }
    };

    private final GnssMeasurementsEvent.Callback measurements = new GnssMeasurementsEvent.Callback() {
        @Override public void onGnssMeasurementsReceived(GnssMeasurementsEvent event) {
            if (closing) return;
            long received = SystemClock.elapsedRealtimeNanos();
            try {
                session.append(true, rows.gnss(event, received).toString());
                current.signals += event.getMeasurements().size();
                current.epochs++;
            } catch (IOException | JSONException | RuntimeException e) {
                finish("GNSS write failed • " + e);
            }
        }
    };

    // Serialized with callbacks so no write can race a close.
    private void finish(String reason) {
        if (closing) return;
        closing = true;
        current.message = "Stopping…";
        current.end = SystemClock.elapsedRealtime();
        try {
            if (manager != null) {
                try {
                    manager.removeUpdates(locations);
                } finally {
                    manager.unregisterGnssMeasurementsCallback(measurements);
                }
            }
        } catch (RuntimeException e) {
            reason = reason + " • Unregister failed " + e;
        }
        try {
            if (session != null) session.close();
        } catch (IOException e) {
            reason = "File close failed • " + e;
        } finally {
            if (wake != null && wake.isHeld()) wake.release();
        }
        current.message = reason;
        main.post(() -> {
            if (!destroyed) {
                stopForeground(STOP_FOREGROUND_REMOVE);
                stopSelf();
            }
            current.active = false;
        });
        thread.quitSafely();
    }

    @Override public void onDestroy() {
        destroyed = true;
        if (worker != null) worker.post(() -> finish("Service stopped"));
        super.onDestroy();
    }
}
