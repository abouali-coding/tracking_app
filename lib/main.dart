import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:flutter/material.dart';
import 'package:workmanager/workmanager.dart';
import 'package:flutter/services.dart';
import 'package:geolocator/geolocator.dart';
import 'package:connectivity_plus/connectivity_plus.dart';
// http not used when sending SMS; removed.
import 'package:permission_handler/permission_handler.dart';
import 'package:path_provider/path_provider.dart';

const String locationBackgroundTask = "locationBackgroundTask";
const MethodChannel _smsChannel = MethodChannel('com.example.tracking_app/sms');

// Configure recipient phone numbers here (parent/guardian numbers).
const List<String> recipients = [
  // '+967774456802', // replace with real guardian numbers
  '+967775071221',
  '+967783772110',
  '+9677772365280',
];

void main() {
  WidgetsFlutterBinding.ensureInitialized();
  runApp(const MyApp());
}

@pragma('vm:entry-point')
void callbackDispatcher() {
  Workmanager().executeTask((task, inputData) async {
    try {
      // Check permissions (best-effort in background)
      bool serviceEnabled = await Geolocator.isLocationServiceEnabled();
      if (!serviceEnabled) return Future.value(true);

      LocationPermission permission = await Geolocator.checkPermission();
      if (permission == LocationPermission.denied ||
          permission == LocationPermission.deniedForever) {
        return Future.value(true);
      }

      // Get current location
      Position position = await Geolocator.getCurrentPosition(
        desiredAccuracy: LocationAccuracy.high,
      );
      Map<String, dynamic> payload = {
        'timestamp': DateTime.now().toIso8601String(),
        'latitude': position.latitude,
        'longitude': position.longitude,
        'source': 'workmanager',
      };

      // Try to send queued items first
      final connectivity = await Connectivity().checkConnectivity();
      final hasNetwork = connectivity != ConnectivityResult.none;
      final queueFile = await _getQueueFile();

      if (hasNetwork) {
        // flush queue if any
        if (await queueFile.exists()) {
          final content = await queueFile.readAsString();
          if (content.isNotEmpty) {
            final List queued = json.decode(content);
            for (final item in queued) {
              final ok = await _sendLocation(item);
              if (!ok) {
                // stop flushing on first failure
                break;
              }
            }
            // if all flushed, clear file
            await queueFile.writeAsString('[]');
          }
        }

        // send current
        final ok = await _sendLocation(payload);
        if (!ok) {
          // append to queue
          await _appendToQueue(payload);
        }
      } else {
        // no network: append to queue
        await _appendToQueue(payload);
      }
    } catch (e) {
      // swallow errors; background task should return true to reschedule
    }
    return Future.value(true);
  });
}

Future<File> _getQueueFile() async {
  final dir = await getApplicationDocumentsDirectory();
  final file = File('${dir.path}/unsent_locations.json');
  if (!(await file.exists())) {
    await file.writeAsString('[]');
  }
  return file;
}

Future<void> _appendToQueue(Map<String, dynamic> item) async {
  final file = await _getQueueFile();
  try {
    final content = await file.readAsString();
    final List list = content.isNotEmpty ? json.decode(content) : [];
    list.add(item);
    await file.writeAsString(json.encode(list));
  } catch (e) {
    // ignore
  }
}

Future<bool> _sendLocation(Map<String, dynamic> data) async {
  try {
    final lat = data['latitude'];
    final lon = data['longitude'];
    // final time = data['timestamp'];
    final message = 'Location:\nhttps://maps.google.com/?q=$lat,$lon';

    // Send SMS via platform channel
    final bool ok = await _smsChannel.invokeMethod('sendSms', {
      'phoneNumbers': recipients,
      'message': message,
    });
    return ok;
  } catch (e) {
    return false;
  }
}

class MyApp extends StatelessWidget {
  const MyApp({super.key});

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      title: 'AMZ',
      theme: ThemeData(
        colorScheme: ColorScheme.fromSeed(seedColor: Colors.blue),
      ),
      home: const HomePage(),
    );
  }
}

class HomePage extends StatefulWidget {
  const HomePage({super.key});

  @override
  State<HomePage> createState() => _HomePageState();
}

class _HomePageState extends State<HomePage> {
  bool _running = false;
  String _status = 'Stopped';
  int _intervalMinutes = 1; // user-selectable interval (minutes)
  StreamSubscription<ConnectivityResult>? _connSub;

  @override
  void initState() {
    super.initState();
    Workmanager().initialize(callbackDispatcher, isInDebugMode: true);
    _connSub = Connectivity().onConnectivityChanged.listen((event) async {
      if (event != ConnectivityResult.none) {
        // try flush queue when connectivity returns
        final file = await _getQueueFile();
        if (await file.exists()) {
          final content = await file.readAsString();
          if (content.isNotEmpty) {
            final List queued = json.decode(content);
            for (final item in queued) {
              final ok = await _sendLocation(item);
              if (!ok) break;
            }
            await file.writeAsString('[]');
          }
        }
      }
    });
  }

  @override
  void dispose() {
    _connSub?.cancel();
    super.dispose();
  }

  Future<void> _startSharing() async {
    // Request permissions
    final status = await Permission.location.request();
    if (!status.isGranted) {
      setState(() => _status = 'Location permission denied');
      return;
    }

    // Request background location if available
    if (Platform.isAndroid) {
      final bg = await Permission.locationAlways.request();
      if (!bg.isGranted) {
        // background denied — still proceed but inform user
        setState(() => _status = 'Background location not granted');
      }
    }

    // Request SMS permission
    final smsPerm = await Permission.sms.request();
    if (!smsPerm.isGranted) {
      setState(() => _status = 'SMS permission denied');
      return;
    }

    // Start native foreground service to reliably send SMS in background
    final recips = recipients;
    final ok = await _smsChannel.invokeMethod('startService', {
      'phoneNumbers': recips,
      'intervalMinutes': _intervalMinutes,
    });
    if (ok == true) {
      setState(() {
        _running = true;
        _status = 'Running (foreground service)';
      });
    } else {
      setState(() => _status = 'Failed to start service');
    }
  }

  Future<void> _stopSharing() async {
    try {
      await _smsChannel.invokeMethod('stopService');
    } catch (e) {}
    setState(() {
      _running = false;
      _status = 'Stopped';
    });
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(title: const Text('AMZ')),
      body: Padding(
        padding: const EdgeInsets.all(16.0),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            // const Text(
            //   'This app shares this device\'s location with a configured server.',
            // ),
            // const SizedBox(height: 8),
            // const Text('Make sure the child and guardian know this is active.'),
            const SizedBox(height: 16),
            Row(
              children: [
                // Interval selector
                const Text('Interval:'),
                const SizedBox(width: 8),
                DropdownButton<int>(
                  value: _intervalMinutes,
                  items: const [
                    DropdownMenuItem(value: 1, child: Text('1 min')),
                    DropdownMenuItem(value: 5, child: Text('5 mins')),
                    DropdownMenuItem(value: 10, child: Text('10 mins')),
                    DropdownMenuItem(value: 15, child: Text('15 mins')),
                    DropdownMenuItem(value: 20, child: Text('20 mins')),
                    DropdownMenuItem(value: 30, child: Text('30 mins')),
                    DropdownMenuItem(value: 40, child: Text('40 mins')),
                    DropdownMenuItem(value: 50, child: Text('50 mins')),
                    DropdownMenuItem(value: 60, child: Text('60 mins')),
                    DropdownMenuItem(value: 70, child: Text('70 mins')),
                    DropdownMenuItem(value: 80, child: Text('80 mins')),
                    DropdownMenuItem(value: 90, child: Text('90 mins')),
                  ],
                  onChanged: _running
                      ? null
                      : (v) {
                          if (v != null) setState(() => _intervalMinutes = v);
                        },
                ),
                const SizedBox(width: 12),
                ElevatedButton(
                  onPressed: _running ? null : _startSharing,
                  child: const Text('Start Sharing'),
                ),
                const SizedBox(width: 12),
                ElevatedButton(
                  onPressed: _running ? _stopSharing : null,
                  child: const Text('Stop Sharing'),
                ),
              ],
            ),
            const SizedBox(height: 16),
            Text('Status: $_status'),
            // const SizedBox(height: 16),
            // const Text('Notes:'),
            // const Text(
            //   '- This app sends location by SMS to configured guardian numbers.',
            // ),
            // const Text(
            //   '- This requires explicit permission and visible consent.',
            // ),
            // const Text(
            //   '- Android may throttle background tasks; a foreground service is more reliable.',
            // ),
            // const SizedBox(height: 8),
            // Text('Recipients: ${recipients.join(', ')}'),
          ],
        ),
      ),
    );
  }
}
