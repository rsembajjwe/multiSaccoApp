import 'dart:convert';

import 'package:excel_community/excel_community.dart' as xls;
import 'package:file_selector/file_selector.dart';

const maxTabularImportBytes = 5 * 1024 * 1024;

class TabularImportWorkbook {
  const TabularImportWorkbook({required this.fileName, required this.sheets});

  final String fileName;
  final Map<String, String> sheets;
}

Future<TabularImportWorkbook?> pickTabularImportFile() async {
  const typeGroup = XTypeGroup(
    label: 'CSV or Excel workbook',
    extensions: ['csv', 'xlsx'],
    mimeTypes: [
      'text/csv',
      'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
    ],
  );
  final file = await openFile(acceptedTypeGroups: [typeGroup]);
  if (file == null) return null;
  final bytes = await file.readAsBytes();
  if (bytes.length > maxTabularImportBytes) {
    throw const FormatException('Import files cannot exceed 5 MB.');
  }
  final extension = file.name.split('.').last.toLowerCase();
  if (extension == 'csv') {
    return TabularImportWorkbook(
      fileName: file.name,
      sheets: {'CSV': utf8.decode(bytes, allowMalformed: false)},
    );
  }
  final workbook = xls.Excel.decodeBytes(bytes);
  final sheets = <String, String>{};
  for (final entry in workbook.tables.entries) {
    final sheet = entry.value;
    if (sheet.rows.isEmpty) continue;
    sheets[entry.key] = sheet.rows
        .map((row) => row.map((cell) => csvEscape(cell?.value)).join(','))
        .join('\n');
  }
  if (sheets.isEmpty) {
    throw const FormatException('The workbook has no populated worksheets.');
  }
  return TabularImportWorkbook(fileName: file.name, sheets: sheets);
}

String csvEscape(Object? raw) {
  var value = raw?.toString() ?? '';
  value = value.replaceFirst(RegExp(r'^(Date|DateTime)CellValue\('), '');
  if (value.endsWith(')') &&
      raw != null &&
      (raw.runtimeType.toString().contains('DateCellValue') ||
          raw.runtimeType.toString().contains('DateTimeCellValue'))) {
    value = value.substring(0, value.length - 1);
  }
  if (!value.contains(RegExp('[,"\\n\\r]'))) return value;
  return '"${value.replaceAll('"', '""')}"';
}

List<Map<String, dynamic>> parseCsvRows(String source) {
  final lines = const LineSplitter()
      .convert(source.trim())
      .where((line) => line.trim().isNotEmpty)
      .toList();
  if (lines.length < 2) {
    throw const FormatException(
        'CSV requires a header and at least one data row.');
  }
  final headers =
      parseCsvLine(lines.first).map((value) => value.trim()).toList();
  if (headers.any((value) => value.isEmpty)) {
    throw const FormatException('CSV headers cannot be blank.');
  }
  return [
    for (var index = 1; index < lines.length; index++)
      _row(headers, parseCsvLine(lines[index]), index + 1),
  ];
}

Map<String, dynamic> _row(List<String> headers, List<String> cells, int row) {
  if (cells.length != headers.length) {
    throw FormatException(
        'CSV row $row has ${cells.length} columns; expected ${headers.length}.');
  }
  return {
    for (var index = 0; index < headers.length; index++)
      headers[index]: cells[index].trim()
  };
}

List<String> parseCsvLine(String line) {
  final cells = <String>[];
  final value = StringBuffer();
  var quoted = false;
  for (var index = 0; index < line.length; index++) {
    final character = line[index];
    if (character == '"') {
      if (quoted && index + 1 < line.length && line[index + 1] == '"') {
        value.write('"');
        index++;
      } else {
        quoted = !quoted;
      }
    } else if (character == ',' && !quoted) {
      cells.add(value.toString());
      value.clear();
    } else {
      value.write(character);
    }
  }
  if (quoted) {
    throw const FormatException('CSV contains an unclosed quoted value.');
  }
  cells.add(value.toString());
  return cells;
}
