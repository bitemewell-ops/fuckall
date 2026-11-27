package com.example.rcsgateway;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.telephony.SmsManager;
import android.telephony.SmsMessage;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Android's real result for each text: SENT (per part, from SmsManager's sentIntent) and DELIVERED (the carrier's
 * delivery report, from deliveryIntent on the last part). Each result is reported to the gate, so the gate's outbox
 * shows what really happened instead of "handed over".
 */
public class SmsResultReceiver extends BroadcastReceiver {

    public static final String ACTION_SENT = "com.example.rcsgateway.SMS_SENT";
    public static final String ACTION_DELIVERED = "com.example.rcsgateway.SMS_DELIVERED";
    public static final String EXTRA_ID = "id", EXTRA_TO = "to", EXTRA_PART = "part", EXTRA_PARTS = "parts";

    /** Per text: parts reported so far and the first failure; a text is reported once all its parts are in. */
    private static final Map<String, int[]> reported = new ConcurrentHashMap<>();
    private static final Map<String, String> failures = new ConcurrentHashMap<>();

    @Override
    public void onReceive(Context context, Intent intent) {
        String id = intent.getStringExtra(EXTRA_ID);
        if (id == null) return;
        String to = intent.getStringExtra(EXTRA_TO);
        int code = getResultCode();
        String status = null, error = null;

        if (ACTION_SENT.equals(intent.getAction())) {
            int parts = Math.max(1, intent.getIntExtra(EXTRA_PARTS, 1));
            if (code != Activity.RESULT_OK) failures.putIfAbsent(id, describe(code, intent.getIntExtra("errorCode", -1)));
            int[] count = reported.computeIfAbsent(id, k -> new int[]{0});
            synchronized (count) {
                count[0]++;
                if (count[0] < parts) return;
            }
            reported.remove(id);
            error = failures.remove(id);
            status = error == null ? "sent" : "failed";
        } else if (ACTION_DELIVERED.equals(intent.getAction())) {
            int tpStatus = deliveryStatus(intent);
            // GSM TP-Status 0x00-0x1F: received by the recipient; anything else: not delivered (still trying or given up).
            if (tpStatus >= 0 && tpStatus < 0x20) status = "delivered";
            else { status = "undelivered"; error = tpStatus < 0 ? "no delivery status" : String.format("carrier status 0x%02X", tpStatus); }
        } else return;

        final String s = status, e = error;
        Forwarder.log(context, "SMS " + s + " -> " + to + (e == null ? "" : " (" + e + ")"));
        PendingResult pending = goAsync();
        new Thread(() -> {
            try { OutboxPoller.ack(context.getApplicationContext(), id, s, e); }
            finally { pending.finish(); }
        }).start();
    }

    private static int deliveryStatus(Intent intent) {
        try {
            byte[] pdu = intent.getByteArrayExtra("pdu");
            if (pdu == null) return -1;
            SmsMessage message = SmsMessage.createFromPdu(pdu, intent.getStringExtra("format"));
            return message == null ? -1 : message.getStatus();
        } catch (Exception ex) {
            return -1;
        }
    }

    private static String describe(int code, int errorCode) {
        String text;
        switch (code) {
            case SmsManager.RESULT_ERROR_GENERIC_FAILURE: text = "generic failure"; break;
            case SmsManager.RESULT_ERROR_RADIO_OFF: text = "radio off"; break;
            case SmsManager.RESULT_ERROR_NULL_PDU: text = "null PDU"; break;
            case SmsManager.RESULT_ERROR_NO_SERVICE: text = "no service"; break;
            case SmsManager.RESULT_ERROR_LIMIT_EXCEEDED: text = "sending limit exceeded"; break;
            case SmsManager.RESULT_ERROR_SHORT_CODE_NOT_ALLOWED: text = "short code not allowed"; break;
            case SmsManager.RESULT_ERROR_SHORT_CODE_NEVER_ALLOWED: text = "short code never allowed"; break;
            default: text = "error " + code;
        }
        return errorCode >= 0 ? text + " (errorCode " + errorCode + ")" : text;
    }
}
