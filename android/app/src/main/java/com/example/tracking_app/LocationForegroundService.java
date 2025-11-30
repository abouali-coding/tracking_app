package com.example.tracking_app;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.location.Location;
import android.location.LocationManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.telephony.SmsManager;
import android.util.Log;

import androidx.core.app.NotificationCompat;

import java.util.ArrayList;
import java.util.Date;
import java.text.SimpleDateFormat;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import android.location.LocationListener;
import android.os.Looper;
import android.Manifest;
import android.content.pm.PackageManager;
import androidx.core.content.ContextCompat;
import android.media.AudioManager;

public class LocationForegroundService extends Service {
    private static final String TAG = "LocationFgService";
    private static final String CHANNEL_ID = "location_service_channel";
    private Handler handler;
    private Runnable runnable;
    private ArrayList<String> recipients = new ArrayList<>();
    private int intervalMinutes = 1;

    @Override
    public void onCreate() {
        super.onCreate();
        handler = new Handler(getMainLooper());
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null) {
            ArrayList<String> list = intent.getStringArrayListExtra("phoneNumbers");
            if (list != null) recipients = list;
            intervalMinutes = intent.getIntExtra("intervalMinutes", 15);
        }

        Log.i(TAG, "onStartCommand: recipients=" + recipients.size() + ", intervalMinutes=" + intervalMinutes);
        int fine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION);
        int sms = ContextCompat.checkSelfPermission(this, Manifest.permission.SEND_SMS);
        Log.i(TAG, "permission status: ACCESS_FINE_LOCATION=" + fine + ", SEND_SMS=" + sms);

        createNotificationChannel();
        Intent notificationIntent = new Intent(this, MainActivity.class);
        PendingIntent pendingIntent = PendingIntent.getActivity(this, 0, notificationIntent, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle("Location sharing active")
                .setContentText("Sharing location with guardians")
                .setSmallIcon(getApplicationInfo().icon)
                .setContentIntent(pendingIntent)
                .setOngoing(true);

        startForeground(1, builder.build());

        // schedule periodic task
        if (runnable != null) handler.removeCallbacks(runnable);
        runnable = new Runnable() {
            @Override
            public void run() {
                try {
                    sendLocationSms();
                } catch (Exception e) {
                    Log.e(TAG, "error sending location", e);
                }
                handler.postDelayed(this, intervalMinutes * 60 * 1000);
            }
        };
        handler.post(runnable);

        return START_STICKY;
    }

    private void sendLocationSms() {
        LocationManager lm = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
        Location location = null;
        try {
            if (lm != null) {
                Log.i(TAG, "providers enabled: GPS=" + lm.isProviderEnabled(LocationManager.GPS_PROVIDER) + ", NETWORK=" + lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER));
                // check runtime permission before requesting
                if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                    Log.w(TAG, "Location permission not granted; cannot obtain location.");
                } else {
                if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                    location = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER);
                }
                if (location == null && lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                    location = lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER);
                }

                }
                
                // If still null, request a single quick update (wait up to 8 seconds)
                if (location == null) {
                    try {
                        final CountDownLatch latch = new CountDownLatch(1);
                        final Location[] holder = new Location[1];
                        LocationListener listener = new LocationListener() {
                            @Override
                            public void onLocationChanged(Location loc) {
                                holder[0] = loc;
                                latch.countDown();
                                try { lm.removeUpdates(this); } catch (SecurityException ignored) {}
                            }
                            @Override public void onStatusChanged(String provider, int status, android.os.Bundle extras) {}
                            @Override public void onProviderEnabled(String provider) {}
                            @Override public void onProviderDisabled(String provider) {}
                        };

                        // try GPS first then NETWORK
                        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                            if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                                Log.i(TAG, "requesting GPS single update");
                                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 0, 0f, listener, Looper.getMainLooper());
                            }
                            if (holder[0] == null && lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                                Log.i(TAG, "requesting NETWORK single update");
                                lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 0, 0f, listener, Looper.getMainLooper());
                            }
                        } else {
                            Log.w(TAG, "Cannot request location updates: permission denied");
                        }

                        // wait briefly for the listener
                        latch.await(8, TimeUnit.SECONDS);
                        if (holder[0] != null) location = holder[0];
                        try { lm.removeUpdates(listener); } catch (SecurityException ignored) {}
                    } catch (InterruptedException ie) {
                        // ignore
                    }
                }
            }
        } catch (SecurityException se) {
            Log.e(TAG, "location permission missing", se);
        }

        String message;
        if (location != null) {
            double lat = location.getLatitude();
            double lon = location.getLongitude();
            // Use SimpleDateFormat to avoid java.time on older Android APIs
            SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
            sdf.setTimeZone(TimeZone.getTimeZone("UTC"));
            String time = sdf.format(new Date());
            message = "Location at " + time + ":\nhttps://maps.google.com/?q=" + lat + "," + lon;
        } else {
            message = "Location unavailable";
        }

        // If device is in silent ringer mode, skip sending SMS
        try {
            AudioManager audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
            if (audioManager != null) {
                int ringerMode = audioManager.getRingerMode();
                Log.i(TAG, "Ringer mode=" + ringerMode);
                if (ringerMode == AudioManager.RINGER_MODE_SILENT) {
                    Log.i(TAG, "Device is in silent mode; skipping SMS send.");
                    return;
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Could not check ringer mode", e);
        }

        try {
            SmsManager smsManager = SmsManager.getDefault();
            for (String phone : recipients) {
                smsManager.sendTextMessage(phone, null, message, null, null);
            }
            Log.i(TAG, "Sent SMS to " + recipients.size() + " recipients");
        } catch (Exception e) {
            Log.e(TAG, "failed to send sms", e);
        }
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager manager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            NotificationChannel channel = new NotificationChannel(CHANNEL_ID, "Location Service", NotificationManager.IMPORTANCE_LOW);
            if (manager != null) manager.createNotificationChannel(channel);
        }
    }

    @Override
    public void onDestroy() {
        if (handler != null && runnable != null) handler.removeCallbacks(runnable);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
