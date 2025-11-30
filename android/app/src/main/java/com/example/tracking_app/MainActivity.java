package com.example.tracking_app;

import android.telephony.SmsManager;
import android.util.Log;
import android.content.Intent;
import android.os.Build;
import android.content.Context;
import android.media.AudioManager;
import io.flutter.embedding.android.FlutterActivity;
import io.flutter.embedding.engine.FlutterEngine;
import io.flutter.plugin.common.MethodCall;
import io.flutter.plugin.common.MethodChannel;
import java.util.ArrayList;

public class MainActivity extends FlutterActivity {
	private static final String CHANNEL = "com.example.tracking_app/sms";

	@Override
	public void configureFlutterEngine(FlutterEngine flutterEngine) {
		super.configureFlutterEngine(flutterEngine);
		new MethodChannel(flutterEngine.getDartExecutor().getBinaryMessenger(), CHANNEL)
				.setMethodCallHandler((call, result) -> {
					if (call.method.equals("sendSms")) {
						try {
							ArrayList<String> phones = call.argument("phoneNumbers");
							String message = call.argument("message");
							boolean ok = sendSms(phones, message);
							result.success(ok);
						} catch (Exception e) {
							Log.e("MainActivity", "SMS send error", e);
							result.error("SMS_ERROR", e.getMessage(), null);
						}
					} else if (call.method.equals("startService")) {
						try {
							ArrayList<String> phones = call.argument("phoneNumbers");
							int interval = call.argument("intervalMinutes");
							Intent svc = new Intent(this, LocationForegroundService.class);
							svc.putStringArrayListExtra("phoneNumbers", phones == null ? new ArrayList<>() : phones);
							svc.putExtra("intervalMinutes", interval);
							if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
								startForegroundService(svc);
							} else {
								startService(svc);
							}
							result.success(true);
						} catch (Exception e) {
							Log.e("MainActivity", "startService error", e);
							result.error("SERVICE_ERROR", e.getMessage(), null);
						}
					} else if (call.method.equals("stopService")) {
						try {
							Intent svc = new Intent(this, LocationForegroundService.class);
							stopService(svc);
							result.success(true);
						} catch (Exception e) {
							Log.e("MainActivity", "stopService error", e);
							result.error("SERVICE_ERROR", e.getMessage(), null);
						}
					} else {
						result.notImplemented();
					}
				});
	}

	private boolean sendSms(ArrayList<String> phones, String message) {
		try {
			// If device is in silent ringer mode, do not send SMS
			try {
				AudioManager audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
				if (audioManager != null && audioManager.getRingerMode() == AudioManager.RINGER_MODE_SILENT) {
					Log.i("MainActivity", "Device is in silent mode; not sending SMS");
					return false;
				}
			} catch (Exception e) {
				Log.w("MainActivity", "Could not check ringer mode", e);
			}

			SmsManager smsManager = SmsManager.getDefault();
			for (String phone : phones) {
				smsManager.sendTextMessage(phone, null, message, null, null);
			}
			return true;
		} catch (Exception e) {
			Log.e("MainActivity", "failed to send sms", e);
			return false;
		}
	}
}
