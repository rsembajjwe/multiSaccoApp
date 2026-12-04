import 'dart:typed_data';

import 'package:intl/intl.dart';
import 'package:pdf/pdf.dart';
import 'package:pdf/widgets.dart' as pw;

import '../../core/pdf_font_theme.dart';

enum WithdrawalReportVersion {
  fundTotals('Fund totals', 'Savings, shares and welfare for each member'),
  byProduct('By product', 'All fund products and their balances'),
  selectedProducts('Selected products', 'Balances for the products you choose'),
  payout('Withdrawal preview', 'Maximum payouts, fees and total debits');

  const WithdrawalReportVersion(this.title, this.description);
  final String title;
  final String description;
}

typedef WithdrawalBalance = ({
  String membershipNo,
  String memberName,
  num savingsBalance,
  num sharesBalance,
  num welfareBalance,
  List<WithdrawalProductBalance> products,
  num maximumWithdrawal,
  num fee,
});

typedef WithdrawalProductBalance = ({
  String code,
  String name,
  String category,
  num amount,
});

typedef ReportTable = ({
  List<String> headers,
  List<List<String>> rows,
  int moneyColumn
});

List<WithdrawalProductBalance> withdrawalProductChoices(
    List<WithdrawalBalance> members) {
  final products = {
    for (final member in members)
      for (final product in member.products) product.code: product,
  }.values.toList();
  products.sort((a, b) {
    final category = a.category.compareTo(b.category);
    return category == 0 ? a.name.compareTo(b.name) : category;
  });
  return products;
}

String withdrawalCategoryLabel(String category) => switch (category) {
      'savings' => 'Savings',
      'shares' => 'Shares',
      'welfare' => 'Welfare',
      _ => category,
    };

List<ReportTable> withdrawalReportTables(
  List<WithdrawalBalance> members,
  WithdrawalReportVersion version,
  Set<String> selectedCodes,
  String currency,
) {
  final format = NumberFormat('#,##0.##').format;
  num sum(num Function(WithdrawalBalance) value) =>
      members.fold<num>(0, (total, member) => total + value(member));
  String heading(String name) => '$name ($currency)';
  List<String> identity(WithdrawalBalance member) =>
      [member.membershipNo, member.memberName];
  List<String> totalRow(List<num> amounts) =>
      ['', 'TOTAL', ...amounts.map(format)];

  if (version == WithdrawalReportVersion.payout) {
    final payout = sum((m) => m.maximumWithdrawal);
    final fee = sum((m) => m.fee);
    return [
      (
        headers: [
          'Member no.',
          'Member name',
          heading('Savings'),
          heading('Payout'),
          heading('Fee'),
          heading('Total debit')
        ],
        rows: [
          for (final member in members)
            [
              ...identity(member),
              format(member.savingsBalance),
              format(member.maximumWithdrawal),
              format(member.fee),
              format(member.maximumWithdrawal + member.fee)
            ],
          totalRow([sum((m) => m.savingsBalance), payout, fee, payout + fee]),
        ],
        moneyColumn: 2,
      ),
    ];
  }

  if (version == WithdrawalReportVersion.fundTotals) {
    final savings = sum((m) => m.savingsBalance);
    final shares = sum((m) => m.sharesBalance);
    final welfare = sum((m) => m.welfareBalance);
    return [
      (
        headers: [
          'Member no.',
          'Member name',
          heading('Savings'),
          heading('Shares'),
          heading('Welfare'),
          heading('Combined total')
        ],
        rows: [
          for (final member in members)
            [
              ...identity(member),
              format(member.savingsBalance),
              format(member.sharesBalance),
              format(member.welfareBalance),
              format(member.savingsBalance +
                  member.sharesBalance +
                  member.welfareBalance)
            ],
          totalRow([savings, shares, welfare, savings + shares + welfare]),
        ],
        moneyColumn: 2,
      ),
    ];
  }

  final choices = withdrawalProductChoices(members).where((product) =>
      version != WithdrawalReportVersion.selectedProducts ||
      selectedCodes.contains(product.code));
  final totals = {for (final choice in choices) choice.code: 0 as num};
  final details = <List<String>>[];
  for (final member in members) {
    for (final product in member.products) {
      if (!totals.containsKey(product.code)) continue;
      totals.update(product.code, (total) => total + product.amount);
      if (product.amount == 0) continue;
      details.add([
        ...identity(member),
        withdrawalCategoryLabel(product.category),
        product.name,
        format(product.amount),
      ]);
    }
  }
  final total = totals.values.fold<num>(0, (sum, amount) => sum + amount);
  return [
    (
      headers: ['Fund', 'Product', heading('Total balance')],
      rows: [
        for (final choice in choices)
          [
            withdrawalCategoryLabel(choice.category),
            choice.name,
            format(totals[choice.code]!)
          ],
        totalRow([total]),
      ],
      moneyColumn: 2,
    ),
    (
      headers: [
        'Member no.',
        'Member name',
        'Fund',
        'Product',
        heading('Balance')
      ],
      rows: details.isEmpty
          ? [
              ['', 'No balances in this selection', '', '', '']
            ]
          : details,
      moneyColumn: 4,
    ),
  ];
}

Future<Uint8List> buildWithdrawalBalancesPdf(
  List<WithdrawalBalance> rows, {
  required String saccoName,
  required String currency,
  required DateTime generatedAt,
  WithdrawalReportVersion version = WithdrawalReportVersion.payout,
  Set<String> selectedProductCodes = const {},
}) async {
  final theme = await PdfFontTheme.load();
  final pdf = pw.Document(title: version.title, creator: 'Tereka Staff App');
  const indigo = PdfColor.fromInt(0xFF3730A3);
  const muted = PdfColor.fromInt(0xFF475569);
  const border = PdfColor.fromInt(0xFFE2E8F0);
  final tables =
      withdrawalReportTables(rows, version, selectedProductCodes, currency);
  final payout = version == WithdrawalReportVersion.payout;
  final title =
      payout ? 'Withdrawal balances' : 'Member balances - ${version.title}';

  pdf.addPage(pw.MultiPage(
    maxPages: tables.fold<int>(2, (sum, table) => sum + table.rows.length),
    theme: theme,
    pageFormat: PdfPageFormat.a4.landscape,
    margin: const pw.EdgeInsets.fromLTRB(36, 32, 36, 30),
    header: (_) => pw.Padding(
      padding: const pw.EdgeInsets.only(bottom: 12),
      child: pw.Text(saccoName,
          style: const pw.TextStyle(
              color: indigo, fontSize: 10, fontWeight: pw.FontWeight.bold)),
    ),
    footer: (context) => pw.Container(
      padding: const pw.EdgeInsets.only(top: 8),
      decoration: const pw.BoxDecoration(
        border: pw.Border(top: pw.BorderSide(color: border)),
      ),
      child: pw.Row(
        mainAxisAlignment: pw.MainAxisAlignment.spaceBetween,
        children: [
          pw.Text('Confidential - Tereka Staff App',
              style: const pw.TextStyle(color: muted, fontSize: 8)),
          pw.Text('Page ${context.pageNumber} of ${context.pagesCount}',
              style: const pw.TextStyle(color: muted, fontSize: 8)),
        ],
      ),
    ),
    build: (_) => [
      pw.Text(title,
          style: const pw.TextStyle(
              color: indigo, fontSize: 23, fontWeight: pw.FontWeight.bold)),
      pw.SizedBox(height: 5),
      pw.Text(
        '${payout ? 'Before submission' : 'Posted balances'} | ${DateFormat('dd MMM yyyy, HH:mm').format(generatedAt.toUtc())} UTC',
        style: const pw.TextStyle(color: muted, fontSize: 9),
      ),
      pw.SizedBox(height: 12),
      pw.Text(payout
          ? '${rows.length} members reviewed | ${rows.where((row) => row.maximumWithdrawal > 0).length} eligible for withdrawal'
          : '${rows.length} members reviewed | Currency $currency'),
      if (version == WithdrawalReportVersion.byProduct)
        pw.Text(
            'General fund balances include amounts and adjustments outside named product allocations.',
            style: const pw.TextStyle(color: muted, fontSize: 9)),
      for (final (index, table) in tables.indexed) ...[
        pw.SizedBox(height: 12),
        if (index == 1)
          pw.Header(level: 1, child: pw.Text('Balances by member')),
        pw.TableHelper.fromTextArray(
          headers: table.headers,
          data: table.rows,
          headerDecoration: const pw.BoxDecoration(color: indigo),
          headerStyle: const pw.TextStyle(
              color: PdfColors.white,
              fontSize: 9,
              fontWeight: pw.FontWeight.bold),
          cellStyle: const pw.TextStyle(fontSize: 9),
          cellPadding:
              const pw.EdgeInsets.symmetric(horizontal: 8, vertical: 6),
          headerAlignments: {
            for (var i = table.moneyColumn; i < table.headers.length; i++)
              i: pw.Alignment.centerRight,
          },
          cellAlignments: {
            for (var i = table.moneyColumn; i < table.headers.length; i++)
              i: pw.Alignment.centerRight,
          },
          columnWidths: {
            for (var i = 0; i < table.headers.length; i++)
              i: pw.FlexColumnWidth(i == 1 ? 2 : 1.25),
          },
          border: const pw.TableBorder(
            horizontalInside: pw.BorderSide(color: border, width: 0.5),
            bottom: pw.BorderSide(color: border),
          ),
          oddRowDecoration:
              const pw.BoxDecoration(color: PdfColor.fromInt(0xFFF8FAFC)),
        ),
      ],
    ],
  ));
  return pdf.save();
}
