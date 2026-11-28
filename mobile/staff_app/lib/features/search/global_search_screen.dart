import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/format.dart';
import '../../core/widgets/ui.dart';
import '../../providers.dart';
import '../complaints/complaints_screen.dart';
import '../governance/governance_screen.dart';
import '../loans/loan_detail_screen.dart';
import '../members/member_detail_screen.dart';
import '../transactions/transaction_detail_screen.dart';
import '../users/users_screen.dart';

/// One search box across operational records the signed-in user may view.
class GlobalSearchScreen extends ConsumerStatefulWidget {
  const GlobalSearchScreen({super.key});

  @override
  ConsumerState<GlobalSearchScreen> createState() => _GlobalSearchScreenState();
}

class _GlobalSearchScreenState extends ConsumerState<GlobalSearchScreen> {
  final _controller = TextEditingController();
  String _query = '';

  @override
  void dispose() {
    _controller.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final sessionAsync = ref.watch(sessionProvider);
    return Scaffold(
      appBar: AppBar(
        titleSpacing: 0,
        title: TextField(
          controller: _controller,
          autofocus: true,
          textInputAction: TextInputAction.search,
          onSubmitted: (v) => setState(() => _query = v.trim()),
          onChanged: (v) {
            if (v.trim().isEmpty && _query.isNotEmpty) {
              setState(() => _query = '');
            }
          },
          decoration: const InputDecoration(
            hintText: 'Search members, staff, loans and operations',
            border: InputBorder.none,
          ),
        ),
        actions: [
          if (_controller.text.isNotEmpty)
            IconButton(
              icon: const Icon(Icons.clear),
              onPressed: () {
                _controller.clear();
                setState(() => _query = '');
              },
            ),
        ],
      ),
      body: sessionAsync.maybeWhen(
        data: (s) {
          if (_query.isEmpty) {
            return const EmptyState(
                icon: Icons.search,
                message:
                    'Type a name, number, product or reference to search.');
          }
          return ListView(
            padding: const EdgeInsets.all(16),
            children: [
              if (s.can('members:view')) _MemberResults(query: _query),
              if (s.can('loans:view')) _LoanResults(query: _query),
              if (s.can('transactions:view')) _TxnResults(query: _query),
              if (s.can('users:view')) _StaffResults(query: _query),
              if (s.can('complaints:view'))
                _ComplaintResults(
                  query: _query,
                  canManage: s.can('complaints:manage'),
                ),
              if (s.can('governance:view')) _GovernanceResults(query: _query),
              const SizedBox(height: 24),
            ],
          );
        },
        orElse: () => const Center(child: CircularProgressIndicator()),
      ),
    );
  }
}

bool _matches(String query, Iterable<String> values) {
  final needle = query.trim().toLowerCase();
  return values.any((value) => value.toLowerCase().contains(needle));
}

class _StaffResults extends ConsumerWidget {
  const _StaffResults({required this.query});
  final String query;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final session = ref.watch(sessionProvider).asData?.value;
    return ref.watch(usersProvider).maybeWhen(
          data: (users) {
            final results = users
                .where((user) => _matches(query,
                    [user.fullName, user.email, user.phone, user.status]))
                .take(8)
                .toList();
            return _Group(
              title: 'Staff (${results.length})',
              children: results
                  .map((user) => Card(
                        margin: const EdgeInsets.only(bottom: 8),
                        child: ListTile(
                          leading: const Icon(Icons.badge_outlined),
                          title: Text(user.fullName.isEmpty
                              ? user.email
                              : user.fullName),
                          subtitle: Text(user.email),
                          trailing: StatusChip(user.status),
                          onTap: session == null
                              ? null
                              : () => Navigator.of(context).push(
                                    MaterialPageRoute(
                                      builder: (_) => UsersScreen(
                                        canViewUsers: true,
                                        canManageUsers:
                                            session.can('users:create'),
                                        canViewRoles: session.can('roles:view'),
                                        canCreateRoles:
                                            session.can('roles:create'),
                                      ),
                                    ),
                                  ),
                        ),
                      ))
                  .toList(),
            );
          },
          orElse: () => const SizedBox.shrink(),
        );
  }
}

class _ComplaintResults extends ConsumerWidget {
  const _ComplaintResults({required this.query, required this.canManage});
  final String query;
  final bool canManage;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final names = ref.watch(memberNamesProvider).asData?.value ?? const {};
    return ref.watch(complaintsProvider).maybeWhen(
          data: (complaints) {
            final results = complaints
                .where((complaint) => _matches(query, [
                      complaint.subject,
                      complaint.category,
                      complaint.description,
                      complaint.status,
                      names[complaint.memberId] ?? complaint.memberId,
                    ]))
                .take(8)
                .toList();
            return _Group(
              title: 'Complaints (${results.length})',
              children: results
                  .map((complaint) => Card(
                        margin: const EdgeInsets.only(bottom: 8),
                        child: ListTile(
                          leading: const Icon(Icons.support_agent_outlined),
                          title: Text(complaint.subject.isEmpty
                              ? Fmt.label(complaint.category)
                              : complaint.subject),
                          subtitle: Text(
                              names[complaint.memberId] ?? complaint.memberId),
                          trailing: StatusChip(complaint.status),
                          onTap: () => Navigator.of(context).push(
                            MaterialPageRoute(
                              builder: (_) => ComplaintDetailScreen(
                                complaint: complaint,
                                memberName: names[complaint.memberId],
                                canManage: canManage,
                              ),
                            ),
                          ),
                        ),
                      ))
                  .toList(),
            );
          },
          orElse: () => const SizedBox.shrink(),
        );
  }
}

class _GovernanceResults extends ConsumerWidget {
  const _GovernanceResults({required this.query});
  final String query;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    return ref.watch(governanceMeetingsProvider).maybeWhen(
          data: (meetings) {
            final results = meetings
                .where((meeting) => _matches(query, [
                      meeting.title,
                      meeting.meetingType,
                      meeting.status,
                      meeting.minutes ?? '',
                      ...meeting.resolutions.map((item) => item.title),
                    ]))
                .take(8)
                .toList();
            return _Group(
              title: 'Governance (${results.length})',
              children: results
                  .map((meeting) => Card(
                        margin: const EdgeInsets.only(bottom: 8),
                        child: ListTile(
                          leading: const Icon(Icons.gavel_outlined),
                          title: Text(meeting.title),
                          subtitle: Text(Fmt.label(meeting.meetingType)),
                          trailing: StatusChip(meeting.status),
                          onTap: () => Navigator.of(context).push(
                            MaterialPageRoute(
                                builder: (_) => const GovernanceScreen()),
                          ),
                        ),
                      ))
                  .toList(),
            );
          },
          orElse: () => const SizedBox.shrink(),
        );
  }
}

class _Group extends StatelessWidget {
  const _Group({required this.title, required this.children});
  final String title;
  final List<Widget> children;

  @override
  Widget build(BuildContext context) {
    if (children.isEmpty) return const SizedBox.shrink();
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Padding(
          padding: const EdgeInsets.only(top: 8, bottom: 8),
          child: Text(title, style: Theme.of(context).textTheme.titleSmall),
        ),
        ...children,
        const SizedBox(height: 8),
      ],
    );
  }
}

class _MemberResults extends ConsumerWidget {
  const _MemberResults({required this.query});
  final String query;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final async = ref.watch(searchMembersProvider(query));
    return async.maybeWhen(
      data: (result) => _Group(
        title: 'Members (${result.total})',
        children: result.items
            .take(8)
            .map((m) => Card(
                  margin: const EdgeInsets.only(bottom: 8),
                  child: ListTile(
                    leading: const Icon(Icons.person_outline),
                    title: Text(
                        m.fullName.isEmpty ? m.membershipNo : m.fullName,
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis),
                    subtitle: Text(
                        '${m.membershipNo} · ${Fmt.money(m.totalWorth)}',
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis),
                    trailing: StatusChip(m.status),
                    onTap: () => Navigator.of(context).push(MaterialPageRoute(
                        builder: (_) => MemberDetailScreen(memberId: m.id))),
                  ),
                ))
            .toList(),
      ),
      orElse: () => const SizedBox.shrink(),
    );
  }
}

class _LoanResults extends ConsumerWidget {
  const _LoanResults({required this.query});
  final String query;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final async = ref.watch(searchLoansProvider(query));
    final names = ref.watch(memberNamesProvider).asData?.value ?? const {};
    return async.maybeWhen(
      data: (result) => _Group(
        title: 'Loans (${result.total})',
        children: result.items
            .take(8)
            .map((l) => Card(
                  margin: const EdgeInsets.only(bottom: 8),
                  child: ListTile(
                    leading: const Icon(Icons.account_balance_outlined),
                    title: Text(Fmt.label(l.product),
                        maxLines: 1, overflow: TextOverflow.ellipsis),
                    subtitle: Text(
                        '${names[l.memberId] ?? l.memberId} · Bal ${Fmt.money(l.balance)}',
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis),
                    trailing: StatusChip(l.status),
                    onTap: () => Navigator.of(context).push(MaterialPageRoute(
                        builder: (_) => LoanDetailScreen(loan: l))),
                  ),
                ))
            .toList(),
      ),
      orElse: () => const SizedBox.shrink(),
    );
  }
}

class _TxnResults extends ConsumerWidget {
  const _TxnResults({required this.query});
  final String query;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final async = ref.watch(searchTransactionsProvider(query));
    final names = ref.watch(memberNamesProvider).asData?.value ?? const {};
    return async.maybeWhen(
      data: (result) => _Group(
        title: 'Transactions (${result.total})',
        children: result.items
            .take(8)
            .map((t) => Card(
                  margin: const EdgeInsets.only(bottom: 8),
                  child: ListTile(
                    leading:
                        Icon(t.isOutflow ? Icons.north_east : Icons.south_west),
                    title: Text(
                        t.narration.isEmpty ? Fmt.label(t.type) : t.narration,
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis),
                    subtitle: Text(
                        '${names[t.memberId] ?? t.memberId} · ${Fmt.dateTime(t.date)}',
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis),
                    trailing: Text(
                        '${t.isOutflow ? '-' : '+'}${Fmt.money(t.amount)}',
                        style: const TextStyle(fontWeight: FontWeight.w700)),
                    onTap: () => Navigator.of(context).push(MaterialPageRoute(
                        builder: (_) => TransactionDetailScreen(
                            txn: t, memberName: names[t.memberId]))),
                  ),
                ))
            .toList(),
      ),
      orElse: () => const SizedBox.shrink(),
    );
  }
}
