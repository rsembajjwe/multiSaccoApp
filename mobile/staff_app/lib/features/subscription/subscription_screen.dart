import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/format.dart';
import '../../core/widgets/error_retry.dart';
import '../../core/widgets/skeleton.dart';
import '../../core/widgets/ui.dart';
import '../../domain/models.dart';
import '../../providers.dart';

class SubscriptionScreen extends ConsumerWidget {
  const SubscriptionScreen({super.key, required this.canPay});
  final bool canPay;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final subscriptions = ref.watch(subscriptionsProvider);
    return Scaffold(
      appBar: AppBar(title: const Text('Subscription')),
      body: subscriptions.when(
        loading: () => const ListSkeleton(),
        error: (error, _) => ErrorRetry(
          message: 'Could not load your subscription.',
          detail: '$error',
          onRetry: () => ref.invalidate(subscriptionsProvider),
        ),
        data: (items) {
          if (items.isEmpty) {
            return const EmptyState(
                icon: Icons.workspace_premium_outlined,
                message: 'No subscription is on file for this SACCO yet.');
          }
          final subscription = items.first;
          return RefreshIndicator(
            onRefresh: () async => ref.invalidate(subscriptionsProvider),
            child: ListView(
              padding: const EdgeInsets.all(16),
              children: [
                _StatusHeader(subscription: subscription),
                const SizedBox(height: 16),
                _CapacityCard(subscription: subscription),
                const SizedBox(height: 16),
                SectionCard(
                  title: 'Billing',
                  child: Column(children: [
                    if (subscription.tierLabel.isNotEmpty)
                      KeyValueRow('Tier', subscription.tierLabel),
                    if (subscription.billingDescription.isNotEmpty)
                      KeyValueRow('Plan', subscription.billingDescription),
                    KeyValueRow(
                        'Price per member', Fmt.money(subscription.unitPrice)),
                    KeyValueRow('Amount due this cycle',
                        Fmt.money(subscription.amount)),
                    KeyValueRow('Paid', Fmt.money(subscription.paid)),
                    KeyValueRow('Outstanding balance',
                        Fmt.money(subscription.balanceDue),
                        emphasize: true),
                    KeyValueRow(
                        'Renews / expires', Fmt.date(subscription.expiry)),
                  ]),
                ),
                const SizedBox(height: 20),
                Card(
                  child: Padding(
                    padding: const EdgeInsets.all(16),
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        const Text('Payments are managed on the web',
                            style: TextStyle(fontWeight: FontWeight.w700)),
                        const SizedBox(height: 6),
                        Text(canPay
                            ? 'Use the Tereka web portal to renew this subscription or add member capacity.'
                            : 'An authorized SACCO administrator can renew this subscription through the Tereka web portal.'),
                        const SizedBox(height: 8),
                        Text('globalntereka.com/portal',
                            style: TextStyle(
                                color: Theme.of(context).colorScheme.primary,
                                fontWeight: FontWeight.w700)),
                      ],
                    ),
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
}

class _StatusHeader extends StatelessWidget {
  const _StatusHeader({required this.subscription});
  final Subscription subscription;

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    final state = subscription.lifecycleState.isEmpty
        ? subscription.status
        : subscription.lifecycleState;
    return Container(
      padding: const EdgeInsets.all(18),
      decoration: BoxDecoration(
        gradient: LinearGradient(colors: [
          scheme.primary,
          Color.alphaBlend(Colors.black.withValues(alpha: .28), scheme.primary)
        ]),
        borderRadius: BorderRadius.circular(20),
      ),
      child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
        Row(children: [
          Icon(Icons.workspace_premium_outlined, color: scheme.onPrimary),
          const SizedBox(width: 8),
          Text('Platform subscription',
              style: TextStyle(
                  color: scheme.onPrimary, fontWeight: FontWeight.w700))
        ]),
        const SizedBox(height: 14),
        Text(Fmt.money(subscription.balanceDue),
            style: TextStyle(
                color: scheme.onPrimary,
                fontSize: 26,
                fontWeight: FontWeight.w800)),
        Text('outstanding balance',
            style: TextStyle(color: scheme.onPrimary.withValues(alpha: .85))),
        const SizedBox(height: 12),
        Text(Fmt.label(state),
            style: TextStyle(
                color: scheme.onPrimary, fontWeight: FontWeight.w600)),
      ]),
    );
  }
}

class _CapacityCard extends StatelessWidget {
  const _CapacityCard({required this.subscription});
  final Subscription subscription;

  @override
  Widget build(BuildContext context) {
    final capacity = subscription.paidMemberCapacity;
    final fraction = capacity > 0
        ? (subscription.memberCount / capacity).clamp(0.0, 1.0).toDouble()
        : 1.0;
    return SectionCard(
      title: 'Member capacity',
      child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
        KeyValueRow('Members', '${subscription.memberCount}'),
        KeyValueRow('Paid capacity', '$capacity', emphasize: true),
        const SizedBox(height: 12),
        LinearProgressIndicator(value: fraction, minHeight: 9),
        const SizedBox(height: 8),
        Text(subscription.uncoveredMembers > 0
            ? '${subscription.uncoveredMembers} member(s) require a capacity top-up.'
            : 'All members are covered.'),
      ]),
    );
  }
}
