package com.example.rcsgateway;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.util.Log;

import androidx.localbroadcastmanager.content.LocalBroadcastManager;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.json.JSONObject;

/**
 * Activity log shared by the outgoing sender and the UI. The app forwards no incoming messages:
 * all SMS evidence reaches the CRM through the Google Messages Firefox extension.
 */
public final class Forwarder {

    private static final String TAG = "RcsGateway";
    public static final String ACTION_LOG = "com.example.rcsgateway.LOG";
    public static final String EXTRA_LOG_LINE = "log_line";

    /** Log lines go to the gate one by one, in order, off the UI thread. */
    private static final ExecutorService upload = Executors.newSingleThreadExecutor();

    private Forwarder() {}

    public static void log(Context app, String line) {
        String stamped = new SimpleDateFormat("HH:mm:ss", Locale.US)
                .format(new Date()) + "  " + line;
        Log.d(TAG, stamped);
        Intent i = new Intent(ACTION_LOG);
        i.putExtra(EXTRA_LOG_LINE, stamped);
        LocalBroadcastManager.getInstance(app).sendBroadcast(i);
        toGate(app.getApplicationContext(), stamped);
    }

    /** Sends a log line to the gate's /log (next to /outbox). Failures go to logcat only, never back into this log. */
    private static void toGate(Context app, String line) {
        upload.execute(() -> {
            try {
                SharedPreferences p = app.getSharedPreferences("RcsGatewayPrefs", Context.MODE_PRIVATE);
                String outbox = p.getString("outbox_url", "");
                if (outbox.isEmpty()) return;
                String url = outbox.replaceFirst("/outbox/?$", "/log");
                if (url.equals(outbox)) return;
                OutboxPoller.httpPost(url, new JSONObject().put("line", line).toString(), p.getString("token", ""));
            } catch (Exception e) {
                Log.w(TAG, "log upload failed: " + e.getMessage());
            }
        });
    }
}
