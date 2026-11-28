import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:intl/intl.dart';

import '../../domain/models.dart';
import '../../providers.dart';

final _money = NumberFormat.currency(symbol: 'UGX ', decimalDigits: 0);

class LoanDetailScreen extends ConsumerWidget {
  const LoanDetailScreen({super.key, required this.loan});
  final Loan loan;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final repayments = ref.watch(loanRepaymentsProvider(loan.id));
    return Scaffold(
      appBar: AppBar(title: Text(loan.product)),
      body: RefreshIndicator(
        onRefresh: () async => ref.invalidate(loanRepaymentsProvider(loan.id)),
        child: ListView(
          padding: const EdgeInsets.all(16),
          children: [
            Card(
              child: Padding(
                padding: const EdgeInsets.all(16),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    _row(
                        'Status',
                        loan.stage?.isNotEmpty == true
                            ? loan.stage!
                            : loan.status),
                    _row('Principal', _money.format(loan.principal)),
                    _row('Outstanding balance', _money.format(loan.balance)),
                    if (loan.monthlyInstallment != null)
                      _row('Monthly instalment',
                          _money.format(loan.monthlyInstallment)),
                    if (loan.totalPayable != null)
                      _row('Total payable', _money.format(loan.totalPayable)),
                  ],
                ),
              ),
            ),
            const SizedBox(height: 20),
            const Card(
              child: ListTile(
                leading: Icon(Icons.build_circle_outlined),
                title: Text('Mobile money temporarily unavailable'),
                subtitle: Text('Contact the SACCO Treasurer to record a loan repayment while provider configuration is completed.'),
              ),
            ),
            const SizedBox(height: 12),
            Text('Payment history',
                style: Theme.of(context).textTheme.titleMedium),
            const SizedBox(height: 8),
            repayments.when(
              loading: () => const Padding(
                padding: EdgeInsets.all(24),
                child: Center(child: CircularProgressIndicator()),
              ),
              error: (e, _) => const Padding(
                padding: EdgeInsets.all(16),
                child: Text('Could not load payment history.'),
              ),
              data: (rows) {
                if (rows.isEmpty) {
                  return const Padding(
                    padding: EdgeInsets.symmetric(vertical: 24),
                    child: Center(child: Text('No payments recorded yet.')),
                  );
                }
                return Column(
                  children: rows
                      .map((r) => Card(
                            margin: const EdgeInsets.only(bottom: 8),
                            child: ListTile(
                              leading: const Icon(Icons.check_circle_outline,
                                  color: Colors.green),
                              title: Text(_money.format(r.amount)),
                              subtitle: Text([
                                if (r.channel.isNotEmpty) r.channel,
                                if (r.reference.isNotEmpty)
                                  'Ref ${r.reference}',
                                if (r.paidAt != null)
                                  DateFormat('d MMM y').format(r.paidAt!),
                              ].join(' · ')),
                            ),
                          ))
                      .toList(),
                );
              },
            ),
            const SizedBox(height: 80),
          ],
        ),
      ),
    );
  }

  Widget _row(String label, String value) => Padding(
        padding: const EdgeInsets.symmetric(vertical: 4),
        child: Row(
          mainAxisAlignment: MainAxisAlignment.spaceBetween,
          children: [
            Text(label),
            Text(value, style: const TextStyle(fontWeight: FontWeight.w600)),
          ],
        ),
      );

}
