import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:sacco_staff_app/features/transactions/withdrawal_balances_pdf.dart';

List<WithdrawalBalance> sample(int count) => [
      for (var i = 1; i <= count; i++)
        (
          membershipNo: 'DEMO-${i.toString().padLeft(4, '0')}',
          memberName: i == 2
              ? 'Émilie Namutebi Wanyana Nakato Namagembe'
              : 'Example Member $i',
          savingsBalance: 950000,
          sharesBalance: 100000,
          welfareBalance: 25000,
          maximumWithdrawal: i.isEven ? 900000 : 0,
          fee: i.isEven ? 500 : 0,
          products: const [
            (
              code: 'development',
              name: 'Development',
              category: 'savings',
              amount: 300000
            ),
            (
              code: 'school',
              name: 'School Fees',
              category: 'savings',
              amount: 650000
            ),
            (
              code: 'shares',
              name: 'General Shares',
              category: 'shares',
              amount: 100000
            ),
            (
              code: 'welfare',
              name: 'General Welfare',
              category: 'welfare',
              amount: 25000
            ),
          ],
        ),
    ];

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  test('fund and product report totals reconcile', () {
    final members = sample(2);
    final funds = withdrawalReportTables(
        members, WithdrawalReportVersion.fundTotals, {}, 'UGX');
    final products = withdrawalReportTables(
        members, WithdrawalReportVersion.byProduct, {}, 'UGX');
    expect(funds.single.rows.last,
        ['', 'TOTAL', '1,900,000', '200,000', '50,000', '2,150,000']);
    expect(products.first.rows.last, ['', 'TOTAL', '2,150,000']);
  });

  test('selected product report totals only the chosen codes', () {
    final selected = withdrawalReportTables(
      sample(2),
      WithdrawalReportVersion.selectedProducts,
      {'development', 'welfare'},
      'UGX',
    );
    expect(selected.first.rows.map((row) => row[1]),
        ['Development', 'General Welfare', 'TOTAL']);
    expect(selected.first.rows.last.last, '650,000');
    expect(selected.last.rows, hasLength(4));
  });

  for (final version in WithdrawalReportVersion.values) {
    test('generates a PDF for ${version.title}', () async {
      final pdf = await buildWithdrawalBalancesPdf(
        sample(version == WithdrawalReportVersion.payout ? 60 : 12),
        version: version,
        selectedProductCodes: {'development', 'welfare'},
        saccoName: 'Example Community SACCO',
        currency: 'UGX',
        generatedAt: DateTime.utc(2026, 12, 4, 10),
      );
      expect(String.fromCharCodes(pdf.take(5)), '%PDF-');
      final previewPath = Platform.environment['WITHDRAWAL_PDF_PREVIEW'];
      if (previewPath != null) {
        File('$previewPath-${version.name}.pdf').writeAsBytesSync(pdf);
      }
    });
  }
}
