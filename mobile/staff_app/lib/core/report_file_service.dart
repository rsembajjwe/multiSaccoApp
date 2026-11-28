import 'package:flutter/services.dart';

class ReportFileService {
  static const _channel =
      MethodChannel('com.methaltech.sacco_staff_app/report_files');

  Future<String> saveAndShare({
    required List<int> bytes,
    required String fileName,
    required String mimeType,
    required String title,
  }) async {
    final path = await _channel.invokeMethod<String>('saveAndShare', {
      'bytes': Uint8List.fromList(bytes),
      'fileName': fileName,
      'mimeType': mimeType,
      'title': title,
    });
    if (path == null || path.isEmpty) {
      throw StateError('The report file could not be created.');
    }
    return path;
  }
}
