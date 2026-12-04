import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/format.dart';
import '../../core/offline_state.dart';
import '../../core/widgets/error_retry.dart';
import '../../core/widgets/offline_read_banner.dart';
import '../../core/widgets/skeleton.dart';
import '../branches/branches_screen.dart';
import '../governance/governance_screen.dart';
import '../complaints/member_support_hub_screen.dart';
import '../audit/audit_screen.dart';
import '../oversight/oversight_hub_screen.dart';
import '../accounting/expenses_screen.dart';
import '../finance/payments_hub_screen.dart';
import '../savings/fund_savings_overview_screen.dart';
import '../savings/savings_transfers_screen.dart';
import '../loans/loans_screen.dart';
import '../members/members_screen.dart';
import '../notifications/inbox_screen.dart';
import '../notifications/notifications_screen.dart';
import '../search/global_search_screen.dart';
import '../settings/settings_screen.dart';
import '../subscription/subscriptions_hub_screen.dart';
import '../users/users_screen.dart';
import '../transactions/transactions_screen.dart';
import '../welfare/welfare_screen.dart';
import '../../domain/models.dart';
import '../../providers.dart';

/// A staff feature area, shown on the dashboard when the user holds any of
/// [perms]. [route] will point to the real screen as each section is built.
class _Section {
  const _Section(
      this.label, this.icon, this.perms, this.color, this.description,
      {required this.category});
  final String label;
  final IconData icon;
  final List<String> perms;
  final Color color;
  final String description;

  /// Dashboard group this feature is filed under (see [_categoryOrder]).
  final String category;
}

const _sections = <_Section>[
  _Section(
      'Members',
      Icons.groups_outlined,
      ['members:view', 'members:create', 'members:approve'],
      Color(0xFF0F766E),
      'Balances, statements & KYC',
      category: 'Members'),
  _Section('Transactions', Icons.receipt_long_outlined, ['transactions:view'],
      Color(0xFF3730A3), 'Ledger, withdrawals and approvals',
      category: 'Finance'),
  _Section('Match & reconcile', Icons.rule_outlined, ['accounting:view'],
      Color(0xFF0E7490), 'Match and reconcile member payments',
      category: 'Finance'),
  _Section(
      'Loans',
      Icons.account_balance_outlined,
      ['loans:view', 'loans:approve', 'loans:disburse', 'loans:create'],
      Color(0xFFB91C1C),
      'Loan book, schedules & payments',
      category: 'Loans'),
  _Section('Savings', Icons.savings_outlined, ['accounting:view'],
      Color(0xFF0D9488), 'Savings balances by fund type and product',
      category: 'Finance'),
  _Section('Expenses', Icons.receipt_long_outlined, ['accounting:view'],
      Color(0xFFB45309), 'SACCO expenses and supporting records',
      category: 'Finance'),
  _Section('Fund transfers', Icons.swap_horiz_outlined,
      ['savings-transfer:view'], Color(0xFF7C3AED),
      'Treasurer product-to-product transfers', category: 'Finance'),
  _Section(
      'Welfare',
      Icons.volunteer_activism_outlined,
      ['welfare:view', 'welfare:manage'],
      Color(0xFF9333EA),
      'Member welfare claims',
      category: 'Welfare & dues'),
  _Section(
      'Subscriptions',
      Icons.workspace_premium_outlined,
      [
        'subscriptions:view',
        'notifications:sms-manage',
        'member-subscription:view',
        'member-subscription:manage'
      ],
      Color(0xFF0D9488),
      'Platform, member dues & SMS',
      category: 'Welfare & dues'),
  _Section(
      'Member support',
      Icons.forum_outlined,
      ['complaints:view', 'complaints:manage'],
      Color(0xFFDB2777),
      'Complaints & support chat',
      category: 'Member support'),
  _Section('Governance', Icons.gavel_outlined, ['governance:view'],
      Color(0xFF0891B2), 'Board & AGM meetings and resolutions',
      category: 'Members'),
  _Section(
      'Reports',
      Icons.insights_outlined,
      ['reports:view', 'audit:view', 'notifications:view'],
      Color(0xFF0369A1),
      'SACCO reports, PDF/Excel exports, regulatory returns & audit',
      category: 'Oversight'),
  _Section('SMS', Icons.sms_outlined, ['notifications:sms-manage'],
      Color(0xFF7C3AED), 'Send bulk messages and manage scheduled SMS',
      category: 'Member support'),
  _Section(
      'Users & Roles',
      Icons.manage_accounts_outlined,
      ['users:view', 'roles:view'],
      Color(0xFF7C3AED),
      'Staff directory & permissions',
      category: 'Administration'),
  _Section('Branches', Icons.account_tree_outlined, ['branches:view'],
      Color(0xFF0E7490), 'SACCO branch directory',
      category: 'Administration'),
];

class DashboardScreen extends ConsumerWidget {
  const DashboardScreen({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final async = ref.watch(sessionProvider);
    final unread = ref
            .watch(myNotificationsProvider)
            .asData
            ?.value
            .where((n) => !n.isRead)
            .length ??
        0;
    return Scaffold(
      appBar: AppBar(
        title: const Text('Dashboard'),
        actions: [
          IconButton(
            tooltip: 'Notifications',
            icon: unread > 0
                ? Badge.count(
                    count: unread,
                    child: const Icon(Icons.notifications_none_outlined),
                  )
                : const Icon(Icons.notifications_none_outlined),
            onPressed: () => Navigator.of(context)
                .push(MaterialPageRoute(builder: (_) => const InboxScreen())),
          ),
          IconButton(
            tooltip: 'Search',
            icon: const Icon(Icons.search),
            onPressed: () => Navigator.of(context).push(
                MaterialPageRoute(builder: (_) => const GlobalSearchScreen())),
          ),
          IconButton(
            tooltip: 'Settings',
            icon: const Icon(Icons.settings_outlined),
            onPressed: () => Navigator.of(context).push(
                MaterialPageRoute(builder: (_) => const SettingsScreen())),
          ),
        ],
      ),
      body: async.when(
        loading: () => const DashboardSkeleton(),
        error: (e, _) => ErrorRetry(
          message: 'Could not load your account.',
          detail: '$e',
          onRetry: () => ref.invalidate(sessionProvider),
        ),
        data: (s) => RefreshIndicator(
          onRefresh: () async {
            ref.invalidate(sessionProvider);
            ref.invalidate(saccoStatusProvider);
            ref.invalidate(myNotificationsProvider);
            if (s.can('loans:view')) {
              ref.invalidate(loanPortfolioSummaryProvider);
            }
            if (s.can('accounting:view')) {
              ref.invalidate(reconciliationProvider);
            }
          },
          child: ListView(
            padding: const EdgeInsets.fromLTRB(16, 8, 16, 28),
            children: [
              _Header(session: s),
              ValueListenableBuilder<OfflineReadState?>(
                valueListenable: offlineReadNotifier,
                builder: (context, offline, _) => offline == null
                    ? const SizedBox.shrink()
                    : Padding(
                        padding: const EdgeInsets.only(top: 12),
                        child: OfflineReadBanner(state: offline),
                      ),
              ),
              if (s.can('operations:view')) ...[
                const SizedBox(height: 18),
                const _SectionTitle('SACCO status'),
                const SizedBox(height: 10),
                const _StatusSummary(),
                const SizedBox(height: 12),
                _OperationsAlerts(canViewLoans: s.can('loans:view')),
              ],
              const SizedBox(height: 20),
              const _SectionTitle('Operations'),
              const SizedBox(height: 8),
              _SectionGrid(session: s),
              if (s.can('audit:view')) ...[
                const SizedBox(height: 20),
                Row(
                  children: [
                    Expanded(
                      child: Text('Recent activity',
                          style: Theme.of(context).textTheme.titleMedium),
                    ),
                    TextButton(
                      onPressed: () => Navigator.of(context).push(
                          MaterialPageRoute(
                              builder: (_) => const AuditScreen())),
                      child: const Text('View all'),
                    ),
                  ],
                ),
                const SizedBox(height: 4),
                const _RecentActivity(),
              ],
            ],
          ),
        ),
      ),
    );
  }
}

class _Header extends StatelessWidget {
  const _Header({required this.session});
  final StaffSession session;

  String _greeting() {
    final h = DateTime.now().hour;
    if (h < 12) return 'Good morning';
    if (h < 17) return 'Good afternoon';
    return 'Good evening';
  }

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    final name = session.userName.isEmpty ? 'Welcome' : session.userName;
    final roles = session.roleNames;
    return Container(
      width: double.infinity,
      padding: const EdgeInsets.all(14),
      decoration: BoxDecoration(
        gradient: LinearGradient(
          begin: Alignment.topLeft,
          end: Alignment.bottomRight,
          colors: [
            scheme.primary,
            Color.alphaBlend(
                Colors.black.withValues(alpha: 0.28), scheme.primary),
          ],
        ),
        borderRadius: BorderRadius.circular(20),
      ),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Container(
            width: 38,
            height: 38,
            padding: const EdgeInsets.all(7),
            decoration: BoxDecoration(
              color: scheme.onPrimary.withValues(alpha: 0.18),
              borderRadius: BorderRadius.circular(12),
            ),
            child: Image.asset('assets/icon/splash_logo.png',
                fit: BoxFit.contain,
                errorBuilder: (_, __, ___) => Icon(Icons.account_balance,
                    color: scheme.onPrimary, size: 22)),
          ),
          const SizedBox(width: 11),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              mainAxisSize: MainAxisSize.min,
              children: [
                Text(_greeting(),
                    style: TextStyle(
                        color: scheme.onPrimary.withValues(alpha: 0.85),
                        fontSize: 11)),
                Text(name,
                    maxLines: 2,
                    overflow: TextOverflow.ellipsis,
                    style: TextStyle(
                        color: scheme.onPrimary,
                        fontSize: 16,
                        fontWeight: FontWeight.w800,
                        height: 1.15)),
                if (session.saccoName.isNotEmpty)
                  Text(session.saccoName,
                      maxLines: 2,
                      overflow: TextOverflow.ellipsis,
                      style: TextStyle(
                          color: scheme.onPrimary.withValues(alpha: 0.85),
                          fontSize: 11.5)),
                if (roles.isNotEmpty) ...[
                  const SizedBox(height: 6),
                  Align(
                    alignment: Alignment.centerLeft,
                    child: Container(
                      padding: const EdgeInsets.symmetric(
                          horizontal: 9, vertical: 3),
                      decoration: BoxDecoration(
                        color: scheme.onPrimary.withValues(alpha: 0.16),
                        borderRadius: BorderRadius.circular(20),
                      ),
                      child: Text(
                        roles.length == 1
                            ? roles.first
                            : '${roles.first} +${roles.length - 1}',
                        maxLines: 2,
                        overflow: TextOverflow.ellipsis,
                        style:
                            TextStyle(color: scheme.onPrimary, fontSize: 10.5),
                      ),
                    ),
                  ),
                ],
              ],
            ),
          ),
        ],
      ),
    );
  }
}

const _categoryOrder = <String>[
  'Finance',
  'Loans',
  'Welfare & dues',
  'Member support',
  'Members',
  'Oversight',
  'Administration',
];

class _SectionGrid extends StatelessWidget {
  const _SectionGrid({required this.session});
  final StaffSession session;

  @override
  Widget build(BuildContext context) {
    final visible = _sections.where((s) => session.canAny(s.perms)).toList();
    if (visible.isEmpty) {
      return const Padding(
        padding: EdgeInsets.symmetric(vertical: 24),
        child: Center(
            child: Text('No operations are available for your role yet.')),
      );
    }
    final scheme = Theme.of(context).colorScheme;
    final ordered = <String>[
      ..._categoryOrder,
      ...visible
          .map((s) => s.category)
          .where((c) => !_categoryOrder.contains(c)),
    ];
    final groups = <Widget>[];
    for (final category in ordered) {
      final items = visible.where((s) => s.category == category).toList();
      if (items.isEmpty) continue;
      groups.add(
        Theme(
          data: Theme.of(context).copyWith(dividerColor: Colors.transparent),
          child: ExpansionTile(
            initiallyExpanded: true,
            dense: true,
            minTileHeight: 40,
            tilePadding: const EdgeInsets.symmetric(horizontal: 2),
            childrenPadding: EdgeInsets.zero,
            title: Text(
              category.toUpperCase(),
              style: TextStyle(
                fontSize: 11.5,
                fontWeight: FontWeight.w700,
                letterSpacing: 0.6,
                color: scheme.onSurfaceVariant,
              ),
            ),
            children: [
              GridView.builder(
                shrinkWrap: true,
                physics: const NeverScrollableScrollPhysics(),
                padding: const EdgeInsets.only(bottom: 10),
                gridDelegate: const SliverGridDelegateWithFixedCrossAxisCount(
                  crossAxisCount: 1,
                  mainAxisExtent: 78,
                  mainAxisSpacing: 8,
                ),
                itemCount: items.length,
                itemBuilder: (_, index) =>
                    _DashTile(section: items[index], session: session),
              ),
            ],
          ),
        ),
      );
    }
    return Column(children: groups);
  }
}

class _DashTile extends StatelessWidget {
  const _DashTile({required this.section, required this.session});
  final _Section section;
  final StaffSession session;

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    final s = section;
    return Card(
      margin: EdgeInsets.zero,
      child: InkWell(
        borderRadius: BorderRadius.circular(18),
        onTap: () => Navigator.of(context)
            .push(MaterialPageRoute(builder: (_) => _screenFor(s, session))),
        child: Padding(
          padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 10),
          child: Row(
            children: [
              Container(
                width: 42,
                height: 42,
                decoration: BoxDecoration(
                  color: s.color.withValues(alpha: 0.13),
                  borderRadius: BorderRadius.circular(12),
                ),
                child: Icon(s.icon, color: s.color, size: 21),
              ),
              const SizedBox(width: 12),
              Expanded(
                child: Column(
                  mainAxisAlignment: MainAxisAlignment.center,
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      s.label,
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: Theme.of(context).textTheme.titleSmall?.copyWith(
                            fontWeight: FontWeight.w800,
                            letterSpacing: -0.15,
                          ),
                    ),
                    const SizedBox(height: 2),
                    Text(
                      s.description,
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
                color: scheme.onSurfaceVariant.withValues(alpha: 0.7),
              ),
            ],
          ),
        ),
      ),
    );
  }
}

class _SectionTitle extends StatelessWidget {
  const _SectionTitle(this.label);

  final String label;

  @override
  Widget build(BuildContext context) => Text(
        label.toUpperCase(),
        style: Theme.of(context).textTheme.labelMedium?.copyWith(
              fontWeight: FontWeight.w800,
              letterSpacing: 0.9,
              color: Theme.of(context).colorScheme.onSurfaceVariant,
            ),
      );
}

Widget _screenFor(_Section s, StaffSession session) {
  switch (s.label) {
    case 'Members':
      return const MembersScreen();
    case 'Loans':
      return const LoansScreen();
    case 'Transactions':
      return const TransactionsScreen();
    case 'Match & reconcile':
      return PaymentsHubScreen(canManage: session.can('accounting:post'));
    case 'Subscriptions':
      return SubscriptionsHubScreen(
        canViewSubscription: session.can('subscriptions:view'),
        canPaySubscription: session.can('subscriptions:manage'),
        canViewMemberSubscriptions: session.can('member-subscription:view'),
        canManageMemberSubscriptions: session.can('member-subscription:manage'),
        canPromptMemberSubscriptions:
            session.can('member-subscription:manage') ||
                session.can('member-subscription:prompt'),
        canManageNotifications: session.can('notifications:sms-manage'),
      );
    case 'Member support':
      return MemberSupportHubScreen(
          canManage: session.can('complaints:manage'));
    case 'Reports':
      return OversightHubScreen(
        canViewReports: session.can('reports:view'),
        canViewAudit: session.can('audit:view'),
        canViewNotifications: session.can('notifications:view'),
        canManageNotifications: session.can('notifications:sms-manage'),
      );
    case 'SMS':
      return const NotificationsScreen(canManage: true);
    case 'Welfare':
      return WelfareScreen(
        canManage: session.can('welfare:manage'),
        canApprove: session.can('welfare:approve'),
        canPay: session.can('accounting:post'),
      );
    case 'Savings':
      return FundSavingsOverviewScreen(
          canManage: session.can('accounting:post'));
    case 'Expenses':
      return ExpensesScreen(canManage: session.can('accounting:post'));
    case 'Fund transfers':
      return const SavingsTransfersScreen();
    case 'Users & Roles':
      return UsersScreen(
        canViewUsers: session.can('users:view'),
        canManageUsers: session.can('users:create'),
        canViewRoles: session.can('roles:view'),
        canCreateRoles: session.can('roles:create'),
      );
    case 'Branches':
      return BranchesScreen(
        canManage: session.can('sacco-profile:manage'),
      );
    case 'Governance':
      return const GovernanceScreen();
    default:
      return _ComingSoon(title: s.label);
  }
}

class _RecentActivity extends ConsumerWidget {
  const _RecentActivity();

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final async = ref.watch(auditEventsProvider(''));
    return async.when(
      loading: () => const Shimmer(child: SkeletonBox(height: 120, radius: 14)),
      error: (e, _) => const SizedBox.shrink(),
      data: (events) {
        if (events.isEmpty) {
          return const Card(
            child: Padding(
              padding: EdgeInsets.all(16),
              child: Text('No recent activity.'),
            ),
          );
        }
        final recent = events.take(6).toList();
        final scheme = Theme.of(context).colorScheme;
        return Card(
          child: Padding(
            padding: const EdgeInsets.symmetric(vertical: 6),
            child: Column(
              children: [
                for (var i = 0; i < recent.length; i++) ...[
                  if (i > 0) const Divider(height: 1),
                  ListTile(
                    dense: true,
                    leading:
                        Icon(Icons.history, size: 18, color: scheme.primary),
                    title: Text(Fmt.label(recent[i].action),
                        maxLines: 1, overflow: TextOverflow.ellipsis),
                    subtitle: Text(
                        '${recent[i].actorName.isEmpty ? "System" : recent[i].actorName} · ${Fmt.dateTime(recent[i].createdAt)}',
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis),
                  ),
                ],
              ],
            ),
          ),
        );
      },
    );
  }
}

class _StatusSummary extends ConsumerWidget {
  const _StatusSummary();

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final async = ref.watch(saccoStatusProvider);
    return async.when(
      loading: () => const SizedBox(
          height: 140, child: Center(child: CircularProgressIndicator())),
      error: (e, _) => Card(
        child: Padding(
          padding: const EdgeInsets.all(16),
          child: Text('Status unavailable. $e',
              style: TextStyle(color: Theme.of(context).colorScheme.error)),
        ),
      ),
      data: (st) {
        final funds = st.memberFunds.isEmpty
            ? <FundBalanceSummary>[
                FundBalanceSummary(
                    code: 'savings',
                    name: 'Savings',
                    basis: 'savings',
                    system: true,
                    balance: st.totalSavings),
                FundBalanceSummary(
                    code: 'shares',
                    name: 'Shares',
                    basis: 'shares',
                    system: true,
                    balance: st.totalShares),
                FundBalanceSummary(
                    code: 'welfare',
                    name: 'Welfare',
                    basis: 'welfare',
                    system: true,
                    balance: st.totalWelfare),
              ]
            : st.memberFunds;
        final money = <Widget>[
          for (final f in funds)
            _MoneyStripCard(f.name, Fmt.money(f.balance),
                _fundIcon(f.code, f.basis), _fundColor(f.code, f.basis)),
          _MoneyStripCard('Loans taken', Fmt.money(st.loanTaken),
              Icons.account_balance_outlined, const Color(0xFFB91C1C)),
          _MoneyStripCard('Loan balance', Fmt.money(st.loanPortfolio),
              Icons.account_balance_outlined, const Color(0xFFB91C1C)),
          _MoneyStripCard('SMS', '${st.smsBalance}', Icons.sms_outlined,
              const Color(0xFF0E7490)),
        ];
        return Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            SizedBox(
              height: 74,
              child: ListView.separated(
                scrollDirection: Axis.horizontal,
                padding: EdgeInsets.zero,
                itemCount: money.length,
                separatorBuilder: (_, __) => const SizedBox(width: 10),
                itemBuilder: (_, i) => money[i],
              ),
            ),
            const SizedBox(height: 10),
            Wrap(
              spacing: 8,
              runSpacing: 8,
              children: [
                _CountChip('Members', '${st.members}', Icons.groups_outlined),
                _CountChip(
                    'Active', '${st.activeMembers}', Icons.person_outline),
                _CountChip('Pending', '${st.pendingPostings}',
                    Icons.pending_actions_outlined),
                _CountChip(
                    'Loans', '${st.openLoans}', Icons.request_quote_outlined),
                _CountChip('Complaints', '${st.openComplaints}',
                    Icons.report_gmailerrorred_outlined),
              ],
            ),
          ],
        );
      },
    );
  }
}

class _OperationsAlerts extends ConsumerWidget {
  const _OperationsAlerts({required this.canViewLoans});

  final bool canViewLoans;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final status = ref.watch(saccoStatusProvider).asData?.value;
    final subscriptions = ref.watch(subscriptionsProvider).asData?.value;
    final reconciliation = ref.watch(reconciliationProvider).asData?.value;
    final portfolio = canViewLoans
        ? ref.watch(loanPortfolioSummaryProvider).asData?.value
        : null;

    final alerts = <_AlertItem>[];
    if (status != null) {
      if (status.smsBalance <= 20) {
        alerts.add(_AlertItem(
          icon: Icons.sms_failed_outlined,
          title: 'SMS balance is low',
          detail:
              '${status.smsBalance} SMS left. Buy SMS credits before sending member broadcasts.',
          color: const Color(0xFFB45309),
        ));
      }
      if (status.pendingPostings > 0) {
        alerts.add(_AlertItem(
          icon: Icons.pending_actions_outlined,
          title: 'Pending postings',
          detail: '${status.pendingPostings} transaction(s) need attention.',
          color: const Color(0xFFB45309),
        ));
      }
    }

    if (portfolio != null && portfolio.arrearsCount > 0) {
      alerts.add(_AlertItem(
        icon: Icons.warning_amber_outlined,
        title: 'Loans in arrears',
        detail: '${portfolio.arrearsCount} loan(s), '
            '${Fmt.money(portfolio.arrearsAmount)} overdue.',
        color: const Color(0xFFB91C1C),
      ));
    }

    if (subscriptions != null && subscriptions.isNotEmpty) {
      final sub = subscriptions.first;
      if (sub.daysToExpiry != null && sub.daysToExpiry! <= 7) {
        alerts.add(_AlertItem(
          icon: Icons.workspace_premium_outlined,
          title: 'Subscription renewal due',
          detail:
              'Staff app subscription expires in ${sub.daysToExpiry} day(s).',
          color: const Color(0xFFB45309),
        ));
      }
    }

    final exceptions = reconciliation?.summary.exceptionCount ?? 0;
    if (exceptions > 0) {
      alerts.add(_AlertItem(
        icon: Icons.fact_check_outlined,
        title: 'Reconciliation exceptions',
        detail: '$exceptions unmatched statement or ledger line(s).',
        color: const Color(0xFFB91C1C),
      ));
    }

    if (alerts.isEmpty) return const SizedBox.shrink();
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Text('Needs attention', style: Theme.of(context).textTheme.titleSmall),
        const SizedBox(height: 8),
        for (final alert in alerts.take(4))
          Padding(
            padding: const EdgeInsets.only(bottom: 8),
            child: _AlertTile(alert: alert),
          ),
      ],
    );
  }
}

class _AlertItem {
  const _AlertItem({
    required this.icon,
    required this.title,
    required this.detail,
    required this.color,
  });

  final IconData icon;
  final String title;
  final String detail;
  final Color color;
}

class _AlertTile extends StatelessWidget {
  const _AlertTile({required this.alert});
  final _AlertItem alert;

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    return Card(
      margin: EdgeInsets.zero,
      child: Padding(
        padding: const EdgeInsets.all(12),
        child: Row(
          children: [
            Container(
              padding: const EdgeInsets.all(8),
              decoration: BoxDecoration(
                color: alert.color.withValues(alpha: 0.12),
                borderRadius: BorderRadius.circular(10),
              ),
              child: Icon(alert.icon, color: alert.color, size: 18),
            ),
            const SizedBox(width: 12),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(alert.title,
                      style: const TextStyle(fontWeight: FontWeight.w700)),
                  const SizedBox(height: 2),
                  Text(alert.detail,
                      style: TextStyle(
                          fontSize: 12, color: scheme.onSurfaceVariant)),
                ],
              ),
            ),
          ],
        ),
      ),
    );
  }
}

IconData _fundIcon(String code, String basis) {
  switch (code) {
    case 'savings':
      return Icons.savings_outlined;
    case 'shares':
      return Icons.pie_chart_outline;
    case 'welfare':
      return Icons.volunteer_activism_outlined;
  }
  switch (basis) {
    case 'shares':
      return Icons.pie_chart_outline;
    case 'welfare':
      return Icons.health_and_safety_outlined;
    default:
      return Icons.account_balance_wallet_outlined;
  }
}

Color _fundColor(String code, String basis) {
  switch (code) {
    case 'savings':
      return const Color(0xFF0F766E);
    case 'shares':
      return const Color(0xFF7C3AED);
    case 'welfare':
      return const Color(0xFF9333EA);
  }
  switch (basis) {
    case 'shares':
      return const Color(0xFF2563EB);
    case 'welfare':
      return const Color(0xFFDB2777);
    default:
      return const Color(0xFF64748B);
  }
}

class _MoneyStripCard extends StatelessWidget {
  const _MoneyStripCard(this.label, this.value, this.icon, this.color);
  final String label;
  final String value;
  final IconData icon;
  final Color color;

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    return SizedBox(
      width: 150,
      child: Card(
        margin: EdgeInsets.zero,
        child: Padding(
          padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 10),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            mainAxisAlignment: MainAxisAlignment.center,
            children: [
              Row(
                children: [
                  Icon(icon, color: color, size: 15),
                  const SizedBox(width: 5),
                  Expanded(
                    child: Text(label,
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                        style: TextStyle(
                            fontSize: 11.5,
                            fontWeight: FontWeight.w600,
                            color: scheme.onSurfaceVariant)),
                  ),
                ],
              ),
              const SizedBox(height: 6),
              Text(value,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: const TextStyle(
                      fontSize: 15.5, fontWeight: FontWeight.w800)),
            ],
          ),
        ),
      ),
    );
  }
}

class _CountChip extends StatelessWidget {
  const _CountChip(this.label, this.value, this.icon);
  final String label;
  final String value;
  final IconData icon;

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 11, vertical: 7),
      decoration: BoxDecoration(
        color: scheme.surfaceContainerHighest.withValues(alpha: 0.5),
        borderRadius: BorderRadius.circular(20),
      ),
      child: Row(
        mainAxisSize: MainAxisSize.min,
        children: [
          Icon(icon, size: 14, color: scheme.primary),
          const SizedBox(width: 6),
          Text(value,
              style:
                  const TextStyle(fontWeight: FontWeight.w800, fontSize: 13)),
          const SizedBox(width: 4),
          Text(label,
              style: TextStyle(fontSize: 11.5, color: scheme.onSurfaceVariant)),
        ],
      ),
    );
  }
}

class _ComingSoon extends StatelessWidget {
  const _ComingSoon({required this.title});
  final String title;

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(title: Text(title)),
      body: Center(
        child: Padding(
          padding: const EdgeInsets.all(24),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              Icon(Icons.construction_outlined,
                  size: 48,
                  color: Theme.of(context).colorScheme.onSurfaceVariant),
              const SizedBox(height: 12),
              Text('$title is coming next',
                  style: Theme.of(context).textTheme.titleMedium),
              const SizedBox(height: 6),
              const Text(
                'This section is part of the phased admin rollout.',
                textAlign: TextAlign.center,
              ),
            ],
          ),
        ),
      ),
    );
  }
}
