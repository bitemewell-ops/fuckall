package com.example.rcsgateway;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.telephony.SmsManager;
import android.util.Log;

import java.util.ArrayList;

/**
 * Sends an outgoing SMS off this phone's SIM. Long bodies are split into
 * multipart. Outgoing text is forced to GSM-7-safe characters first
 * (õ/Õ -> ö/Ö), matching how the rest of the CRM sends SMS.
 */
public final class SmsSender {

    private static final String TAG = "RcsGateway";

    private SmsSender() {}

    /** Hands the text to Android with result callbacks (SmsResultReceiver); false when Android refuses the request outright. */
    public static boolean send(Context ctx, String id, String to, String body) {
        if (to == null || to.isEmpty() || body == null) return false;
        String text = gsm7(body);
        try {
            SmsManager sm = getManager(ctx);
            ArrayList<String> parts = sm.divideMessage(text);
            ArrayList<PendingIntent> sent = new ArrayList<>(), delivered = new ArrayList<>();
            for (int i = 0; i < parts.size(); i++) {
                sent.add(result(ctx, SmsResultReceiver.ACTION_SENT, id, to, i, parts.size()));
                delivered.add(i == parts.size() - 1 ? result(ctx, SmsResultReceiver.ACTION_DELIVERED, id, to, i, parts.size()) : null);
            }
            if (parts.size() > 1) {
                sm.sendMultipartTextMessage(to, null, parts, sent, delivered);
            } else {
                sm.sendTextMessage(to, null, text, sent.get(0), delivered.get(0));
            }
            return true;
        } catch (Exception e) {
            Log.e(TAG, "SMS send failed to " + to + ": " + e.getMessage());
            return false;
        }
    }

    private static PendingIntent result(Context ctx, String action, String id, String to, int part, int parts) {
        Intent intent = new Intent(ctx, SmsResultReceiver.class).setAction(action)
                .putExtra(SmsResultReceiver.EXTRA_ID, id).putExtra(SmsResultReceiver.EXTRA_TO, to)
                .putExtra(SmsResultReceiver.EXTRA_PART, part).putExtra(SmsResultReceiver.EXTRA_PARTS, parts);
        int request = (id + "|" + action + "|" + part).hashCode();
        // Mutable: Android adds the result details (errorCode, delivery PDU) to the intent.
        return PendingIntent.getBroadcast(ctx, request, intent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE);
    }

    @SuppressWarnings("deprecation")
    private static SmsManager getManager(Context ctx) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return ctx.getSystemService(SmsManager.class);
        }
        return SmsManager.getDefault();
    }

    /** Keep outgoing text in GSM-7 to avoid UCS-2 encoding. */
    static String gsm7(String s) {
        return s.replace('õ', 'ö')  // õ -> ö
                .replace('Õ', 'Ö'); // Õ -> Ö
    }
}
