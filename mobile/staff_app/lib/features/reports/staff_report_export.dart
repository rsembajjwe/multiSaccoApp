import 'dart:typed_data';

import 'package:excel_community/excel_community.dart' as xls;
import 'package:intl/intl.dart';
import 'package:pdf/pdf.dart';
import 'package:pdf/widgets.dart' as pw;

import '../../core/pdf_font_theme.dart';
import '../../core/report_file_service.dart';
import '../../domain/models.dart';

class StaffSummaryReport {
  const StaffSummaryReport({
    required this.saccoName,
    required this.generatedBy,
    required this.currency,
    required this.generatedAt,
    required this.sections,
    this.reportTitle = 'SACCO Summary Report',
    this.reportSubtitle = 'Operational and financial summary',
    this.fileSuffix = 'summary',
  });

  final String saccoName;
  final String generatedBy;
  final String currency;
  final DateTime generatedAt;
  final List<StaffReportSection> sections;
  final String reportTitle;
  final String reportSubtitle;
  final String fileSuffix;

  factory StaffSummaryReport.fromModels({
    required StaffSession session,
    required SaccoStatus status,
    required LoanPortfolioSummary? loans,
    required num interestIncome,
    required num memberFunds,
    required List<FinancialProduct> products,
    FundDepositReport? depositReport,
    DateTime? generatedAt,
  }) {
    final inactive =
        (status.members - status.activeMembers).clamp(0, status.members);
    final funds = status.memberFunds.isEmpty
        ? [
            StaffReportMetric.money('Savings', status.totalSavings),
            StaffReportMetric.money('Shares', status.totalShares),
            StaffReportMetric.money('Welfare', status.totalWelfare),
          ]
        : status.memberFunds
            .map((fund) => StaffReportMetric.money(fund.name, fund.balance))
            .toList();
    final contributionProducts = products
        .where((product) =>
            product.status == 'active' && product.productType != 'loan')
        .map((product) => StaffReportMetric.money(
            '${_label(product.productType)} / ${product.name}',
            product.totalBalance))
        .toList();
    final loanProducts = products
        .where((product) =>
            product.status == 'active' && product.productType == 'loan')
        .map((product) => StaffReportMetric.count(product.name, 0,
            displayValue: product.interestLabel))
        .toList();

    return StaffSummaryReport(
      saccoName: session.saccoName.isEmpty ? 'SACCO' : session.saccoName,
      generatedBy: session.userName.isEmpty ? session.email : session.userName,
      currency: session.currency,
      generatedAt: generatedAt ?? DateTime.now(),
      sections: [
        StaffReportSection('Membership', [
          StaffReportMetric.count('Total members', status.members),
          StaffReportMetric.count('Active members', status.activeMembers),
          StaffReportMetric.count('Inactive members', inactive),
        ]),
        StaffReportSection('Member funds', [
          ...funds,
          StaffReportMetric.money('Total member funds', memberFunds),
        ]),
        StaffReportSection('Fund products', contributionProducts),
        if (depositReport != null)
          StaffReportSection('Fund deposits by payment mode', [
            for (final line in depositReport.lines)
              StaffReportMetric.money(
                '${line.fundName} / ${line.productName} / ${_label(line.paymentMode)}${line.paymentLine == line.paymentMode ? '' : ' / ${_label(line.paymentLine)}'} (${line.depositCount})',
                line.amount,
              ),
            StaffReportMetric.money('Total deposits', depositReport.total),
          ]),
        StaffReportSection('Loan products', loanProducts),
        StaffReportSection('Loan portfolio', [
          StaffReportMetric.money('Outstanding balance', status.loanPortfolio),
          StaffReportMetric.count(
              'Open loans', loans?.openLoanCount ?? status.openLoans),
          StaffReportMetric.money(
              'Principal disbursed (open)', loans?.disbursedOpen ?? 0),
          StaffReportMetric.count('Loans in arrears', loans?.arrearsCount ?? 0),
          StaffReportMetric.money('Arrears amount', loans?.arrearsAmount ?? 0),
          StaffReportMetric.money('Interest income', interestIncome),
        ]),
        StaffReportSection('Operations', [
          StaffReportMetric.count('Pending postings', status.pendingPostings),
          StaffReportMetric.count('Open complaints', status.openComplaints),
        ]),
      ],
    );
  }

  static String _label(String value) {
    if (value.isEmpty) return value;
    return '${value[0].toUpperCase()}${value.substring(1).replaceAll('_', ' ')}';
  }

  factory StaffSummaryReport.fromRegulatory({
    required StaffSession session,
    required RegulatoryReport regulatory,
  }) {
    final snapshot = regulatory.report;
    final privacy = snapshot.dataProtection;
    return StaffSummaryReport(
      saccoName: snapshot.tenantName.isEmpty
          ? (session.saccoName.isEmpty ? 'SACCO' : session.saccoName)
          : snapshot.tenantName,
      generatedBy: session.userName.isEmpty ? session.email : session.userName,
      currency: session.currency,
      generatedAt: DateTime.tryParse(regulatory.generatedAt) ?? DateTime.now(),
      reportTitle: 'Regulatory Report',
      reportSubtitle: 'Supervisory and compliance snapshot',
      fileSuffix: 'regulatory-report',
      sections: [
        StaffReportSection('Report information', [
          StaffReportMetric.count('Reporting period', 0,
              displayValue: regulatory.period),
          StaffReportMetric.count('Compliance status', 0,
              displayValue: snapshot.complianceStatus),
        ]),
        StaffReportSection('Membership and member funds', [
          StaffReportMetric.count('Members', snapshot.memberCount),
          StaffReportMetric.count('Active members', snapshot.activeMembers),
          StaffReportMetric.money('Savings', snapshot.savings),
          StaffReportMetric.money('Shares', snapshot.shares),
          StaffReportMetric.money('Welfare', snapshot.welfare),
        ]),
        StaffReportSection('Loan portfolio', [
          StaffReportMetric.money('Portfolio', snapshot.loanPortfolio),
          StaffReportMetric.count('Active loans', snapshot.activeLoans),
          StaffReportMetric.money('Loans at risk', snapshot.loansAtRisk),
          StaffReportMetric.count('PAR percent', snapshot.parPercent,
              displayValue: '${snapshot.parPercent}%'),
        ]),
        StaffReportSection('Operations and controls', [
          StaffReportMetric.money('Posted expenses', snapshot.expenseTotal),
          StaffReportMetric.money('Asset cost', snapshot.assetCost),
          StaffReportMetric.money(
              'Asset net book value', snapshot.assetNetBookValue),
          StaffReportMetric.count('Journal entries', snapshot.journalEntries),
          StaffReportMetric.count(
              'Unbalanced journals', snapshot.unbalancedJournalEntries),
          StaffReportMetric.count(
              'Reconciliation exceptions', snapshot.reconciliationExceptions),
          StaffReportMetric.count('Open complaints', snapshot.openComplaints),
          StaffReportMetric.count('Open resolutions', snapshot.openResolutions),
        ]),
        StaffReportSection('Data protection evidence', [
          StaffReportMetric.count('Privacy requests', privacy.privacyRequests),
          StaffReportMetric.count(
              'Open privacy requests', privacy.openPrivacyRequests),
          StaffReportMetric.count(
              'Completed privacy requests', privacy.completedPrivacyRequests),
          StaffReportMetric.count('KYC documents', privacy.kycDocuments),
          StaffReportMetric.count(
              'KYC reviews due', privacy.kycDocumentsReviewDue),
          StaffReportMetric.count(
              'KYC documents disposed', privacy.kycDocumentsDisposed),
          StaffReportMetric.count(
              'KYC storage actions', privacy.kycStorageActions),
          StaffReportMetric.count('Evidence status', 0,
              displayValue: privacy.evidenceStatus),
        ]),
      ],
    );
  }

  String get safeBaseName {
    final sacco = saccoName
        .toLowerCase()
        .replaceAll(RegExp('[^a-z0-9]+'), '-')
        .replaceAll(RegExp(r'^-|-$'), '');
    final date = DateFormat('yyyyMMdd-HHmm').format(generatedAt);
    return '${sacco.isEmpty ? 'sacco' : sacco}-$fileSuffix-$date';
  }
}

class StaffReportSection {
  const StaffReportSection(this.title, this.metrics);

  final String title;
  final List<StaffReportMetric> metrics;
}

class StaffReportMetric {
  const StaffReportMetric._(
      this.label, this.value, this.isMoney, this.displayValue);

  factory StaffReportMetric.money(String label, num value) =>
      StaffReportMetric._(label, value, true, null);
  factory StaffReportMetric.count(String label, num value,
          {String? displayValue}) =>
      StaffReportMetric._(label, value, false, displayValue);

  final String label;
  final num value;
  final bool isMoney;
  final String? displayValue;
}

class StaffReportExporter {
  static final _dateTimeFormat = DateFormat('dd MMM yyyy, HH:mm');
  static final _numberFormat = NumberFormat('#,##0.##');

  Future<Uint8List> buildA4Pdf(StaffSummaryReport report) async {
    final theme = await PdfFontTheme.load();
    final document = pw.Document(
      title: '${report.saccoName} ${report.reportTitle}',
      author: report.generatedBy,
      creator: 'Tereka Staff App',
    );
    const primary = PdfColor.fromInt(0xFF3730A3);
    const lightPrimary = PdfColor.fromInt(0xFFEEF2FF);
    const border = PdfColor.fromInt(0xFFE2E8F0);
    const muted = PdfColor.fromInt(0xFF64748B);

    document.addPage(
      pw.MultiPage(
        theme: theme,
        pageFormat: PdfPageFormat.a4,
        margin: const pw.EdgeInsets.fromLTRB(36, 36, 36, 32),
        header: (context) => pw.Container(
          padding: const pw.EdgeInsets.only(bottom: 12),
          decoration: const pw.BoxDecoration(
            border: pw.Border(bottom: pw.BorderSide(color: border)),
          ),
          child: pw.Row(
            mainAxisAlignment: pw.MainAxisAlignment.spaceBetween,
            children: [
              pw.Text('TEREKA',
                  style: const pw.TextStyle(
                      color: primary,
                      fontSize: 11,
                      fontWeight: pw.FontWeight.bold)),
              pw.Text(report.reportTitle.toUpperCase(),
                  style: const pw.TextStyle(color: muted, fontSize: 8)),
            ],
          ),
        ),
        footer: (context) => pw.Container(
          padding: const pw.EdgeInsets.only(top: 10),
          decoration: const pw.BoxDecoration(
            border: pw.Border(top: pw.BorderSide(color: border)),
          ),
          child: pw.Row(
            mainAxisAlignment: pw.MainAxisAlignment.spaceBetween,
            children: [
              pw.Text('Confidential - generated by Tereka Staff App',
                  style: const pw.TextStyle(color: muted, fontSize: 8)),
              pw.Text('Page ${context.pageNumber} of ${context.pagesCount}',
                  style: const pw.TextStyle(color: muted, fontSize: 8)),
            ],
          ),
        ),
        build: (context) => [
          pw.SizedBox(height: 20),
          pw.Text(report.saccoName,
              style: const pw.TextStyle(
                  color: primary,
                  fontSize: 24,
                  fontWeight: pw.FontWeight.bold)),
          pw.SizedBox(height: 4),
          pw.Text(report.reportSubtitle,
              style: const pw.TextStyle(color: muted, fontSize: 11)),
          pw.SizedBox(height: 16),
          pw.Container(
            width: double.infinity,
            padding: const pw.EdgeInsets.all(12),
            decoration: pw.BoxDecoration(
              color: lightPrimary,
              borderRadius: pw.BorderRadius.circular(6),
            ),
            child: pw.Row(
              mainAxisAlignment: pw.MainAxisAlignment.spaceBetween,
              children: [
                _pdfMeta(
                    'Generated', _dateTimeFormat.format(report.generatedAt)),
                _pdfMeta('Prepared by', report.generatedBy),
                _pdfMeta('Currency', report.currency),
              ],
            ),
          ),
          pw.SizedBox(height: 20),
          for (final section in report.sections) ...[
            _pdfSection(section, report.currency, primary, border),
            pw.SizedBox(height: 16),
          ],
          pw.Container(
            width: double.infinity,
            padding: const pw.EdgeInsets.all(10),
            decoration: pw.BoxDecoration(
              color: const PdfColor.fromInt(0xFFF8FAFC),
              border: pw.Border.all(color: border),
              borderRadius: pw.BorderRadius.circular(4),
            ),
            child: pw.Text(
              'This report is generated from current tenant-scoped records. Verify supporting ledgers before regulatory submission.',
              style: const pw.TextStyle(color: muted, fontSize: 8),
            ),
          ),
        ],
      ),
    );
    return document.save();
  }

  List<int> buildExcel(StaffSummaryReport report) {
    final workbook = xls.Excel.createExcel();
    final sheetName = report.fileSuffix == 'regulatory-report'
        ? 'Regulatory Report'
        : 'SACCO Summary';
    final sheet = workbook[sheetName];
    workbook.delete('Sheet1');
    workbook.setDefaultSheet(sheetName);

    final primary = xls.ExcelColor.fromHexString('3730A3');
    final white = xls.ExcelColor.fromHexString('FFFFFF');
    final light = xls.ExcelColor.fromHexString('EEF2FF');
    final borderColor = xls.ExcelColor.fromHexString('CBD5E1');
    final border = xls.Border(
      borderColorHex: borderColor,
      borderStyle: xls.BorderStyle.Thin,
    );
    final titleStyle = xls.CellStyle(
      bold: true,
      fontSize: 18,
      fontColorHex: white,
      backgroundColorHex: primary,
      horizontalAlign: xls.HorizontalAlign.Center,
      verticalAlign: xls.VerticalAlign.Center,
    );
    final sectionStyle = xls.CellStyle(
      bold: true,
      fontColorHex: primary,
      backgroundColorHex: light,
      topBorder: border,
      bottomBorder: border,
    );
    final headerStyle = xls.CellStyle(
      bold: true,
      fontColorHex: white,
      backgroundColorHex: primary,
      horizontalAlign: xls.HorizontalAlign.Center,
      topBorder: border,
      bottomBorder: border,
      leftBorder: border,
      rightBorder: border,
    );
    final bodyStyle = xls.CellStyle(
      topBorder: border,
      bottomBorder: border,
      leftBorder: border,
      rightBorder: border,
    );

    sheet.merge(
        xls.CellIndex.indexByString('A1'), xls.CellIndex.indexByString('D1'));
    sheet.updateCell(
      xls.CellIndex.indexByString('A1'),
      xls.TextCellValue('${report.saccoName} - ${report.reportTitle}'),
      cellStyle: titleStyle,
    );
    sheet.setRowHeight(0, 30);

    final metadata = [
      ['Generated', _dateTimeFormat.format(report.generatedAt)],
      ['Prepared by', report.generatedBy],
      ['Currency', report.currency],
    ];
    for (var index = 0; index < metadata.length; index++) {
      final row = index + 2;
      sheet.updateCell(
          xls.CellIndex.indexByColumnRow(columnIndex: 0, rowIndex: row),
          xls.TextCellValue(metadata[index][0]),
          cellStyle: xls.CellStyle(bold: true));
      sheet.updateCell(
          xls.CellIndex.indexByColumnRow(columnIndex: 1, rowIndex: row),
          xls.TextCellValue(metadata[index][1]));
    }

    var row = 6;
    for (var column = 0; column < 4; column++) {
      sheet.updateCell(
        xls.CellIndex.indexByColumnRow(columnIndex: column, rowIndex: row),
        xls.TextCellValue(['Section', 'Metric', 'Value', 'Unit'][column]),
        cellStyle: headerStyle,
      );
    }
    sheet.frozenRows = row + 1;

    for (final section in report.sections) {
      row++;
      sheet.merge(
        xls.CellIndex.indexByColumnRow(columnIndex: 0, rowIndex: row),
        xls.CellIndex.indexByColumnRow(columnIndex: 3, rowIndex: row),
      );
      sheet.updateCell(
        xls.CellIndex.indexByColumnRow(columnIndex: 0, rowIndex: row),
        xls.TextCellValue(section.title),
        cellStyle: sectionStyle,
      );
      for (final metric in section.metrics) {
        row++;
        final values = <xls.CellValue>[
          xls.TextCellValue(section.title),
          xls.TextCellValue(metric.label),
          metric.displayValue != null
              ? xls.TextCellValue(metric.displayValue!)
              : metric.value is int
                  ? xls.IntCellValue(metric.value.toInt())
                  : xls.DoubleCellValue(metric.value.toDouble()),
          xls.TextCellValue(metric.isMoney ? report.currency : 'Count'),
        ];
        for (var column = 0; column < values.length; column++) {
          sheet.updateCell(
            xls.CellIndex.indexByColumnRow(columnIndex: column, rowIndex: row),
            values[column],
            cellStyle: bodyStyle,
          );
        }
      }
    }

    sheet.setColumnWidth(0, 20);
    sheet.setColumnWidth(1, 34);
    sheet.setColumnWidth(2, 18);
    sheet.setColumnWidth(3, 14);
    final bytes = workbook.encode();
    if (bytes == null) throw StateError('Could not generate Excel workbook.');
    return bytes;
  }

  Future<String> saveAndShare({
    required StaffSummaryReport report,
    required List<int> bytes,
    required String extension,
    required String mimeType,
  }) async {
    return ReportFileService().saveAndShare(
      bytes: bytes,
      fileName: '${report.safeBaseName}.$extension',
      mimeType: mimeType,
      title: '${report.saccoName} ${report.reportTitle}',
    );
  }

  static pw.Widget _pdfMeta(String label, String value) => pw.Expanded(
        child: pw.Column(
          crossAxisAlignment: pw.CrossAxisAlignment.start,
          children: [
            pw.Text(label,
                style: const pw.TextStyle(
                    color: PdfColor.fromInt(0xFF64748B), fontSize: 7)),
            pw.SizedBox(height: 2),
            pw.Text(value,
                maxLines: 2,
                style: const pw.TextStyle(
                    fontSize: 9, fontWeight: pw.FontWeight.bold)),
          ],
        ),
      );

  static pw.Widget _pdfSection(StaffReportSection section, String currency,
      PdfColor primary, PdfColor border) {
    return pw.Column(
      crossAxisAlignment: pw.CrossAxisAlignment.start,
      children: [
        pw.Text(section.title,
            style: pw.TextStyle(
                color: primary, fontSize: 13, fontWeight: pw.FontWeight.bold)),
        pw.SizedBox(height: 6),
        pw.TableHelper.fromTextArray(
          headers: const ['Metric', 'Value'],
          data: section.metrics
              .map((metric) => [
                    metric.label,
                    metric.displayValue ??
                        (metric.isMoney
                            ? '$currency ${_numberFormat.format(metric.value)}'
                            : _numberFormat.format(metric.value)),
                  ])
              .toList(),
          border: pw.TableBorder.all(color: border, width: 0.6),
          headerDecoration:
              const pw.BoxDecoration(color: PdfColor.fromInt(0xFF3730A3)),
          headerStyle: const pw.TextStyle(
              color: PdfColors.white,
              fontSize: 9,
              fontWeight: pw.FontWeight.bold),
          cellStyle: const pw.TextStyle(fontSize: 9),
          cellPadding:
              const pw.EdgeInsets.symmetric(horizontal: 8, vertical: 6),
          columnWidths: const {
            0: pw.FlexColumnWidth(2.2),
            1: pw.FlexColumnWidth(1),
          },
          cellAlignments: const {
            0: pw.Alignment.centerLeft,
            1: pw.Alignment.centerRight,
          },
          oddRowDecoration:
              const pw.BoxDecoration(color: PdfColor.fromInt(0xFFF8FAFC)),
        ),
      ],
    );
  }
}
