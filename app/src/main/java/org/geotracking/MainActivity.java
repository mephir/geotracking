package org.geotracking;

import android.Manifest;
import android.app.*;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.location.LocationManager;
import android.net.Uri;
import android.os.*;
import android.provider.DocumentsContract;
import android.view.WindowInsets;
import android.widget.*;
import java.io.*;
import java.util.*;

public final class MainActivity extends Activity {
    private static final String[] PERMISSIONS = {Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.POST_NOTIFICATIONS};
    private TextView status, time, counts, help, result;
    private Button record, export;
    private static final List<Integer> INTERVALS = List.of(1000, 500, 200, 100, 0);
    private Spinner sessions, interval;
    private String selected, exportPrefix;
    private boolean refresh = true, resumeStart;

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        setContentView(R.layout.main);
        findViewById(R.id.root).setOnApplyWindowInsetsListener((view, insets) -> {
            var bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });
        status = findViewById(R.id.status);
        time = findViewById(R.id.time);
        counts = findViewById(R.id.counts);
        help = findViewById(R.id.help);
        result = findViewById(R.id.result);
        record = findViewById(R.id.record);
        interval = findViewById(R.id.interval);
        ArrayAdapter<String> options = new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item);
        for (int ms : INTERVALS)
            options.add(ms == 0 ? "Fastest available" : String.format(Locale.US, "%,d ms", ms));
        interval.setAdapter(options);
        sessions = findViewById(R.id.sessions);
        export = findViewById(R.id.export);
        EditText comment = findViewById(R.id.comment);
        if (saved != null) {
            selected = saved.getString("selected");
            exportPrefix = saved.getString("exportPrefix", selected);
        }
        Recorder.channel(getSystemService(NotificationManager.class));
        record.setOnClickListener(v -> {
            if (Recorder.state.active) {
                startService(new Intent(this, Recorder.class).setAction(Recorder.STOP));
            } else if (permitted()) {
                start();
            } else {
                requestPermissions(PERMISSIONS, 1);
            }
        });
        export.setOnClickListener(v -> {
            selected = (String) sessions.getSelectedItem();
            exportPrefix = Session.exportPrefix(selected, comment.getText().toString());
            startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                    .putExtra(Intent.EXTRA_LOCAL_ONLY, true), 2);
        });
    }

    private boolean permitted() {
        for (String p : PERMISSIONS)
            if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) return false;
        return true;
    }

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] grants) {
        super.onRequestPermissionsResult(code, permissions, grants);
        if (code != 1) return;
        if (!permitted()) {
            help.setText("Allow precise location and notifications in app settings.");
        } else if (isResumedVisible) start();
        else resumeStart = true;
    }

    private void start() {
        if (Recorder.state.active) return;
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (!nm.areNotificationsEnabled() ||
                nm.getNotificationChannel(Recorder.CHANNEL).getImportance() == NotificationManager.IMPORTANCE_NONE) {
            help.setText("Enable recording notifications in app settings.");
            return;
        }
        if (!getSystemService(LocationManager.class).isProviderEnabled(LocationManager.GPS_PROVIDER)) {
            help.setText("Enable location in device settings.");
            return;
        }
        try {
            int ms = INTERVALS.get(interval.getSelectedItemPosition());
            startForegroundService(new Intent(this, Recorder.class).putExtra(Recorder.INTERVAL_MS, ms));
            refresh = true;
            help.setText("");
        } catch (RuntimeException e) {
            help.setText("Could not start • " + e);
        }
    }

    private boolean isResumedVisible;
    @Override public void onResume() {
        super.onResume();
        isResumedVisible = true;
        if (resumeStart) {
            resumeStart = false;
            start();
        }
        tick.run();
    }

    @Override public void onPause() {
        isResumedVisible = false;
        time.removeCallbacks(tick);
        super.onPause();
    }

    private File root() { return new File(getFilesDir(), "sessions"); }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            Recorder.State s = Recorder.state;
            boolean active = s.active;
            long seconds = ((active ? SystemClock.elapsedRealtime() : s.end) - s.start) / 1000;
            status.setText(s.message + (s.name.isEmpty() ? "" : "\n" + s.name));
            time.setText(String.format(Locale.ROOT, "%02d:%02d:%02d", seconds/3600, seconds/60%60, seconds%60));
            counts.setText("GNSS events   " + s.epochs + "     Signals   " + s.signals + "\nLocation fixes   " + s.fixes);
            record.setText(active ? "Stop recording" : "Start");
            interval.setEnabled(!active);
            if (active) {
                interval.setSelection(INTERVALS.indexOf(s.intervalMs));
                help.setText(s.signals == 0 || s.fixes == 0 ? "Waiting for satellite signals or a fix. Use an open sky view." : "");
                refresh = true;
            } else if (refresh) {
                if (s.end != 0) help.setText("");
                String[] names = root().list();
                if (names == null) names = new String[0];
                Arrays.sort(names, Collections.reverseOrder());
                sessions.setAdapter(new ArrayAdapter<>(MainActivity.this,
                        android.R.layout.simple_spinner_dropdown_item, names));
                result.setText(names.length == 0 ? "No saved sessions" : "Session times are UTC.");
                refresh = false;
            }
            export.setEnabled(!active && sessions.getCount() > 0);
            time.postDelayed(this, 500);
        }
    };

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("selected", selected);
        out.putString("exportPrefix", exportPrefix);
    }

    @Override protected void onActivityResult(int request, int code, Intent data) {
        super.onActivityResult(request, code, data);
        if (request != 2 || code != RESULT_OK || data == null || selected == null) return;
        Uri tree = data.getData();
        File dir = new File(root(), selected);
        String prefix = exportPrefix;
        result.setText("Exporting…");
        new Thread(() -> {
            try {
                Uri parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree));
                for (String name : Session.FILES) {
                    Uri uri = DocumentsContract.createDocument(getContentResolver(), parent,
                            "application/octet-stream", prefix + "_" + name);
                    if (uri == null) throw new IOException("Cannot create " + name);
                    try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                        if (out == null) throw new IOException("Cannot open " + name);
                        Session.export(new File(dir, name), out);
                    }
                }
                runOnUiThread(() -> result.setText("Both files exported."));
            } catch (IOException | RuntimeException e) {
                runOnUiThread(() -> result.setText("Export incomplete • " + e));
            }
        }, "JSONL export").start();
    }
}
