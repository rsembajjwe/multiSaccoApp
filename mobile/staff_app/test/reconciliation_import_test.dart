import 'package:flutter_test/flutter_test.dart';
import 'package:sacco_staff_app/features/reconciliation/reconciliation_screen.dart';

void main() {
  test('statement import accepts supported header aliases', () {
    final rows = buildStatementImportLines(
      'Reference,Amount,Date,Description\n'
      'BANK-001,"1,250.50",2026-11-24,Member deposit',
    );

    expect(rows, hasLength(1));
    expect(rows.single['channel'], 'bank');
    expect(rows.single['externalReference'], 'BANK-001');
    expect(rows.single['amount'], 1250.50);
    expect(rows.single['statementDate'], '2026-11-24');
  });

  test('statement import rejects missing references', () {
    expect(
      () => buildStatementImportLines('amount,statementDate\n100,2026-11-24'),
      throwsA(isA<FormatException>()),
    );
  });

  test('statement import rejects zero amounts', () {
    expect(
      () => buildStatementImportLines('externalReference,amount\nBANK-001,0'),
      throwsA(isA<FormatException>()),
    );
  });
}
