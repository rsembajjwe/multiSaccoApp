import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/format.dart';
import '../../core/widgets/error_retry.dart';
import '../../core/widgets/skeleton.dart';
import '../../core/widgets/ui.dart';
import '../../domain/models.dart';
import '../../providers.dart';
import '../interest/interest_screen.dart';
import '../accounting/accounting_operations_screen.dart';
import 'regulatory_report_screen.dart';
import 'staff_report_export.dart';

/// A reporting overview of the SACCO: membership, member funds, the loan
/// portfolio (with arrears), income from interest, and operations.
class ReportsScreen extends ConsumerWidget {
  const ReportsScreen({super.key, this.embedded = false});

  final bool embedded;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final statusAsync = ref.watch(saccoStatusProvider);
    final summaryAsync = ref.watch(loanPortfolioSummaryProvider);
    final interestAsync = ref.watch(interestByYearProvider);
    final productsAsync = ref.watch(financialProductsProvider);
    final depositReportAsync = ref.watch(fundDepositReportProvider);
    final subscriptions = ref.watch(subscriptionsProvider).asData?.value;
    final subscriptionExpired = subscriptions != null &&
        subscriptions.isNotEmpty &&
        (subscriptions.first.status == 'expired' ||
            subscriptions.first.lifecycleState == 'expired');
    if (subscriptionExpired) {
      return Scaffold(
        appBar: embedded ? null : AppBar(title: const Text('Reports')),
        body: const Center(
          child: Padding(
            padding: EdgeInsets.all(24),
            child: EmptyState(
              icon: Icons.lock_clock_outlined,
              message:
                  'Reports are locked because the SACCO subscription has expired. Renew the subscription to continue.',
            ),
          ),
        ),
      );
    }
    return Scaffold(
      appBar: embedded ? null : AppBar(title: const Text('Reports')),
      body: statusAsync.when(
        loading: () => const ListSkeleton(),
        error: (e, _) => ErrorRetry(
          message: 'Could not load reports.',
          detail: '$e',
          onRetry: () => ref.invalidate(saccoStatusProvider),
        ),
        data: (st) {
          final summary = summaryAsync.asData?.value;
          final openCount = summary?.openLoanCount ?? 0;
          final disbursed = summary?.disbursedOpen ?? 0;
          final arrearsCount = summary?.arrearsCount ?? 0;
          final arrearsAmount = summary?.arrearsAmount ?? 0;
          final interestTotal = interestAsync.asData?.value
                  .fold<num>(0, (s, y) => s + y.interest) ??
              (summary?.interestTotal ?? 0);
          final fundSegments = st.memberFunds.isEmpty
              ? [
                  _Seg('Savings', st.totalSavings, const Color(0xFF0F766E)),
                  _Seg('Shares', st.totalShares, const Color(0xFF7C3AED)),
                  _Seg('Welfare', st.totalWelfare, const Color(0xFF9333EA)),
                ]
              : [
                  for (var i = 0; i < st.memberFunds.length; i++)
                    _Seg(st.memberFunds[i].name, st.memberFunds[i].balance,
                        _fundReportColor(i, st.memberFunds[i].code)),
                ];
          final memberFunds =
              fundSegments.fold<num>(0, (s, fund) => s + fund.value);
          final inactive = (st.members - st.activeMembers).clamp(0, st.members);
          final session = ref.watch(sessionProvider).asData?.value;
          final products =
              productsAsync.asData?.value ?? const <FinancialProduct>[];
          final contributionProducts = products
              .where((product) =>
                  product.status == 'active' && product.productType != 'loan')
              .toList();
          final loanProducts = products
              .where((product) =>
                  product.status == 'active' && product.productType == 'loan')
              .toList();

          return RefreshIndicator(
            onRefresh: () async {
              ref.invalidate(saccoStatusProvider);
              ref.invalidate(loanPortfolioSummaryProvider);
              ref.invalidate(interestByYearProvider);
              ref.invalidate(financialProductsProvider);
              ref.invalidate(fundDepositReportProvider);
            },
            child: ListView(
              padding: const EdgeInsets.all(16),
              children: [
                // Headline
                Row(
                  children: [
                    Expanded(
                      child: BalanceCard(
                          label: 'Member funds',
                          value: Fmt.money(memberFunds),
                          icon: Icons.account_balance_wallet_outlined,
                          color: const Color(0xFF0F766E)),
                    ),
                    const SizedBox(width: 12),
                    Expanded(
                      child: BalanceCard(
                          label: 'Loan portfolio',
                          value: Fmt.money(st.loanPortfolio),
                          icon: Icons.account_balance_outlined,
                          color: const Color(0xFFB91C1C)),
                    ),
                  ],
                ),
                const SizedBox(height: 16),
                if (canExportStaffReports(session)) ...[
                  SectionCard(
                    title: 'Report exports',
                    child: Column(
                      children: [
                        SizedBox(
                          width: double.infinity,
                          child: FilledButton.icon(
                            onPressed: () => _exportReport(
                              context,
                              st,
                              summary,
                              interestTotal,
                              memberFunds,
                              products,
                              depositReportAsync.asData?.value,
                              session!,
                              pdf: true,
                            ),
                            icon: const Icon(Icons.picture_as_pdf_outlined),
                            label: const Text('Export A4 PDF'),
                          ),
                        ),
                        const SizedBox(height: 8),
                        SizedBox(
                          width: double.infinity,
                          child: OutlinedButton.icon(
                            onPressed: () => _exportReport(
                              context,
                              st,
                              summary,
                              interestTotal,
                              memberFunds,
                              products,
                              depositReportAsync.asData?.value,
                              session!,
                              pdf: false,
                            ),
                            icon: const Icon(Icons.table_view_outlined),
                            label: const Text('Export Excel (.xlsx)'),
                          ),
                        ),
                        const SizedBox(height: 8),
                        TextButton.icon(
                          onPressed: () => Navigator.of(context).push(
                            MaterialPageRoute(
                              builder: (_) => const RegulatoryReportScreen(),
                            ),
                          ),
                          icon: const Icon(Icons.assessment_outlined),
                          label: const Text('Open regulatory report'),
                        ),
                        const SizedBox(height: 6),
                        Text(
                          'Files are generated on this device and opened in the Android share/save sheet.',
                          style: Theme.of(context).textTheme.bodySmall,
                        ),
                      ],
                    ),
                  ),
                  const SizedBox(height: 16),
                ],
                SectionCard(
                  title: 'Membership',
                  child: Column(
                    children: [
                      KeyValueRow('Total members', Fmt.number(st.members),
                          emphasize: true),
                      KeyValueRow('Active', Fmt.number(st.activeMembers)),
                      KeyValueRow('Inactive', Fmt.number(inactive)),
                    ],
                  ),
                ),
                const SizedBox(height: 16),
                SectionCard(
                  title: 'Member funds',
                  child: Column(
                    children: [
                      _CompositionBar(
                        segments: fundSegments,
                      ),
                      const SizedBox(height: 12),
                      for (final fund in fundSegments)
                        KeyValueRow(fund.label, Fmt.money(fund.value)),
                      const Divider(height: 20),
                      KeyValueRow('Total', Fmt.money(memberFunds),
                          emphasize: true),
                    ],
                  ),
                ),
                const SizedBox(height: 16),
                SectionCard(
                  title: 'Fund products',
                  child: contributionProducts.isEmpty
                      ? const Text(
                          'No active contribution products configured.')
                      : Column(
                          children: [
                            for (final product in contributionProducts)
                              KeyValueRow(
                                '${Fmt.label(product.productType)} / ${product.name}',
                                Fmt.money(product.totalBalance),
                              ),
                          ],
                        ),
                ),
                const SizedBox(height: 16),
                _FundDepositModes(report: depositReportAsync),
                if (loanProducts.isNotEmpty) ...[
                  const SizedBox(height: 16),
                  SectionCard(
                    title: 'Loan products',
                    child: Column(
                      children: [
                        for (final product in loanProducts)
                          KeyValueRow(product.name, product.interestLabel),
                      ],
                    ),
                  ),
                ],
                const SizedBox(height: 16),
                SectionCard(
                  title: 'Loan portfolio',
                  child: Column(
                    children: [
                      KeyValueRow(
                          'Outstanding balance', Fmt.money(st.loanPortfolio),
                          emphasize: true),
                      KeyValueRow('Open loans', Fmt.number(openCount)),
                      KeyValueRow(
                          'Principal disbursed (open)', Fmt.money(disbursed)),
                      KeyValueRow('Loans in arrears',
                          '$arrearsCount · ${Fmt.money(arrearsAmount)}'),
                      if (summaryAsync.isLoading)
                        const Padding(
                          padding: EdgeInsets.only(top: 8),
                          child: Text('Loading loan details…',
                              style: TextStyle(fontSize: 12)),
                        ),
                    ],
                  ),
                ),
                const SizedBox(height: 16),
                Card(
                  child: InkWell(
                    borderRadius: BorderRadius.circular(16),
                    onTap: () => Navigator.of(context).push(MaterialPageRoute(
                        builder: (_) => const InterestScreen())),
                    child: Padding(
                      padding: const EdgeInsets.all(16),
                      child: Row(
                        children: [
                          Container(
                            padding: const EdgeInsets.all(10),
                            decoration: BoxDecoration(
                              color: const Color(0xFF16A34A)
                                  .withValues(alpha: 0.13),
                              borderRadius: BorderRadius.circular(12),
                            ),
                            child: const Icon(Icons.trending_up,
                                color: Color(0xFF16A34A)),
                          ),
                          const SizedBox(width: 14),
                          Expanded(
                            child: Column(
                              crossAxisAlignment: CrossAxisAlignment.start,
                              children: [
                                Text('Interest income',
                                    style: Theme.of(context)
                                        .textTheme
                                        .titleSmall
                                        ?.copyWith(
                                            fontWeight: FontWeight.w700)),
                                const SizedBox(height: 2),
                                Text(
                                    '${Fmt.money(interestTotal)} booked · by year',
                                    style:
                                        Theme.of(context).textTheme.bodySmall),
                              ],
                            ),
                          ),
                          Icon(Icons.chevron_right,
                              color: Theme.of(context)
                                  .colorScheme
                                  .onSurfaceVariant),
                        ],
                      ),
                    ),
                  ),
                ),
                if (session?.can('accounting:view') == true) ...[
                  const SizedBox(height: 16),
                  Card(
                    child: ListTile(
                      leading: const Icon(Icons.account_balance_outlined),
                      title: const Text('Accounting operations'),
                      subtitle: const Text(
                          'Periods, fixed assets and controlled bulk imports'),
                      trailing: const Icon(Icons.chevron_right),
                      onTap: () => Navigator.of(context).push(MaterialPageRoute(
                        builder: (_) => const AccountingOperationsScreen(),
                      )),
                    ),
                  ),
                ],
                const SizedBox(height: 16),
                SectionCard(
                  title: 'Operations',
                  child: Column(
                    children: [
                      KeyValueRow(
                          'Pending postings', Fmt.number(st.pendingPostings)),
                      KeyValueRow('Open loans', Fmt.number(st.openLoans)),
                      KeyValueRow(
                          'Open complaints', Fmt.number(st.openComplaints)),
                    ],
                  ),
                ),
                const SizedBox(height: 24),
              ],
            ),
          );
        },
      ),
    );
  }

  Future<void> _exportReport(
    BuildContext context,
    SaccoStatus status,
    LoanPortfolioSummary? loans,
    num interest,
    num memberFunds,
    List<FinancialProduct> products,
    FundDepositReport? depositReport,
    StaffSession session, {
    required bool pdf,
  }) async {
    final exporter = StaffReportExporter();
    final report = StaffSummaryReport.fromModels(
      session: session,
      status: status,
      loans: loans,
      interestIncome: interest,
      memberFunds: memberFunds,
      products: products,
      depositReport: depositReport,
    );
    try {
      final bytes =
          pdf ? await exporter.buildA4Pdf(report) : exporter.buildExcel(report);
      final path = await exporter.saveAndShare(
        report: report,
        bytes: bytes,
        extension: pdf ? 'pdf' : 'xlsx',
        mimeType: pdf
            ? 'application/pdf'
            : 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
      );
      if (!context.mounted) return;
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(content: Text('Report created: ${path.split('/').last}')),
      );
    } catch (error) {
      if (!context.mounted) return;
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(content: Text('Could not export report: $error')),
      );
    }
  }
}

class _FundDepositModes extends StatelessWidget {
  const _FundDepositModes({required this.report});

  final AsyncValue<FundDepositReport> report;

  @override
  Widget build(BuildContext context) => SectionCard(
        title: 'Fund deposits by payment mode',
        child: report.when(
          loading: () => const Padding(
            padding: EdgeInsets.symmetric(vertical: 20),
            child: Center(child: CircularProgressIndicator()),
          ),
          error: (error, _) =>
              Text('Could not load fund deposit modes: $error'),
          data: (value) {
            if (value.lines.isEmpty) {
              return const Text('No posted deposits in this reporting period.');
            }
            final grouped = <String, List<FundDepositReportLine>>{};
            for (final line in value.lines) {
              grouped
                  .putIfAbsent(
                      '${line.fundName} / ${line.productName}', () => [])
                  .add(line);
            }
            return Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  '${value.from} to ${value.to}',
                  style: Theme.of(context).textTheme.bodySmall,
                ),
                const SizedBox(height: 10),
                for (final entry in grouped.entries) ...[
                  Text(entry.key,
                      style: const TextStyle(fontWeight: FontWeight.w800)),
                  const SizedBox(height: 4),
                  for (final line in entry.value)
                    KeyValueRow(
                      '${Fmt.label(line.paymentMode)}${line.paymentLine == line.paymentMode ? '' : ' / ${Fmt.label(line.paymentLine)}'} (${line.depositCount})',
                      Fmt.money(line.amount),
                    ),
                  const Divider(height: 20),
                ],
                KeyValueRow('Total deposits', Fmt.money(value.total),
                    emphasize: true),
              ],
            );
          },
        ),
      );
}

bool canExportStaffReports(StaffSession? session) =>
    session?.can('reports:view') == true;

Color _fundReportColor(int index, String code) {
  switch (code) {
    case 'savings':
      return const Color(0xFF0F766E);
    case 'shares':
      return const Color(0xFF7C3AED);
    case 'welfare':
      return const Color(0xFF9333EA);
  }
  const colors = [
    Color(0xFF64748B),
    Color(0xFF2563EB),
    Color(0xFFDB2777),
    Color(0xFF16A34A),
    Color(0xFFB45309),
  ];
  return colors[index % colors.length];
}

class _Seg {
  const _Seg(this.label, this.value, this.color);
  final String label;
  final num value;
  final Color color;
}

/// A horizontal proportion bar with a small legend.
class _CompositionBar extends StatelessWidget {
  const _CompositionBar({required this.segments});
  final List<_Seg> segments;

  @override
  Widget build(BuildContext context) {
    final total = segments.fold<num>(0, (s, e) => s + e.value);
    final scheme = Theme.of(context).colorScheme;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        ClipRRect(
          borderRadius: BorderRadius.circular(8),
          child: SizedBox(
            height: 14,
            child: total <= 0
                ? Container(color: scheme.surfaceContainerHighest)
                : Row(
                    children: segments
                        .where((s) => s.value > 0)
                        .map((s) => Expanded(
                              flex: (s.value / total * 1000)
                                  .round()
                                  .clamp(1, 1000),
                              child: Container(color: s.color),
                            ))
                        .toList(),
                  ),
          ),
        ),
        const SizedBox(height: 10),
        Wrap(
          spacing: 14,
          runSpacing: 6,
          children: segments
              .map((s) => Row(
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      Container(
                        width: 10,
                        height: 10,
                        decoration: BoxDecoration(
                            color: s.color, shape: BoxShape.circle),
                      ),
                      const SizedBox(width: 5),
                      Text(
                          '${s.label} ${total <= 0 ? '0%' : '${(s.value / total * 100).round()}%'}',
                          style: Theme.of(context).textTheme.bodySmall),
                    ],
                  ))
              .toList(),
        ),
      ],
    );
  }
}
