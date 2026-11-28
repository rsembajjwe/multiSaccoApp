import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:intl/intl.dart';

import '../../core/widgets/error_retry.dart';
import '../../core/auth_events.dart';
import '../../domain/models.dart';
import '../../providers.dart';

final _money = NumberFormat.currency(symbol: 'UGX ', decimalDigits: 0);

class SubscriptionScreen extends ConsumerWidget {
  const SubscriptionScreen({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final async = ref.watch(membershipProvider);
    return Scaffold(
      appBar: AppBar(title: const Text('Member app subscription')),
      body: async.when(
        loading: () => const Center(child: CircularProgressIndicator()),
        error: (error, _) => ErrorRetry(
          message: 'Could not load your subscription.',
          detail: '$error',
          onRetry: () => ref.invalidate(membershipProvider),
        ),
        data: (subscription) => _content(context, ref, subscription),
      ),
    );
  }

  Widget _content(
      BuildContext context, WidgetRef ref, MemberSubscription? subscription) {
    final active = subscription != null &&
        subscription.status == 'active' &&
        subscription.expiry != null &&
        !subscription.expiry!.isBefore(DateTime.now());
    return RefreshIndicator(
      onRefresh: () async => ref.invalidate(membershipProvider),
      child: ListView(padding: const EdgeInsets.all(16), children: [
        if (subscription != null)
          Card(
            child: Padding(
              padding: const EdgeInsets.all(16),
              child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(subscription.planName,
                        style: Theme.of(context).textTheme.titleMedium),
                    const SizedBox(height: 12),
                    _row('Status', subscription.status),
                    _row('Amount', _money.format(subscription.amount)),
                    _row('Paid', _money.format(subscription.paid)),
                    _row('Balance due', _money.format(subscription.balanceDue)),
                    if (subscription.expiry != null)
                      _row('Expires',
                          DateFormat('d MMM y').format(subscription.expiry!)),
                  ]),
            ),
          )
        else
          const Card(
              child: ListTile(
                  title: Text('No subscription is currently assigned.'))),
        const SizedBox(height: 16),
        if (active)
          FilledButton.icon(
              onPressed: () {
                subscriptionPaymentRequiredNotifier.value = false;
                context.go('/home');
              },
              icon: const Icon(Icons.arrow_forward),
              label: const Text('Continue to member app'))
        else
          const Card(
            child: Padding(
              padding: EdgeInsets.all(16),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text('Subscribe on the Tereka web portal',
                      style: TextStyle(fontWeight: FontWeight.w700)),
                  SizedBox(height: 6),
                  Text('Visit globalntereka.com/portal in your browser.'),
                ],
              ),
            ),
          ),
        const SizedBox(height: 8),
        const Text(
            'The web portal supports subscriptions for yourself or another active member. Payment is posted only after Pesapal verification.'),
      ]),
    );
  }

  Widget _row(String label, String value) => Padding(
        padding: const EdgeInsets.symmetric(vertical: 4),
        child: Row(
            mainAxisAlignment: MainAxisAlignment.spaceBetween,
            children: [
              Text(label),
              Text(value, style: const TextStyle(fontWeight: FontWeight.w600))
            ]),
      );
}
