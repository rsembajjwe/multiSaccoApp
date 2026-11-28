import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/format.dart';
import '../../core/widgets/error_retry.dart';
import '../../core/widgets/skeleton.dart';
import '../../core/widgets/ui.dart';
import '../../domain/models.dart';
import '../../providers.dart';
import '../transactions/member_deposit_sheet.dart';

class FundSavingsOverviewScreen extends ConsumerWidget {
  const FundSavingsOverviewScreen({
    super.key,
    required this.canManage,
    this.embedded = false,
  });

  final bool canManage;
  final bool embedded;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final status = ref.watch(saccoStatusProvider);
    return Scaffold(
      appBar:
          embedded ? null : AppBar(title: const Text('Savings by fund type')),
      floatingActionButton: canManage
          ? FloatingActionButton.extended(
              icon: const Icon(Icons.add),
              label: const Text('Post savings'),
              onPressed: () => showModalBottomSheet<void>(
                context: context,
                isScrollControlled: true,
                showDragHandle: true,
                builder: (_) => const MemberDepositSheet(
                  title: 'Post member savings',
                ),
              ),
            )
          : null,
      body: status.when(
        loading: () => const ListSkeleton(),
        error: (error, _) => ErrorRetry(
          message: 'Could not load savings by fund type.',
          detail: '$error',
          onRetry: () => ref.invalidate(saccoStatusProvider),
        ),
        data: (value) {
          final funds = _fundBalances(value);
          return RefreshIndicator(
            onRefresh: () async => ref.invalidate(saccoStatusProvider),
            child: ListView(
              padding: const EdgeInsets.fromLTRB(16, 12, 16, 96),
              children: [
                Text(
                  'Savings by fund type',
                  style: Theme.of(context)
                      .textTheme
                      .titleMedium
                      ?.copyWith(fontWeight: FontWeight.w800),
                ),
                const SizedBox(height: 4),
                Text(
                  'Balances show what members have saved in each configured fund. Cash and bank are payment channels, not savings funds.',
                  style: TextStyle(
                    fontSize: 12.5,
                    color: Theme.of(context).colorScheme.onSurfaceVariant,
                  ),
                ),
                const SizedBox(height: 14),
                if (funds.isEmpty)
                  const EmptyState(
                    icon: Icons.savings_outlined,
                    message: 'No active fund types are configured.',
                  )
                else
                  for (final fund in funds) ...[
                    _FundBalanceCard(fund: fund),
                    const SizedBox(height: 10),
                  ],
              ],
            ),
          );
        },
      ),
    );
  }
}

List<FundBalanceSummary> _fundBalances(SaccoStatus status) {
  if (status.memberFunds.isNotEmpty) return status.memberFunds;
  return [
    FundBalanceSummary(
      code: 'savings',
      name: 'Savings',
      basis: 'savings',
      system: true,
      balance: status.totalSavings,
    ),
    FundBalanceSummary(
      code: 'shares',
      name: 'Shares',
      basis: 'shares',
      system: true,
      balance: status.totalShares,
    ),
    FundBalanceSummary(
      code: 'welfare',
      name: 'Welfare',
      basis: 'welfare',
      system: true,
      balance: status.totalWelfare,
    ),
  ];
}

class _FundBalanceCard extends StatelessWidget {
  const _FundBalanceCard({required this.fund});

  final FundBalanceSummary fund;

  @override
  Widget build(BuildContext context) {
    return BalanceCard(
      label: fund.name,
      value: Fmt.money(fund.balance),
      icon: _fundIcon(fund.basis),
      color: _fundColor(fund.basis),
    );
  }
}

IconData _fundIcon(String basis) {
  switch (basis.toLowerCase()) {
    case 'shares':
      return Icons.pie_chart_outline;
    case 'welfare':
      return Icons.volunteer_activism_outlined;
    default:
      return Icons.savings_outlined;
  }
}

Color _fundColor(String basis) {
  switch (basis.toLowerCase()) {
    case 'shares':
      return const Color(0xFF7C3AED);
    case 'welfare':
      return const Color(0xFFB45309);
    default:
      return const Color(0xFF0F766E);
  }
}
