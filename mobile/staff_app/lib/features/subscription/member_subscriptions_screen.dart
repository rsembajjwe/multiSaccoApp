import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/format.dart';
import '../../core/widgets/paged_list.dart';
import '../../core/widgets/ui.dart';
import '../../domain/models.dart';
import '../../providers.dart';

class MemberSubscriptionsScreen extends ConsumerStatefulWidget {
  const MemberSubscriptionsScreen({
    super.key,
    required this.canManage,
    required this.canPrompt,
  });

  final bool canManage;
  final bool canPrompt;

  @override
  ConsumerState<MemberSubscriptionsScreen> createState() =>
      _MemberSubscriptionsScreenState();
}

class _MemberSubscriptionsScreenState
    extends ConsumerState<MemberSubscriptionsScreen> {
  String _filter = 'unpaid';

  @override
  Widget build(BuildContext context) {
    final summaryAsync = ref.watch(memberSubscriptionSummaryProvider);
    final namesAsync = ref.watch(memberNamesProvider);
    final names = namesAsync.asData?.value ?? const <String, String>{};
    final summary = summaryAsync.asData?.value;
    final paid = summary?.paid ?? 0;
    final unpaid = summary?.unpaid ?? 0;
    return Scaffold(
      appBar: AppBar(title: const Text('Member subscriptions')),
      body: Column(
        children: [
          Padding(
            padding: const EdgeInsets.fromLTRB(16, 12, 16, 0),
            child: Column(
              children: [
                _Summary(
                  paid: paid,
                  unpaid: unpaid,
                ),
                const SizedBox(height: 12),
                SegmentedButton<String>(
                  segments: const [
                    ButtonSegment(value: 'unpaid', label: Text('Unpaid')),
                    ButtonSegment(value: 'paid', label: Text('Paid')),
                    ButtonSegment(value: 'all', label: Text('All')),
                  ],
                  selected: {_filter},
                  onSelectionChanged: (v) => setState(() {
                    _filter = v.first;
                  }),
                ),
                if (widget.canManage || widget.canPrompt) ...[
                  const SizedBox(height: 12),
                  const SectionCard(
                    title: 'Web subscription portal',
                    child: Text(
                      'Member subscription purchases are available at globalntereka.com/portal. This mobile screen is read-only.',
                    ),
                  ),
                ],
                const SizedBox(height: 12),
              ],
            ),
          ),
          Expanded(
            child: PagedListView<MemberSubscription>(
              search: _filter,
              fetch: (page) => ref
                  .read(adminRepositoryProvider)
                  .memberSubscriptionsPage(status: _filter, page: page),
              itemBuilder: (context, sub) => _SubscriptionTile(
                subscription: sub,
                memberName: names[sub.memberId] ?? sub.memberId,
              ),
              emptyIcon: Icons.workspace_premium_outlined,
              emptyMessage: 'No member subscriptions found.',
              errorMessage: 'Could not load member subscriptions.',
            ),
          ),
        ],
      ),
    );
  }

}

class _Summary extends StatelessWidget {
  const _Summary({
    required this.paid,
    required this.unpaid,
  });
  final int paid;
  final int unpaid;

  @override
  Widget build(BuildContext context) {
    return Row(
      children: [
        Expanded(
          child: BalanceCard(
            label: 'Subscribed',
            value: '$paid',
            icon: Icons.verified_user_outlined,
            color: const Color(0xFF0F766E),
          ),
        ),
        const SizedBox(width: 12),
        Expanded(
          child: BalanceCard(
            label: 'Awaiting payment',
            value: '$unpaid',
            icon: Icons.pending_actions_outlined,
            color: const Color(0xFFB45309),
          ),
        ),
      ],
    );
  }
}

class _SubscriptionTile extends StatelessWidget {
  const _SubscriptionTile({
    required this.subscription,
    required this.memberName,
  });

  final MemberSubscription subscription;
  final String memberName;

  @override
  Widget build(BuildContext context) {
    return Card(
      child: ListTile(
        leading: const Icon(Icons.workspace_premium_outlined),
        title: Text(memberName),
        subtitle: Text(
          '${Fmt.label(subscription.status)} - balance ${Fmt.money(subscription.balanceDue)}',
        ),
        trailing: StatusChip(subscription.lifecycleState.isEmpty
            ? subscription.status
            : subscription.lifecycleState),
      ),
    );
  }
}
