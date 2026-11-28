import 'package:flutter_test/flutter_test.dart';
import 'package:sacco_staff_app/features/accounting/accounting_operations_screen.dart';

void main() {
  test('migration CSV parser preserves quoted commas and escaped quotes', () {
    final rows = parseMigrationCsv(
      'membershipNo,fullName,narration\n'
      'M-001,"Doe, Jane","Opening ""approved"" record"',
    );

    expect(rows, hasLength(1));
    expect(rows.single['membershipNo'], 'M-001');
    expect(rows.single['fullName'], 'Doe, Jane');
    expect(rows.single['narration'], 'Opening "approved" record');
  });

  test('migration CSV parser rejects mismatched column counts', () {
    expect(
      () => parseMigrationCsv('membershipNo,amount\nM-001'),
      throwsA(isA<FormatException>()),
    );
  });

  test('migration CSV parser requires at least one data row', () {
    expect(
      () => parseMigrationCsv('membershipNo,amount'),
      throwsA(isA<FormatException>()),
    );
  });
}
