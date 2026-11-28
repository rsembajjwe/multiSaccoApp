import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:intl/intl.dart';

import '../../domain/models.dart';
import '../../providers.dart';
import 'member_report_export.dart';

class MemberReportsScreen extends ConsumerStatefulWidget {
  const MemberReportsScreen({super.key, required this.member});

  final Member member;

  @override
  ConsumerState<MemberReportsScreen> createState() =>
      _MemberReportsScreenState();
}

class _MemberReportsScreenState extends ConsumerState<MemberReportsScreen> {
  late DateTime selectedMonth;
  String? busyReport;

  @override
  void initState() {
    super.initState();
    final now = DateTime.now();
    selectedMonth = DateTime(now.year, now.month);
  }

  StaffSession? get _session => ref.read(sessionProvider).asData?.value;

  Future<void> _exportSummary() async {
    final session = _session;
    if (session == null) return;
    await _runExport('summary', () async {
      final fundTypes = await ref.read(fundTypesProvider.future);
      final balances = await ref.read(memberFundBalancesProvider.future);
      final exposure =
          await ref.read(memberLoanExposureProvider(widget.member.id).future);
      final memberBalances = {
        for (final balance
            in balances.where((item) => item.memberId == widget.member.id))
          balance.fundCode: balance.balance,
      };
      final funds = fundTypes
          .where((fund) => fund.active)
          .map((fund) => MemberFundReportItem(
                fund.name,
                memberBalances[fund.code] ?? _legacyBalance(fund.code),
              ))
          .toList();
      if (funds.isEmpty) {
        funds.addAll([
          MemberFundReportItem('Savings', widget.member.savings),
          MemberFundReportItem('Shares', widget.member.shares),
          MemberFundReportItem('Welfare', widget.member.welfare),
        ]);
      }
      final exporter = MemberReportExporter();
      final bytes = await exporter.buildSummaryPdf(
        session: session,
        member: widget.member,
        funds: funds,
        exposure: exposure,
      );
      return exporter.saveAndSharePdf(
        session: session,
        member: widget.member,
        reportName: 'member-summary',
        bytes: bytes,
      );
    });
  }

  Future<void> _exportMonthlySavings() async {
    final session = _session;
    if (session == null) return;
    await _runExport('monthly', () async {
      final from = DateTime(selectedMonth.year, selectedMonth.month);
      final to = DateTime(selectedMonth.year, selectedMonth.month + 1)
          .subtract(const Duration(days: 1));
      final statement = await ref.read(adminRepositoryProvider).memberStatement(
            widget.member.id,
            from: from,
            to: to,
          );
      final exporter = MemberReportExporter();
      final bytes = await exporter.buildMonthlySavingsPdf(
        session: session,
        member: widget.member,
        statement: statement,
        month: selectedMonth,
      );
      return exporter.saveAndSharePdf(
        session: session,
        member: widget.member,
        reportName:
            'monthly-savings-${DateFormat('yyyy-MM').format(selectedMonth)}',
        bytes: bytes,
      );
    });
  }

  Future<void> _exportLoanHistory() async {
    final session = _session;
    if (session == null) return;
    await _runExport('loans', () async {
      final loans =
          await ref.read(memberLoansProvider(widget.member.id).future);
      final repository = ref.read(adminRepositoryProvider);
      final histories = <MemberLoanHistory>[];
      for (final loan in loans) {
        histories
            .add(MemberLoanHistory(loan, await repository.repayments(loan.id)));
      }
      final exporter = MemberReportExporter();
      final bytes = await exporter.buildLoanPaymentHistoryPdf(
        session: session,
        member: widget.member,
        histories: histories,
      );
      return exporter.saveAndSharePdf(
        session: session,
        member: widget.member,
        reportName: 'loan-payment-history',
        bytes: bytes,
      );
    });
  }

  Future<void> _runExport(
      String key, Future<String> Function() operation) async {
    setState(() => busyReport = key);
    try {
      final path = await operation();
      if (!mounted) return;
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(content: Text('PDF created: ${path.split('/').last}')),
      );
    } catch (error) {
      if (!mounted) return;
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(content: Text('Could not create report: $error')),
      );
    } finally {
      if (mounted) setState(() => busyReport = null);
    }
  }

  num _legacyBalance(String code) {
    switch (code) {
      case 'savings':
        return widget.member.savings;
      case 'shares':
        return widget.member.shares;
      case 'welfare':
        return widget.member.welfare;
      default:
        return 0;
    }
  }

  void _changeMonth(int offset) {
    setState(() {
      selectedMonth =
          DateTime(selectedMonth.year, selectedMonth.month + offset);
    });
  }

  @override
  Widget build(BuildContext context) {
    final session = ref.watch(sessionProvider).asData?.value;
    final canExport = session?.can('reports:view') == true;
    return Scaffold(
      appBar: AppBar(title: const Text('Member reports')),
      body: ListView(
        padding: const EdgeInsets.all(16),
        children: [
          Card(
            child: ListTile(
              leading: const CircleAvatar(child: Icon(Icons.person_outline)),
              title: Text(widget.member.fullName),
              subtitle: Text(widget.member.membershipNo.isEmpty
                  ? 'Selected member'
                  : widget.member.membershipNo),
            ),
          ),
          if (!canExport) ...[
            const SizedBox(height: 16),
            const Card(
              child: Padding(
                padding: EdgeInsets.all(16),
                child: Text(
                    'The reports:view permission is required to export member reports.'),
              ),
            ),
          ] else ...[
            const SizedBox(height: 16),
            _ReportCard(
              icon: Icons.summarize_outlined,
              title: 'Member summary report',
              description:
                  'Total savings, every fund balance, loan balance and other liabilities.',
              buttonLabel: 'Export summary PDF',
              busy: busyReport == 'summary',
              disabled: busyReport != null,
              onPressed: _exportSummary,
            ),
            const SizedBox(height: 12),
            Card(
              child: Padding(
                padding: const EdgeInsets.all(16),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    const Text('Monthly savings report',
                        style: TextStyle(fontWeight: FontWeight.w700)),
                    const SizedBox(height: 4),
                    const Text(
                        'Savings deposits, withdrawals and running balance for the selected month.'),
                    const SizedBox(height: 12),
                    Row(
                      children: [
                        IconButton(
                          tooltip: 'Previous month',
                          onPressed: () => _changeMonth(-1),
                          icon: const Icon(Icons.chevron_left),
                        ),
                        Expanded(
                          child: Text(
                            DateFormat('MMMM yyyy').format(selectedMonth),
                            textAlign: TextAlign.center,
                            style: const TextStyle(fontWeight: FontWeight.w700),
                          ),
                        ),
                        IconButton(
                          tooltip: 'Next month',
                          onPressed: DateTime(selectedMonth.year,
                                      selectedMonth.month + 1)
                                  .isAfter(DateTime.now())
                              ? null
                              : () => _changeMonth(1),
                          icon: const Icon(Icons.chevron_right),
                        ),
                      ],
                    ),
                    const SizedBox(height: 8),
                    SizedBox(
                      width: double.infinity,
                      child: FilledButton.icon(
                        onPressed:
                            busyReport == null ? _exportMonthlySavings : null,
                        icon: busyReport == 'monthly'
                            ? const SizedBox.square(
                                dimension: 18,
                                child:
                                    CircularProgressIndicator(strokeWidth: 2))
                            : const Icon(Icons.picture_as_pdf_outlined),
                        label: const Text('Export monthly PDF'),
                      ),
                    ),
                  ],
                ),
              ),
            ),
            const SizedBox(height: 12),
            _ReportCard(
              icon: Icons.payments_outlined,
              title: 'Detailed loan payment history',
              description:
                  'Every loan with amount borrowed, balance and chronological payment transactions.',
              buttonLabel: 'Export loan history PDF',
              busy: busyReport == 'loans',
              disabled: busyReport != null,
              onPressed: _exportLoanHistory,
            ),
          ],
        ],
      ),
    );
  }
}

class _ReportCard extends StatelessWidget {
  const _ReportCard({
    required this.icon,
    required this.title,
    required this.description,
    required this.buttonLabel,
    required this.busy,
    required this.disabled,
    required this.onPressed,
  });

  final IconData icon;
  final String title;
  final String description;
  final String buttonLabel;
  final bool busy;
  final bool disabled;
  final VoidCallback onPressed;

  @override
  Widget build(BuildContext context) => Card(
        child: Padding(
          padding: const EdgeInsets.all(16),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Icon(icon, color: Theme.of(context).colorScheme.primary),
              const SizedBox(height: 10),
              Text(title, style: const TextStyle(fontWeight: FontWeight.w700)),
              const SizedBox(height: 4),
              Text(description),
              const SizedBox(height: 12),
              SizedBox(
                width: double.infinity,
                child: FilledButton.icon(
                  onPressed: disabled ? null : onPressed,
                  icon: busy
                      ? const SizedBox.square(
                          dimension: 18,
                          child: CircularProgressIndicator(strokeWidth: 2))
                      : const Icon(Icons.picture_as_pdf_outlined),
                  label: Text(buttonLabel),
                ),
              ),
            ],
          ),
        ),
      );
}
