import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:intl/intl.dart';

import '../../providers.dart';
import '../complaints/complaints_screen.dart';
import '../transactions/transactions_screen.dart';

final _money = NumberFormat.currency(symbol: 'UGX ', decimalDigits: 0);

class ReportsScreen extends ConsumerWidget {
  const ReportsScreen({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final dashboard = ref.watch(dashboardProvider);
    final funds = ref.watch(fundBalancesProvider);
    final loans = ref.watch(loansProvider);
    final statement = ref.watch(statementProvider);

    return Scaffold(
      appBar: AppBar(
        title: const Text('My reports'),
        actions: [
          IconButton(
            tooltip: 'Complaints',
            icon: const Icon(Icons.report_problem_outlined),
            onPressed: () => Navigator.of(context).push(
              MaterialPageRoute(builder: (_) => const ComplaintsScreen()),
            ),
          ),
        ],
      ),
      body: dashboard.when(
        loading: () => const Center(child: CircularProgressIndicator()),
        error: (error, _) => _ErrorView(
          detail: '$error',
          onRetry: () => ref.invalidate(dashboardProvider),
        ),
        data: (summary) {
          final loanItems = loans.asData?.value ?? const [];
          final statementItems = statement.asData?.value ?? summary.transactions;
          final totalCredits = statementItems.fold<num>(0, (sum, line) => sum + line.credit);
          final totalDebits = statementItems.fold<num>(0, (sum, line) => sum + line.debit);
          final activeLoans = loanItems.where((loan) => loan.balance > 0).length;
          final otherFunds = funds.asData?.value
                  .where((fund) => !{'savings', 'shares', 'welfare'}
                      .contains(fund.fundCode.toLowerCase()))
                  .toList() ??
              const [];

          return RefreshIndicator(
            onRefresh: () async {
              ref.invalidate(dashboardProvider);
              ref.invalidate(fundBalancesProvider);
              ref.invalidate(loansProvider);
              ref.invalidate(statementProvider);
            },
            child: ListView(
              padding: const EdgeInsets.all(16),
              children: [
                Text('Financial position', style: Theme.of(context).textTheme.titleLarge),
                const SizedBox(height: 12),
                GridView.count(
                  crossAxisCount: 2,
                  shrinkWrap: true,
                  physics: const NeverScrollableScrollPhysics(),
                  mainAxisSpacing: 10,
                  crossAxisSpacing: 10,
                  childAspectRatio: 1.45,
                  children: [
                    _MetricCard('Savings', _money.format(summary.savings), Icons.savings_outlined),
                    _MetricCard('Shares', _money.format(summary.shares), Icons.pie_chart_outline),
                    _MetricCard('Welfare', _money.format(summary.welfare), Icons.volunteer_activism_outlined),
                    _MetricCard('Loan balance', _money.format(summary.loanBalance), Icons.account_balance_outlined),
                  ],
                ),
                const SizedBox(height: 20),
                Card(
                  child: Column(
                    children: [
                      _ReportRow('Total funds held', _money.format(summary.savings + summary.shares + summary.welfare)),
                      _ReportRow('Statement credits', _money.format(totalCredits)),
                      _ReportRow('Statement debits', _money.format(totalDebits)),
                      _ReportRow('Active loans', '$activeLoans'),
                      _ReportRow('Statement entries', '${statementItems.length}'),
                    ],
                  ),
                ),
                if (otherFunds.isNotEmpty) ...[
                  const SizedBox(height: 20),
                  Text('Other funds', style: Theme.of(context).textTheme.titleMedium),
                  const SizedBox(height: 8),
                  Card(
                    child: Column(
                      children: otherFunds
                          .map((fund) => _ReportRow(_label(fund.fundCode), _money.format(fund.balance)))
                          .toList(),
                    ),
                  ),
                ],
                const SizedBox(height: 16),
                FilledButton.icon(
                  onPressed: () => Navigator.of(context).push(
                    MaterialPageRoute(builder: (_) => const TransactionsScreen()),
                  ),
                  icon: const Icon(Icons.receipt_long_outlined),
                  label: const Text('View full statement'),
                ),
              ],
            ),
          );
        },
      ),
    );
  }
}

class _MetricCard extends StatelessWidget {
  const _MetricCard(this.label, this.value, this.icon);
  final String label;
  final String value;
  final IconData icon;

  @override
  Widget build(BuildContext context) => Card(
        child: Padding(
          padding: const EdgeInsets.all(12),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            mainAxisAlignment: MainAxisAlignment.center,
            children: [
              Icon(icon, color: Theme.of(context).colorScheme.primary),
              const SizedBox(height: 8),
              Text(value, style: const TextStyle(fontWeight: FontWeight.w700)),
              Text(label, style: Theme.of(context).textTheme.bodySmall),
            ],
          ),
        ),
      );
}

class _ReportRow extends StatelessWidget {
  const _ReportRow(this.label, this.value);
  final String label;
  final String value;

  @override
  Widget build(BuildContext context) => ListTile(
        dense: true,
        title: Text(label),
        trailing: Text(value, style: const TextStyle(fontWeight: FontWeight.w600)),
      );
}

class _ErrorView extends StatelessWidget {
  const _ErrorView({required this.detail, required this.onRetry});
  final String detail;
  final VoidCallback onRetry;

  @override
  Widget build(BuildContext context) => Center(
        child: Padding(
          padding: const EdgeInsets.all(24),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              const Text('Could not load your report.'),
              const SizedBox(height: 8),
              Text(detail, textAlign: TextAlign.center),
              const SizedBox(height: 12),
              FilledButton(onPressed: onRetry, child: const Text('Retry')),
            ],
          ),
        ),
      );
}

String _label(String value) => value
    .split('_')
    .where((part) => part.isNotEmpty)
    .map((part) => '${part[0].toUpperCase()}${part.substring(1)}')
    .join(' ');
