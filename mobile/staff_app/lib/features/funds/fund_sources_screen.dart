import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/widgets/error_retry.dart';
import '../../core/widgets/skeleton.dart';
import '../../core/widgets/ui.dart';
import '../../providers.dart';

class FundSourcesScreen extends ConsumerWidget {
  const FundSourcesScreen(
      {super.key, required this.canManage, this.embedded = false});

  final bool canManage;
  final bool embedded;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final async = ref.watch(fundTypesProvider);
    return Scaffold(
      appBar: embedded ? null : AppBar(title: const Text('Fund sources')),
      body: async.when(
        loading: () => const ListSkeleton(),
        error: (error, _) => ErrorRetry(
          message: 'Could not load fund sources.',
          detail: '$error',
          onRetry: () => ref.invalidate(fundTypesProvider),
        ),
        data: (funds) {
          final sources = funds.where((fund) => fund.system).toList();
          if (sources.isEmpty) {
            return const EmptyState(
              icon: Icons.account_balance_wallet_outlined,
              message: 'Fund sources are unavailable.',
            );
          }
          return RefreshIndicator(
            onRefresh: () async => ref.invalidate(fundTypesProvider),
            child: ListView(
              padding: const EdgeInsets.fromLTRB(16, 12, 16, 24),
              children: [
                Card(
                  color: Theme.of(context).colorScheme.primaryContainer,
                  child: const Padding(
                    padding: EdgeInsets.all(14),
                    child: Text(
                      'Savings, Shares and Welfare are fixed fund sources. '
                      'Configure School Fees, Development and other offerings as products under the appropriate source.',
                    ),
                  ),
                ),
                const SizedBox(height: 8),
                for (final source in sources)
                  Card(
                    margin: const EdgeInsets.only(bottom: 8),
                    child: ListTile(
                      leading:
                          const Icon(Icons.account_balance_wallet_outlined),
                      title: Text(source.name),
                      subtitle: Text(
                        '${source.code.toUpperCase()} · Fixed source',
                      ),
                      trailing: StatusChip(
                        source.active ? 'active' : 'inactive',
                      ),
                    ),
                  ),
              ],
            ),
          );
        },
      ),
    );
  }
}
