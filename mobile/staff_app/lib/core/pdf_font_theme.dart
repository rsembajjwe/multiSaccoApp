import 'package:flutter/services.dart';
import 'package:pdf/widgets.dart' as pw;

class PdfFontTheme {
  PdfFontTheme._();

  static Future<pw.ThemeData>? _theme;

  static Future<pw.ThemeData> load() => _theme ??= _load();

  static Future<pw.ThemeData> _load() async {
    final regular = await rootBundle.load(
      'assets/fonts/libre_franklin/LibreFranklin-Regular.ttf',
    );
    final bold = await rootBundle.load(
      'assets/fonts/libre_franklin/LibreFranklin-Bold.ttf',
    );
    return pw.ThemeData.withFont(
      base: pw.Font.ttf(regular),
      bold: pw.Font.ttf(bold),
    );
  }
}
