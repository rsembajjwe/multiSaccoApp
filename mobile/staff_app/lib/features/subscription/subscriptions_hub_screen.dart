import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../providers.dart';
import 'member_subscriptions_screen.dart';
import 'subscription_screen.dart';

class SubscriptionsHubScreen extends ConsumerWidget {
  const SubscriptionsHubScreen({
    super.key,
    required this.canViewSubscription,
    required this.canPaySubscription,
    required this.canViewMemberSubscriptions,
    required this.canManageMemberSubscriptions,
    required this.canPromptMemberSubscriptions,
    required this.canManageNotifications,
  });

  final bool canViewSubscription;
  final bool canPaySubscription;
  final bool canViewMemberSubscriptions;
  final bool canManageMemberSubscriptions;
  final bool canPromptMemberSubscriptions;
  final bool canManageNotifications;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final statusAsync =
        canManageNotifications ? ref.watch(saccoStatusProvider) : null;
    return Scaffold(
      appBar: AppBar(title: const Text('Subscriptions')),
      body: ListView(
        padding: const EdgeInsets.all(16),
        children: [
          if (canViewSubscription)
            _HubTile(
              icon: Icons.workspace_premium_outlined,
              title: 'SACCO staff app subscription',
              subtitle: 'Pay the SACCO staff-access balance',
              enabled: true,
              onTap: () => Navigator.of(context).push(MaterialPageRoute(
                builder: (_) => SubscriptionScreen(canPay: canPaySubscription),
              )),
            ),
          if (canViewMemberSubscriptions || canManageMemberSubscriptions)
            _HubTile(
              icon: Icons.fact_check_outlined,
              title: 'Member app subscriptions',
              subtitle: 'Track each member’s annual app access',
              enabled: true,
              onTap: () => Navigator.of(context).push(MaterialPageRoute(
                builder: (_) => MemberSubscriptionsScreen(
                  canManage: canManageMemberSubscriptions,
                  canPrompt: canPromptMemberSubscriptions,
                ),
              )),
            ),
          if (canManageNotifications)
            _HubTile(
              icon: Icons.sms_outlined,
              title: 'SMS credits',
              subtitle: statusAsync?.maybeWhen(
                    data: (s) =>
                        '${s.smsBalance} SMS available at ${s.smsRate} each',
                    orElse: () => 'Purchases are available on the web portal',
                  ) ??
                  'Purchases are available on the web portal',
              enabled: false,
              onTap: () {},
            ),
          if (canManageNotifications)
            const Padding(
              padding: EdgeInsets.fromLTRB(16, 8, 16, 0),
              child: Text('Buy SMS credits at globalntereka.com/portal'),
            ),
        ],
      ),
    );
  }

}

class _HubTile extends StatelessWidget {
  const _HubTile({
    required this.icon,
    required this.title,
    required this.subtitle,
    required this.enabled,
    required this.onTap,
  });

  final IconData icon;
  final String title;
  final String subtitle;
  final bool enabled;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    return Card(
      child: ListTile(
        enabled: enabled,
        leading: Icon(icon),
        title: Text(title),
        subtitle: Text(subtitle),
        trailing: Icon(Icons.chevron_right, color: scheme.onSurfaceVariant),
        onTap: enabled ? onTap : null,
      ),
    );
  }
}
