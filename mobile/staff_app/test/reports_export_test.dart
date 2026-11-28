import 'dart:convert';

import 'package:excel_community/excel_community.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:sacco_staff_app/domain/models.dart';
import 'package:sacco_staff_app/features/members/member_report_export.dart';
import 'package:sacco_staff_app/features/reports/reports_screen.dart';
import 'package:sacco_staff_app/features/reports/staff_report_export.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  test('fund deposit report preserves payment mode and provider line', () {
    final report = FundDepositReport.fromJson({
      'from': '2026-11-01',
      'to': '2026-11-30',
      'total': 250000,
      'lines': [
        {
          'fundCode': 'savings',
          'fundName': 'Savings',
          'productCode': 'SCHOOL_FEES',
          'productName': 'School Fees',
          'paymentMode': 'mobile_money',
          'paymentLine': 'mtn',
          'depositCount': 2,
          'amount': 250000,
        },
      ],
    });

    expect(report.total, 250000);
    expect(report.lines.single.productName, 'School Fees');
    expect(report.lines.single.paymentMode, 'mobile_money');
    expect(report.lines.single.paymentLine, 'mtn');
  });

  group('StaffReportExporter', () {
    final report = StaffSummaryReport(
      saccoName: 'A-Z Community Group',
      generatedBy: 'Treasurer',
      currency: 'UGX',
      generatedAt: DateTime(2026, 11, 25, 9, 30),
      sections: [
        StaffReportSection('Membership', [
          StaffReportMetric.count('Total members', 42),
        ]),
        StaffReportSection('Member funds', [
          StaffReportMetric.money('Savings', 1250000),
        ]),
      ],
    );

    test('builds an A4 PDF document', () async {
      final bytes = await StaffReportExporter().buildA4Pdf(report);

      expect(bytes.length, greaterThan(1000));
      expect(ascii.decode(bytes.take(4).toList()), '%PDF');
    });

    test('builds a styled Excel workbook with numeric values', () {
      final bytes = StaffReportExporter().buildExcel(report);
      final workbook = Excel.decodeBytes(bytes);
      final sheet = workbook['SACCO Summary'];

      expect(bytes.length, greaterThan(1000));
      expect(sheet.cell(CellIndex.indexByString('A1')).value.toString(),
          contains('A-Z Community Group'));
      expect(
          sheet.rows
              .expand((row) => row)
              .where((cell) => cell?.value is IntCellValue)
              .isNotEmpty,
          isTrue);
    });

    test('builds regulatory A4 PDF and Excel exports', () async {
      final regulatory = RegulatoryReport.fromJson({
        'generatedAt': '2026-11-25T09:30:00Z',
        'period': '2026-11',
        'consolidated': {
          'tenantName': 'A-Z Community Group',
          'memberCount': 42,
          'activeMembers': 40,
          'savings': 1250000,
          'shares': 500000,
          'welfare': 100000,
          'loanPortfolio': 900000,
          'activeLoans': 8,
          'loansAtRisk': 100000,
          'parPercent': 11,
          'expenseTotal': 50000,
          'assetCost': 300000,
          'assetNetBookValue': 250000,
          'journalEntries': 20,
          'unbalancedJournalEntries': 0,
          'reconciliationExceptions': 1,
          'openComplaints': 1,
          'openResolutions': 2,
          'complianceStatus': 'review',
          'dataProtectionEvidence': {
            'privacyRequests': 1,
            'openPrivacyRequests': 0,
            'completedPrivacyRequests': 1,
            'kycDocuments': 42,
            'kycDocumentsReviewDue': 2,
            'kycDocumentsDisposed': 0,
            'kycStorageActions': 5,
            'evidenceStatus': 'review',
          },
        },
      });
      final mapped = StaffSummaryReport.fromRegulatory(
        session: _session(const ['reports:view']),
        regulatory: regulatory,
      );
      final exporter = StaffReportExporter();
      final pdf = await exporter.buildA4Pdf(mapped);
      final excel = exporter.buildExcel(mapped);

      expect(ascii.decode(pdf.take(4).toList()), '%PDF');
      expect(
          Excel.decodeBytes(excel)['Regulatory Report']
              .rows
              .expand((row) => row)
              .any((cell) => cell?.value.toString() == '2026-11'),
          isTrue);
    });
  });

  test('report export requires reports:view', () {
    expect(canExportStaffReports(_session(const ['reports:view'])), isTrue);
    expect(canExportStaffReports(_session(const ['audit:view'])), isFalse);
    expect(canExportStaffReports(null), isFalse);
  });

  group('MemberReportExporter', () {
    final exporter = MemberReportExporter();
    final session = _session(const ['reports:view']);
    const member = Member(
      id: 'member_1',
      branchId: 'branch_1',
      nationalId: 'CF123',
      membershipNo: 'AZ-001',
      fullName: 'Example Member',
      memberType: 'individual',
      phone: '+256700000000',
      whatsapp: '',
      email: 'member@example.com',
      address: 'Kampala',
      status: 'active',
      kycStatus: 'verified',
      joiningDate: '2025-01-01',
      savings: 500000,
      shares: 200000,
      welfare: 50000,
      loanBalance: 300000,
      guaranteedLoanBalance: 100000,
    );
    const exposure = MemberLoanExposure(
      memberId: 'member_1',
      fullName: 'Example Member',
      membershipNo: 'AZ-001',
      status: 'active',
      savings: 500000,
      shares: 200000,
      welfare: 50000,
      openLoanCount: 1,
      openLoanBalance: 300000,
      guaranteedLoanBalance: 100000,
      guaranteeCeiling: 1000000,
      committedGuarantees: 100000,
      guaranteeCapacity: 900000,
      guaranteeLabels: [],
      openLoan: null,
    );
    const statement = MemberStatement(
      openSavings: 400000,
      openShares: 200000,
      openWelfare: 50000,
      closeSavings: 500000,
      closeShares: 200000,
      closeWelfare: 50000,
      lines: [
        StatementLine(
          type: 'savings_deposit',
          channel: 'cash',
          reference: 'DEP-001',
          narration: 'Monthly savings',
          amount: 100000,
          savingsMovement: 100000,
          sharesMovement: 0,
          welfareMovement: 0,
          savingsBalance: 500000,
          sharesBalance: 200000,
          welfareBalance: 50000,
          postedAt: '2026-11-10T10:00:00Z',
        ),
      ],
      csv: '',
    );
    const loan = Loan(
      id: 'loan_1',
      memberId: 'member_1',
      product: 'development_loan',
      amount: 1000000,
      balance: 300000,
      interestRate: 10,
      interestAmount: 100000,
      chargeFee: 0,
      totalPayable: 1100000,
      monthlyInstallment: 100000,
      status: 'active',
      stage: 'repayment',
      repayments: 1,
      repaymentTotal: 800000,
      scheduledInstallments: 11,
      paidInstallments: 8,
      arrearsInstallments: 0,
      arrearsAmount: 0,
      nextDueDate: '2026-12-01',
      repaymentMonths: 11,
      disbursedAt: '2026-01-01T09:00:00Z',
      createdAt: '2025-12-20T09:00:00Z',
      purpose: 'Business development',
    );
    const repayment = LoanRepayment(
      id: 'repayment_1',
      loanId: 'loan_1',
      memberId: 'member_1',
      amount: 100000,
      channel: 'cash',
      reference: 'PAY-001',
      narration: 'Monthly loan payment',
      status: 'posted',
      receivedAt: '2026-11-15T10:00:00Z',
      approvedAt: '2026-11-15T10:05:00Z',
    );

    test('builds member summary PDF', () async {
      final bytes = await exporter.buildSummaryPdf(
        session: session,
        member: member,
        funds: const [
          MemberFundReportItem('Savings', 500000),
          MemberFundReportItem('Shares', 200000),
        ],
        exposure: exposure,
      );
      expect(ascii.decode(bytes.take(4).toList()), '%PDF');
      expect(bytes.length, greaterThan(1000));
    });

    test('builds monthly savings PDF', () async {
      final bytes = await exporter.buildMonthlySavingsPdf(
        session: session,
        member: member,
        statement: statement,
        month: DateTime(2026, 11),
      );
      expect(ascii.decode(bytes.take(4).toList()), '%PDF');
      expect(bytes.length, greaterThan(1000));
    });

    test('builds detailed loan payment history PDF', () async {
      final bytes = await exporter.buildLoanPaymentHistoryPdf(
        session: session,
        member: member,
        histories: const [
          MemberLoanHistory(loan, [repayment])
        ],
      );
      expect(ascii.decode(bytes.take(4).toList()), '%PDF');
      expect(bytes.length, greaterThan(1000));
    });
  });
}

StaffSession _session(List<String> permissions) => StaffSession(
      token: 'token',
      userId: 'user',
      userName: 'Staff member',
      email: 'staff@example.com',
      phone: '',
      roleNames: const ['Staff'],
      permissions: permissions,
      saccoName: 'Test SACCO',
      tenantId: 'tenant_test',
    );
