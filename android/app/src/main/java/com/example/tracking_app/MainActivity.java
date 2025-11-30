package com.example.tracking_app;

import android.telephony.SmsManager;
import android.util.Log;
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
					} else {
						result.notImplemented();
					}
				});
	}

	private boolean sendSms(ArrayList<String> phones, String message) {
		try {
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
