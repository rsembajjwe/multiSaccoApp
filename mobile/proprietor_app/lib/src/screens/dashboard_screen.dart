import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../models.dart';
import '../providers.dart';
import '../theme.dart';
import '../widgets.dart';
import 'platform_kyc_screen.dart';
import 'advanced_reports_screen.dart';

class DashboardScreen extends ConsumerWidget {
  const DashboardScreen({
    super.key,
    required this.session,
    required this.onNavigate,
  });
  final PlatformSession session;
  final ValueChanged<int> onNavigate;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final summary = ref.watch(fleetSummaryProvider);
    return Scaffold(
      appBar: AppBar(
        title: const Text('Platform overview'),
        actions: [
          IconButton(
            tooltip: 'Refresh',
            onPressed: () => ref.invalidate(fleetSummaryProvider),
            icon: const Icon(Icons.refresh),
          ),
        ],
      ),
      body: RefreshIndicator(
        onRefresh: () async => ref.invalidate(fleetSummaryProvider),
        child: AsyncPane(
          value: summary,
          onRetry: () => ref.invalidate(fleetSummaryProvider),
          builder: (data) => ListView(
            padding: const EdgeInsets.fromLTRB(16, 10, 16, 28),
            children: [
              _Welcome(name: session.name),
              const SizedBox(height: 14),
              GridView.count(
                crossAxisCount: MediaQuery.sizeOf(context).width > 650 ? 4 : 2,
                shrinkWrap: true,
                physics: const NeverScrollableScrollPhysics(),
                mainAxisExtent: 132,
                mainAxisSpacing: 10,
                crossAxisSpacing: 10,
                children: [
                  MetricCard(
                    label: 'Registered SACCOs',
                    value: '${data.total}',
                    icon: Icons.account_balance,
                  ),
                  MetricCard(
                    label: 'Active SACCOs',
                    value: '${data.active}',
                    icon: Icons.verified_outlined,
                    tone: const Color(0xFF087F5B),
                  ),
                  MetricCard(
                    label: 'Collected value',
                    value: money(data.revenue),
                    icon: Icons.payments_outlined,
                    tone: ProprietorTheme.gold,
                  ),
                  MetricCard(
                    label: 'Outstanding',
                    value: money(data.outstanding),
                    icon: Icons.warning_amber_rounded,
                    tone: const Color(0xFFC92A2A),
                  ),
                ],
              ),
              const SizedBox(height: 14),
              Card(
                child: Padding(
                  padding: const EdgeInsets.all(14),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(
                        'Operational pulse',
                        style: Theme.of(context).textTheme.titleMedium
                            ?.copyWith(fontWeight: FontWeight.w800),
                      ),
                      const SizedBox(height: 8),
                      _PulseRow(
                        'Pending applications',
                        data.pending,
                        Icons.schedule,
                      ),
                      _PulseRow(
                        'Renewals due in 30 days',
                        data.renewalsDue,
                        Icons.event_repeat,
                      ),
                      _PulseRow(
                        'Expired subscriptions',
                        data.expired,
                        Icons.event_busy,
                      ),
                      _PulseRow(
                        'Critical SACCOs',
                        data.critical,
                        Icons.crisis_alert,
                      ),
                      _PulseRow(
                        'Approval SLA breaches',
                        data.slaBreached,
                        Icons.timer_off_outlined,
                      ),
                    ],
                  ),
                ),
              ),
              const SizedBox(height: 18),
              Text(
                'QUICK ACTIONS',
                style: Theme.of(context).textTheme.labelMedium?.copyWith(
                  fontWeight: FontWeight.w800,
                  letterSpacing: 0.9,
                  color: Theme.of(context).colorScheme.onSurfaceVariant,
                ),
              ),
              const SizedBox(height: 8),
              Column(
                children: [
                  if (session.can('tenants:manage'))
                    _QuickActionCard(
                      icon: Icons.add_business_outlined,
                      title: 'Register SACCO',
                      subtitle: 'Create and configure a new SACCO account',
                      onTap: () => onNavigate(1),
                    ),
                  if (session.can('tenants:view') &&
                      session.can('members:view'))
                    _QuickActionCard(
                      icon: Icons.fact_check_outlined,
                      title: 'SACCO & member KYC',
                      subtitle:
                          'Review groups, officials and member verification',
                      onTap: () => Navigator.push(
                        context,
                        MaterialPageRoute(
                          builder: (_) => const PlatformKycScreen(),
                        ),
                      ),
                    ),
                  if (session.can('subscriptions:view'))
                    _QuickActionCard(
                      icon: Icons.receipt_long_outlined,
                      title: 'Open billing',
                      subtitle: 'Manage subscriptions and SMS purchases',
                      onTap: () => onNavigate(2),
                    ),
                  if (session.can('reports:view'))
                    _QuickActionCard(
                      icon: Icons.insights_outlined,
                      title: 'Business reports',
                      subtitle: 'Revenue, collections and SACCO portfolio performance',
                      onTap: () => Navigator.push(
                        context,
                        MaterialPageRoute(
                          builder: (_) => AdvancedReportsScreen(session: session),
                        ),
                      ),
                    ),
                  if (session.can('tenants:manage'))
                    _QuickActionCard(
                      icon: Icons.approval_outlined,
                      title: 'Review approvals',
                      subtitle: 'Resolve pending platform requests',
                      onTap: () => onNavigate(3),
                    ),
                ],
              ),
              const SizedBox(height: 28),
            ],
          ),
        ),
      ),
    );
  }
}

class _Welcome extends StatelessWidget {
  const _Welcome({required this.name});
  final String name;

  @override
  Widget build(BuildContext context) => Container(
    padding: const EdgeInsets.all(16),
    decoration: BoxDecoration(
      gradient: const LinearGradient(
        colors: [ProprietorTheme.navy, Color(0xFF193A7A)],
      ),
      borderRadius: BorderRadius.circular(20),
    ),
    child: Row(
      children: [
        const CircleAvatar(
          radius: 22,
          backgroundColor: ProprietorTheme.gold,
          child: Icon(Icons.admin_panel_settings, color: ProprietorTheme.navy),
        ),
        const SizedBox(width: 12),
        Expanded(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Text(
                'Welcome back, ${name.isEmpty ? 'Proprietor' : name}',
                style: const TextStyle(
                  color: Colors.white,
                  fontSize: 16,
                  fontWeight: FontWeight.w800,
                ),
              ),
              const SizedBox(height: 4),
              const Text(
                'Live platform performance and attention items',
                style: TextStyle(color: Colors.white70),
              ),
            ],
          ),
        ),
      ],
    ),
  );
}

class _PulseRow extends StatelessWidget {
  const _PulseRow(this.label, this.value, this.icon);
  final String label;
  final int value;
  final IconData icon;

  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsets.symmetric(vertical: 6),
    child: Row(
      children: [
        Icon(icon, size: 20, color: ProprietorTheme.blue),
        const SizedBox(width: 10),
        Expanded(child: Text(label)),
        Text('$value', style: const TextStyle(fontWeight: FontWeight.w800)),
      ],
    ),
  );
}

class _QuickActionCard extends StatelessWidget {
  const _QuickActionCard({
    required this.icon,
    required this.title,
    required this.subtitle,
    required this.onTap,
  });

  final IconData icon;
  final String title;
  final String subtitle;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    return Padding(
      padding: const EdgeInsets.only(bottom: 8),
      child: Card(
        child: InkWell(
          borderRadius: BorderRadius.circular(18),
          onTap: onTap,
          child: Padding(
            padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 10),
            child: Row(
              children: [
                Container(
                  width: 42,
                  height: 42,
                  decoration: BoxDecoration(
                    color: scheme.primary.withValues(alpha: 0.1),
                    borderRadius: BorderRadius.circular(12),
                  ),
                  child: Icon(icon, color: scheme.primary, size: 21),
                ),
                const SizedBox(width: 12),
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(
                        title,
                        style: const TextStyle(fontWeight: FontWeight.w800),
                      ),
                      const SizedBox(height: 2),
                      Text(
                        subtitle,
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                        style: TextStyle(
                          fontSize: 11,
                          color: scheme.onSurfaceVariant,
                        ),
                      ),
                    ],
                  ),
                ),
                const SizedBox(width: 8),
                Icon(
                  Icons.arrow_forward_ios_rounded,
                  size: 14,
                  color: scheme.onSurfaceVariant,
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }
}
