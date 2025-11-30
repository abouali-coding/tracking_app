package com.example.tracking_app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.util.Log;

import org.json.JSONArray;

import java.io.File;
import java.io.FileInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;

public class BootReceiver extends BroadcastReceiver {
    private static final String TAG = "BootReceiver";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent != null && Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) {
            Log.i(TAG, "Boot completed received, attempting to restart LocationForegroundService");
            ArrayList<String> recipients = readRecipients(context);
            Intent svc = new Intent(context, LocationForegroundService.class);
            svc.putStringArrayListExtra("phoneNumbers", recipients);
            svc.putExtra("intervalMinutes", 15);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(svc);
            } else {
                context.startService(svc);
            }
        }
    }

    private ArrayList<String> readRecipients(Context context) {
        ArrayList<String> list = new ArrayList<>();
        try {
            File f = new File(context.getFilesDir(), "recipients.json");
            if (!f.exists()) return list;
            FileInputStream fis = new FileInputStream(f);
            byte[] data = new byte[(int) f.length()];
            fis.read(data);
            fis.close();
            String s = new String(data, StandardCharsets.UTF_8);
            JSONArray arr = new JSONArray(s);
            for (int i = 0; i < arr.length(); i++) {
                list.add(arr.getString(i));
            }
        } catch (Exception e) {
            Log.w(TAG, "Failed to read recipients.json", e);
        }
        return list;
    }
}
