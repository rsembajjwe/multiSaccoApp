import 'dart:typed_data';

import 'package:intl/intl.dart';
import 'package:pdf/pdf.dart';
import 'package:pdf/widgets.dart' as pw;

import '../../core/pdf_font_theme.dart';
import '../../core/report_file_service.dart';
import '../../domain/models.dart';

class MemberFundReportItem {
  const MemberFundReportItem(this.name, this.balance);

  final String name;
  final num balance;
}

class MemberLoanHistory {
  const MemberLoanHistory(this.loan, this.repayments);

  final Loan loan;
  final List<LoanRepayment> repayments;
}

class MemberReportExporter {
  static final _money = NumberFormat('#,##0.##');
  static final _date = DateFormat('dd MMM yyyy');
  static final _dateTime = DateFormat('dd MMM yyyy, HH:mm');

  Future<Uint8List> buildSummaryPdf({
    required StaffSession session,
    required Member member,
    required List<MemberFundReportItem> funds,
    required MemberLoanExposure exposure,
    DateTime? generatedAt,
  }) {
    final totalFunds =
        funds.fold<num>(0, (total, fund) => total + fund.balance);
    final totalLiabilities =
        exposure.openLoanBalance + exposure.guaranteedLoanBalance;
    return _buildDocument(
      title: 'Member Summary Report',
      session: session,
      member: member,
      generatedAt: generatedAt ?? DateTime.now(),
      content: [
        _summaryCards([
          ['Total savings and funds', _currency(session, totalFunds)],
          ['Loan balance', _currency(session, exposure.openLoanBalance)],
          [
            'Other liabilities',
            _currency(session, exposure.guaranteedLoanBalance)
          ],
          ['Total liabilities', _currency(session, totalLiabilities)],
        ]),
        pw.SizedBox(height: 18),
        _sectionTable(
          'Fund balances',
          const ['Fund type', 'Balance'],
          [
            for (final fund in funds)
              [fund.name, _currency(session, fund.balance)],
            ['Total', _currency(session, totalFunds)],
          ],
        ),
        pw.SizedBox(height: 18),
        _sectionTable(
          'Loan and liability position',
          const ['Item', 'Value'],
          [
            ['Open loans', '${exposure.openLoanCount}'],
            [
              'Own outstanding loan balance',
              _currency(session, exposure.openLoanBalance)
            ],
            [
              'Guaranteed loan liabilities',
              _currency(session, exposure.guaranteedLoanBalance)
            ],
            [
              'Total loan exposure',
              _currency(session, exposure.totalLoanExposure)
            ],
            [
              'Available guarantee capacity',
              _currency(session, exposure.guaranteeCapacity)
            ],
          ],
        ),
      ],
    );
  }

  Future<Uint8List> buildMonthlySavingsPdf({
    required StaffSession session,
    required Member member,
    required MemberStatement statement,
    required DateTime month,
    DateTime? generatedAt,
  }) {
    final lines = statement.forFund('savings')
      ..sort((a, b) => a.postedAt.compareTo(b.postedAt));
    final deposits = lines
        .where((line) => line.savingsMovement > 0)
        .fold<num>(0, (total, line) => total + line.savingsMovement);
    final withdrawals = lines
        .where((line) => line.savingsMovement < 0)
        .fold<num>(0, (total, line) => total + line.savingsMovement.abs());
    return _buildDocument(
      title:
          'Monthly Savings Report - ${DateFormat('MMMM yyyy').format(month)}',
      session: session,
      member: member,
      generatedAt: generatedAt ?? DateTime.now(),
      content: [
        _summaryCards([
          ['Opening savings', _currency(session, statement.openSavings)],
          ['Deposits', _currency(session, deposits)],
          ['Withdrawals', _currency(session, withdrawals)],
          ['Closing savings', _currency(session, statement.closeSavings)],
        ]),
        pw.SizedBox(height: 18),
        _sectionTable(
          'Savings activity',
          const ['Date', 'Reference / narration', 'Movement', 'Balance'],
          lines.isEmpty
              ? const [
                  ['-', 'No savings activity for this month', '-', '-']
                ]
              : [
                  for (final line in lines)
                    [
                      _formatDate(line.postedAt),
                      line.reference.isNotEmpty
                          ? line.reference
                          : line.narration.isNotEmpty
                              ? line.narration
                              : _label(line.type),
                      '${line.savingsMovement >= 0 ? '+' : '-'}${_currency(session, line.savingsMovement.abs())}',
                      _currency(session, line.savingsBalance),
                    ],
                ],
          widths: const {
            0: pw.FlexColumnWidth(1),
            1: pw.FlexColumnWidth(2.2),
            2: pw.FlexColumnWidth(1.1),
            3: pw.FlexColumnWidth(1.1),
          },
        ),
      ],
    );
  }

  Future<Uint8List> buildLoanPaymentHistoryPdf({
    required StaffSession session,
    required Member member,
    required List<MemberLoanHistory> histories,
    DateTime? generatedAt,
  }) {
    final totalBorrowed =
        histories.fold<num>(0, (total, item) => total + item.loan.amount);
    final totalRepaid = histories.fold<num>(
        0,
        (total, item) =>
            total +
            item.repayments
                .fold<num>(0, (sum, repayment) => sum + repayment.amount));
    final totalBalance =
        histories.fold<num>(0, (total, item) => total + item.loan.balance);
    return _buildDocument(
      title: 'Detailed Loan Payment History',
      session: session,
      member: member,
      generatedAt: generatedAt ?? DateTime.now(),
      content: [
        _summaryCards([
          ['Loans', '${histories.length}'],
          ['Total borrowed', _currency(session, totalBorrowed)],
          ['Total payments', _currency(session, totalRepaid)],
          ['Outstanding balance', _currency(session, totalBalance)],
        ]),
        pw.SizedBox(height: 18),
        if (histories.isEmpty)
          _sectionTable('Loan history', const [
            'Status'
          ], const [
            ['No loans recorded for this member.']
          ])
        else
          for (final history in histories) ...[
            _loanHeader(session, history.loan),
            pw.SizedBox(height: 6),
            _sectionTable(
              'Payment transactions',
              const ['Date', 'Reference', 'Channel', 'Amount', 'Status'],
              history.repayments.isEmpty
                  ? const [
                      ['-', 'No payments recorded', '-', '-', '-']
                    ]
                  : [
                      for (final repayment in [
                        ...history.repayments
                      ]..sort((a, b) => a.receivedAt.compareTo(b.receivedAt)))
                        [
                          _formatDate(repayment.receivedAt),
                          repayment.reference.isEmpty
                              ? repayment.id
                              : repayment.reference,
                          _label(repayment.channel),
                          _currency(session, repayment.amount),
                          _label(repayment.status),
                        ],
                    ],
              widths: const {
                0: pw.FlexColumnWidth(1),
                1: pw.FlexColumnWidth(1.7),
                2: pw.FlexColumnWidth(1.1),
                3: pw.FlexColumnWidth(1.1),
                4: pw.FlexColumnWidth(0.9),
              },
            ),
            pw.SizedBox(height: 18),
          ],
      ],
    );
  }

  Future<String> saveAndSharePdf({
    required StaffSession session,
    required Member member,
    required String reportName,
    required List<int> bytes,
  }) async {
    final memberName = member.fullName
        .toLowerCase()
        .replaceAll(RegExp('[^a-z0-9]+'), '-')
        .replaceAll(RegExp(r'^-|-$'), '');
    final date = DateFormat('yyyyMMdd-HHmm').format(DateTime.now());
    return ReportFileService().saveAndShare(
      bytes: bytes,
      fileName:
          '${memberName.isEmpty ? 'member' : memberName}-$reportName-$date.pdf',
      mimeType: 'application/pdf',
      title: '${member.fullName} ${_label(reportName)}',
    );
  }

  Future<Uint8List> _buildDocument({
    required String title,
    required StaffSession session,
    required Member member,
    required DateTime generatedAt,
    required List<pw.Widget> content,
  }) async {
    final theme = await PdfFontTheme.load();
    final document = pw.Document(
      title: '$title - ${member.fullName}',
      author: session.userName,
      creator: 'Tereka Staff App',
    );
    const primary = PdfColor.fromInt(0xFF3730A3);
    const muted = PdfColor.fromInt(0xFF64748B);
    const border = PdfColor.fromInt(0xFFE2E8F0);
    document.addPage(
      pw.MultiPage(
        theme: theme,
        pageFormat: PdfPageFormat.a4,
        margin: const pw.EdgeInsets.fromLTRB(34, 34, 34, 30),
        header: (context) => pw.Container(
          padding: const pw.EdgeInsets.only(bottom: 10),
          decoration: const pw.BoxDecoration(
              border: pw.Border(bottom: pw.BorderSide(color: border))),
          child: pw.Row(
            mainAxisAlignment: pw.MainAxisAlignment.spaceBetween,
            children: [
              pw.Text('TEREKA',
                  style: const pw.TextStyle(
                      color: primary,
                      fontSize: 11,
                      fontWeight: pw.FontWeight.bold)),
              pw.Text(session.saccoName,
                  style: const pw.TextStyle(color: muted, fontSize: 8)),
            ],
          ),
        ),
        footer: (context) => pw.Container(
          padding: const pw.EdgeInsets.only(top: 9),
          decoration: const pw.BoxDecoration(
              border: pw.Border(top: pw.BorderSide(color: border))),
          child: pw.Row(
            mainAxisAlignment: pw.MainAxisAlignment.spaceBetween,
            children: [
              pw.Text('Confidential member financial report',
                  style: const pw.TextStyle(color: muted, fontSize: 8)),
              pw.Text('Page ${context.pageNumber} of ${context.pagesCount}',
                  style: const pw.TextStyle(color: muted, fontSize: 8)),
            ],
          ),
        ),
        build: (context) => [
          pw.SizedBox(height: 16),
          pw.Text(title,
              style: const pw.TextStyle(
                  color: primary,
                  fontSize: 21,
                  fontWeight: pw.FontWeight.bold)),
          pw.SizedBox(height: 12),
          pw.Container(
            width: double.infinity,
            padding: const pw.EdgeInsets.all(11),
            decoration: pw.BoxDecoration(
              color: const PdfColor.fromInt(0xFFEEF2FF),
              borderRadius: pw.BorderRadius.circular(5),
            ),
            child: pw.Row(
              children: [
                _meta('Member', member.fullName),
                _meta('Membership no.', member.membershipNo),
                _meta('Generated', _dateTime.format(generatedAt)),
              ],
            ),
          ),
          pw.SizedBox(height: 18),
          ...content,
          pw.Container(
            width: double.infinity,
            padding: const pw.EdgeInsets.all(9),
            decoration: pw.BoxDecoration(
              color: const PdfColor.fromInt(0xFFF8FAFC),
              border: pw.Border.all(color: border),
            ),
            child: pw.Text(
              'Prepared by ${session.userName.isEmpty ? session.email : session.userName}. Values reflect tenant-scoped records available at generation time.',
              style: const pw.TextStyle(color: muted, fontSize: 8),
            ),
          ),
        ],
      ),
    );
    return document.save();
  }

  static pw.Widget _meta(String label, String value) => pw.Expanded(
        child: pw.Column(
          crossAxisAlignment: pw.CrossAxisAlignment.start,
          children: [
            pw.Text(label,
                style: const pw.TextStyle(
                    color: PdfColor.fromInt(0xFF64748B), fontSize: 7)),
            pw.SizedBox(height: 2),
            pw.Text(value.isEmpty ? '-' : value,
                maxLines: 2,
                style: const pw.TextStyle(
                    fontSize: 9, fontWeight: pw.FontWeight.bold)),
          ],
        ),
      );

  static pw.Widget _summaryCards(List<List<String>> items) => pw.Wrap(
        spacing: 8,
        runSpacing: 8,
        children: items
            .map((item) => pw.Container(
                  width: 240,
                  padding: const pw.EdgeInsets.all(10),
                  decoration: pw.BoxDecoration(
                    border: pw.Border.all(
                        color: const PdfColor.fromInt(0xFFE2E8F0)),
                    borderRadius: pw.BorderRadius.circular(4),
                  ),
                  child: pw.Column(
                    crossAxisAlignment: pw.CrossAxisAlignment.start,
                    children: [
                      pw.Text(item[0],
                          style: const pw.TextStyle(
                              color: PdfColor.fromInt(0xFF64748B),
                              fontSize: 8)),
                      pw.SizedBox(height: 3),
                      pw.Text(item[1],
                          style: const pw.TextStyle(
                              fontSize: 12, fontWeight: pw.FontWeight.bold)),
                    ],
                  ),
                ))
            .toList(),
      );

  static pw.Widget _sectionTable(
      String title, List<String> headers, List<List<String>> rows,
      {Map<int, pw.TableColumnWidth>? widths}) {
    return pw.Column(
      crossAxisAlignment: pw.CrossAxisAlignment.start,
      children: [
        pw.Text(title,
            style: const pw.TextStyle(
                color: PdfColor.fromInt(0xFF3730A3),
                fontSize: 13,
                fontWeight: pw.FontWeight.bold)),
        pw.SizedBox(height: 6),
        pw.TableHelper.fromTextArray(
          headers: headers,
          data: rows,
          border: pw.TableBorder.all(
              color: const PdfColor.fromInt(0xFFE2E8F0), width: 0.6),
          headerDecoration:
              const pw.BoxDecoration(color: PdfColor.fromInt(0xFF3730A3)),
          headerStyle: const pw.TextStyle(
              color: PdfColors.white,
              fontSize: 8,
              fontWeight: pw.FontWeight.bold),
          cellStyle: const pw.TextStyle(fontSize: 8),
          cellPadding:
              const pw.EdgeInsets.symmetric(horizontal: 6, vertical: 5),
          columnWidths: widths,
          oddRowDecoration:
              const pw.BoxDecoration(color: PdfColor.fromInt(0xFFF8FAFC)),
        ),
      ],
    );
  }

  static pw.Widget _loanHeader(StaffSession session, Loan loan) => pw.Container(
        width: double.infinity,
        padding: const pw.EdgeInsets.all(10),
        decoration: pw.BoxDecoration(
          color: const PdfColor.fromInt(0xFFEEF2FF),
          borderRadius: pw.BorderRadius.circular(4),
        ),
        child: pw.Row(
          mainAxisAlignment: pw.MainAxisAlignment.spaceBetween,
          children: [
            pw.Text(_label(loan.product),
                style: const pw.TextStyle(
                    fontSize: 10, fontWeight: pw.FontWeight.bold)),
            pw.Text('Borrowed: ${_currency(session, loan.amount)}'),
            pw.Text('Balance: ${_currency(session, loan.balance)}'),
            pw.Text(_label(loan.status)),
          ],
        ),
      );

  static String _currency(StaffSession session, num value) =>
      '${session.currency} ${_money.format(value)}';

  static String _formatDate(String value) {
    final parsed = DateTime.tryParse(value);
    return parsed == null ? value : _date.format(parsed.toLocal());
  }

  static String _label(String value) => value
      .replaceAll(RegExp('[_-]+'), ' ')
      .split(' ')
      .where((part) => part.isNotEmpty)
      .map((part) => '${part[0].toUpperCase()}${part.substring(1)}')
      .join(' ');
}
