import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/format.dart';
import '../../core/report_file_service.dart';
import '../../core/widgets/member_picker.dart';
import '../../core/widgets/confirm_action.dart';
import '../../core/widgets/paged_list.dart';
import '../../core/widgets/ui.dart';
import '../../domain/models.dart';
import '../../providers.dart';
import 'transaction_detail_screen.dart';
import 'withdrawal_balances_pdf.dart';
import 'member_deposit_sheet.dart';
import 'loan_repayment_sheet.dart';

class _Filter {
  const _Filter(this.label, {this.match, this.category});
  final String label;
  final String? match; // substring of type, or null for all
  final String? category;
}

const _filters = <_Filter>[
  _Filter('All'),
  _Filter('Contributions', category: 'contribution'),
  _Filter('Pending', match: 'pending_approval'),
  _Filter('Savings', match: 'savings_deposit'),
  _Filter('Withdrawals', match: 'withdrawal'),
  _Filter('Shares', match: 'share'),
  _Filter('Welfare', match: 'welfare'),
];

/// SACCO-wide financial transaction ledger with search and a type filter.
class TransactionsScreen extends ConsumerStatefulWidget {
  const TransactionsScreen({super.key});

  @override
  ConsumerState<TransactionsScreen> createState() => _TransactionsScreenState();
}

class _TransactionsScreenState extends ConsumerState<TransactionsScreen> {
  final _controller = TextEditingController();
  String _query = '';
  int _filter = 0;
  int _reloadTick = 0;

  @override
  void dispose() {
    _controller.dispose();
    super.dispose();
  }

  // Text search and the type chips share the backend `search` channel (the
  // server LIKE-matches the type column), so paging stays correct — a free
  // text query takes priority, otherwise the selected chip's token is sent.
  String get _effectiveSearch =>
      _query.isNotEmpty ? _query : (_filters[_filter].match ?? '');

  String? get _effectiveCategory => _filters[_filter].category;

  Future<void> _showNewEntryMenu() async {
    final roles = ref.read(sessionProvider).asData?.value.roleNames ?? [];
    final treasurer = roles.any((role) => const {'treasurer', 'sacco treasurer'}
        .contains(role.trim().toLowerCase()));
    final choice = await showModalBottomSheet<String>(
      context: context,
      showDragHandle: true,
      builder: (_) => SafeArea(
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            ListTile(
              leading: const Icon(Icons.savings_outlined),
              title: const Text('Financial contribution'),
              subtitle: const Text(
                  'Treasurer cash posting to savings, shares, welfare or another fund'),
              onTap: () => Navigator.pop(context, 'savings'),
            ),
            ListTile(
              leading: const Icon(Icons.request_quote_outlined),
              title: const Text('Loan repayment'),
              subtitle: const Text('Post cash against an active loan'),
              onTap: () => Navigator.pop(context, 'repayment'),
            ),
            if (treasurer)
              ListTile(
                leading: const Icon(Icons.payments_outlined),
                title: const Text('Withdrawal'),
                subtitle:
                    const Text('Reserve savings for Chairperson approval'),
                onTap: () => Navigator.pop(context, 'withdrawal'),
              ),
            if (treasurer)
              ListTile(
                leading: const Icon(Icons.groups_outlined),
                title: const Text('Bulk withdrawals'),
                subtitle: const Text('Review and export member balances'),
                onTap: () => Navigator.pop(context, 'bulk'),
              ),
          ],
        ),
      ),
    );
    if (!mounted || choice == null) return;
    await showModalBottomSheet<void>(
      context: context,
      isScrollControlled: true,
      showDragHandle: true,
      builder: (_) {
        if (choice == 'bulk') return const _BulkWithdrawalSheet();
        if (choice == 'withdrawal') return const _WithdrawalSheet();
        if (choice == 'repayment') {
          return const LoanRepaymentSheet();
        }
        return const MemberDepositSheet();
      },
    );
    if (mounted) setState(() => _reloadTick++);
  }

  @override
  Widget build(BuildContext context) {
    final session = ref.watch(sessionProvider).asData?.value;
    final canCreate = session?.can('transactions:create') ?? false;
    final names = ref.watch(memberNamesProvider).asData?.value ?? const {};
    return Scaffold(
      appBar: AppBar(title: const Text('Transactions')),
      floatingActionButton: canCreate
          ? FloatingActionButton.extended(
              icon: const Icon(Icons.add),
              label: const Text('New'),
              onPressed: _showNewEntryMenu,
            )
          : null,
      body: Column(
        children: [
          Padding(
            padding: const EdgeInsets.fromLTRB(16, 12, 16, 4),
            child: TextField(
              controller: _controller,
              textInputAction: TextInputAction.search,
              onSubmitted: (v) => setState(() {
                _query = v.trim();
                if (_query.isNotEmpty) _filter = 0;
              }),
              onChanged: (v) {
                if (v.trim().isEmpty && _query.isNotEmpty) {
                  setState(() => _query = '');
                }
              },
              decoration: InputDecoration(
                hintText: 'Search reference, type or member',
                prefixIcon: const Icon(Icons.search),
                suffixIcon: _controller.text.isEmpty
                    ? null
                    : IconButton(
                        icon: const Icon(Icons.clear),
                        onPressed: () {
                          _controller.clear();
                          setState(() => _query = '');
                        },
                      ),
              ),
            ),
          ),
          SizedBox(
            height: 44,
            child: ListView.separated(
              scrollDirection: Axis.horizontal,
              padding: const EdgeInsets.symmetric(horizontal: 16),
              itemCount: _filters.length,
              separatorBuilder: (_, __) => const SizedBox(width: 8),
              itemBuilder: (_, i) => ChoiceChip(
                label: Text(_filters[i].label),
                selected: _filter == i,
                onSelected: (_) => setState(() {
                  _filter = i;
                  _query = '';
                  _controller.clear();
                }),
              ),
            ),
          ),
          Expanded(
            child: PagedListView<FinancialTxn>(
              search:
                  '$_effectiveSearch|${_effectiveCategory ?? ''}|$_reloadTick',
              fetch: (page) =>
                  ref.read(adminRepositoryProvider).transactionsPage(
                        search: _effectiveSearch,
                        category: _effectiveCategory,
                        page: page,
                      ),
              itemBuilder: (context, t) =>
                  _TxnTile(txn: t, memberName: names[t.memberId]),
              emptyIcon: Icons.receipt_long_outlined,
              emptyMessage: 'No transactions match this view.',
              errorMessage: 'Could not load transactions.',
            ),
          ),
        ],
      ),
    );
  }
}

class _TxnTile extends StatelessWidget {
  const _TxnTile({required this.txn, this.memberName});
  final FinancialTxn txn;
  final String? memberName;

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    final out = txn.isOutflow;
    final color = out ? const Color(0xFFB91C1C) : const Color(0xFF15803D);
    final title =
        txn.narration.isNotEmpty ? txn.narration : Fmt.label(txn.type);
    return Card(
      margin: EdgeInsets.zero,
      child: InkWell(
        borderRadius: BorderRadius.circular(16),
        onTap: () => Navigator.of(context).push(MaterialPageRoute(
            builder: (_) =>
                TransactionDetailScreen(txn: txn, memberName: memberName))),
        child: Padding(
          padding: const EdgeInsets.all(14),
          child: Row(
            children: [
              Container(
                padding: const EdgeInsets.all(8),
                decoration: BoxDecoration(
                  color: color.withValues(alpha: 0.13),
                  borderRadius: BorderRadius.circular(10),
                ),
                child: Icon(out ? Icons.north_east : Icons.south_west,
                    color: color, size: 18),
              ),
              const SizedBox(width: 12),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(title,
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                        style: const TextStyle(fontWeight: FontWeight.w600)),
                    const SizedBox(height: 2),
                    Text(
                        '${memberName ?? txn.memberId}${memberName == null && txn.memberId.isEmpty ? '' : ' · '}${Fmt.dateTime(txn.date)}',
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                        style: TextStyle(
                            fontSize: 12, color: scheme.onSurfaceVariant)),
                  ],
                ),
              ),
              const SizedBox(width: 8),
              Column(
                crossAxisAlignment: CrossAxisAlignment.end,
                children: [
                  Text('${out ? '-' : '+'}${Fmt.money(txn.amount)}',
                      style:
                          TextStyle(fontWeight: FontWeight.w800, color: color)),
                  const SizedBox(height: 4),
                  StatusChip(txn.status),
                ],
              ),
            ],
          ),
        ),
      ),
    );
  }
}

/// Submits a signed withdrawal for Chairperson approval.
class _WithdrawalSheet extends ConsumerStatefulWidget {
  const _WithdrawalSheet();

  @override
  ConsumerState<_WithdrawalSheet> createState() => _WithdrawalSheetState();
}

class _WithdrawalSheetState extends ConsumerState<_WithdrawalSheet> {
  final _formKey = GlobalKey<FormState>();
  final _amount = TextEditingController();
  final _narration = TextEditingController();
  final _authorization = TextEditingController();
  String _channel = 'cash';
  Member? _member;
  bool _busy = false;

  @override
  void dispose() {
    _amount.dispose();
    _narration.dispose();
    _authorization.dispose();
    super.dispose();
  }

  Future<void> _save() async {
    if (!_formKey.currentState!.validate()) return;
    if (_member == null) {
      ScaffoldMessenger.of(context)
          .showSnackBar(const SnackBar(content: Text('Choose a member.')));
      return;
    }
    final amount = num.parse(_amount.text.trim().replaceAll(',', ''));
    final memberName = _member?.fullName ?? 'the selected member';
    setState(() => _busy = true);
    try {
      final fee = await ref.read(adminRepositoryProvider).withdrawalFee(amount);
      if (!mounted) return;
      final confirmed = await confirmAction(
        context,
        title: 'Submit withdrawal for approval?',
        message: 'Payout: ${Fmt.money(amount)}\nFee: ${Fmt.money(fee)}\n'
            'Total reserved for $memberName: ${Fmt.money(amount + fee)}',
        confirmLabel: 'Submit',
        icon: Icons.payments_outlined,
      );
      if (!confirmed || !mounted) return;
      await ref.read(adminRepositoryProvider).createWithdrawal(
            memberId: _member!.id,
            amount: amount,
            expectedFee: fee,
            channel: _channel,
            authorizationReference: _authorization.text.trim(),
            narration: _narration.text,
          );
      ref.invalidate(transactionsProvider(''));
      ref.invalidate(memberProvider(_member!.id));
      ref.invalidate(memberFundBalancesProvider);
      ref.invalidate(saccoStatusProvider);
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          const SnackBar(
              content: Text('Withdrawal submitted for Chairperson approval.')),
        );
        Navigator.of(context).pop();
      }
    } catch (e) {
      if (mounted) {
        ScaffoldMessenger.of(context)
            .showSnackBar(SnackBar(content: Text('$e')));
      }
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: EdgeInsets.fromLTRB(
        20,
        0,
        20,
        20 + MediaQuery.of(context).viewInsets.bottom,
      ),
      child: Form(
        key: _formKey,
        child: SingleChildScrollView(
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Text(
                'Member withdrawal',
                style: Theme.of(context)
                    .textTheme
                    .titleMedium
                    ?.copyWith(fontWeight: FontWeight.w800),
              ),
              const SizedBox(height: 12),
              SegmentedButton<String>(
                segments: const [
                  ButtonSegment(
                    value: 'cash',
                    icon: Icon(Icons.payments_outlined),
                    label: Text('Cash'),
                  ),
                  ButtonSegment(
                    value: 'bank',
                    icon: Icon(Icons.account_balance_outlined),
                    label: Text('Bank'),
                  ),
                ],
                selected: {_channel},
                onSelectionChanged: _busy
                    ? null
                    : (value) => setState(() => _channel = value.first),
              ),
              const SizedBox(height: 12),
              InkWell(
                onTap: _busy
                    ? null
                    : () async {
                        final picked = await showMemberPicker(context,
                            unavailableReason: postingUnavailableReason);
                        if (picked != null && mounted) {
                          setState(() => _member = picked);
                        }
                      },
                borderRadius: BorderRadius.circular(8),
                child: InputDecorator(
                  decoration: const InputDecoration(
                    labelText: 'Member',
                    suffixIcon: Icon(Icons.search),
                  ),
                  child: Text(
                    _member == null
                        ? 'Tap to search & select a member'
                        : '${_member!.fullName} - ${_member!.membershipNo}',
                    overflow: TextOverflow.ellipsis,
                    style: _member == null
                        ? TextStyle(color: Theme.of(context).hintColor)
                        : null,
                  ),
                ),
              ),
              const SizedBox(height: 10),
              TextFormField(
                controller: _amount,
                keyboardType: TextInputType.number,
                decoration: const InputDecoration(labelText: 'Amount'),
                validator: (v) {
                  final parsed =
                      num.tryParse((v ?? '').trim().replaceAll(',', ''));
                  return parsed == null || parsed <= 0 ? 'Enter amount.' : null;
                },
              ),
              const SizedBox(height: 10),
              TextFormField(
                controller: _authorization,
                maxLength: 120,
                decoration: const InputDecoration(
                    labelText: 'Signed withdrawal form reference'),
                validator: (value) => (value ?? '').trim().isEmpty
                    ? 'Enter the signed form reference.'
                    : null,
              ),
              const SizedBox(height: 10),
              TextFormField(
                controller: _narration,
                minLines: 1,
                maxLines: 3,
                decoration:
                    const InputDecoration(labelText: 'Narration (optional)'),
              ),
              const SizedBox(height: 8),
              Text(
                'Savings are reserved until the Chairperson decides.',
                style: TextStyle(
                    fontSize: 12,
                    color: Theme.of(context).colorScheme.onSurfaceVariant),
              ),
              const SizedBox(height: 16),
              SizedBox(
                width: double.infinity,
                child: FilledButton.icon(
                  icon: _busy
                      ? const SizedBox(
                          height: 18,
                          width: 18,
                          child: CircularProgressIndicator(strokeWidth: 2),
                        )
                      : const Icon(Icons.payments_outlined),
                  label: const Text('Submit for approval'),
                  onPressed: _busy ? null : _save,
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}

class _BulkWithdrawalSheet extends ConsumerStatefulWidget {
  const _BulkWithdrawalSheet();

  @override
  ConsumerState<_BulkWithdrawalSheet> createState() =>
      _BulkWithdrawalSheetState();
}

class _BulkWithdrawalSheetState extends ConsumerState<_BulkWithdrawalSheet> {
  final _authorization = TextEditingController();
  late Future<List<Map<String, dynamic>>> _preview;
  bool _busy = false;
  String _channel = 'cash';

  @override
  void initState() {
    super.initState();
    _preview = ref.read(adminRepositoryProvider).withdrawalPreview();
  }

  @override
  void dispose() {
    _authorization.dispose();
    super.dispose();
  }

  num _amount(Map<String, dynamic> row, String key) =>
      num.tryParse('${row[key]}') ?? 0;

  Future<void> _export(List<Map<String, dynamic>> rows) async {
    final session = ref.read(sessionProvider).asData?.value;
    final balances = <WithdrawalBalance>[
      for (final row in rows)
        (
          membershipNo: row['membershipNo'] as String? ?? '',
          memberName: row['memberName'] as String? ?? '',
          savingsBalance: _amount(row, 'savingsBalance'),
          sharesBalance: _amount(row, 'sharesBalance'),
          welfareBalance: _amount(row, 'welfareBalance'),
          maximumWithdrawal: _amount(row, 'maximumWithdrawal'),
          fee: _amount(row, 'fee'),
          products: [
            for (final product in (row['products'] as List? ?? const [])
                .whereType<Map<String, dynamic>>())
              (
                code: product['code'] as String,
                name: product['name'] as String,
                category: product['category'] as String,
                amount: _amount(product, 'amount'),
              ),
          ],
        ),
    ];
    final hasFundBalances = rows.every((row) => row.containsKey('products'));
    final choices = withdrawalProductChoices(balances);
    var version = hasFundBalances
        ? WithdrawalReportVersion.fundTotals
        : WithdrawalReportVersion.payout;
    final selected = <String>{};
    final accepted = await showDialog<bool>(
      context: context,
      builder: (context) => StatefulBuilder(
        builder: (context, update) => AlertDialog(
          title: const Text('Export balances PDF'),
          scrollable: true,
          content: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              DropdownButtonFormField<WithdrawalReportVersion>(
                initialValue: version,
                isExpanded: true,
                decoration: const InputDecoration(labelText: 'Report version'),
                items: [
                  for (final option in WithdrawalReportVersion.values)
                    if (hasFundBalances ||
                        option == WithdrawalReportVersion.payout)
                      DropdownMenuItem(
                          value: option, child: Text(option.title)),
                ],
                onChanged: (value) {
                  if (value != null) update(() => version = value);
                },
              ),
              const SizedBox(height: 8),
              Text(version.description),
              if (!hasFundBalances)
                const Text('Fund reports require an updated server.'),
              if (version == WithdrawalReportVersion.selectedProducts)
                for (final product in choices)
                  CheckboxListTile(
                    contentPadding: EdgeInsets.zero,
                    title: Text(product.name),
                    subtitle: Text(withdrawalCategoryLabel(product.category)),
                    value: selected.contains(product.code),
                    onChanged: (value) => update(() {
                      if (value == true) {
                        selected.add(product.code);
                      } else {
                        selected.remove(product.code);
                      }
                    }),
                  ),
            ],
          ),
          actions: [
            TextButton(
              onPressed: () => Navigator.of(context).pop(false),
              child: const Text('Cancel'),
            ),
            FilledButton(
              onPressed: version == WithdrawalReportVersion.selectedProducts &&
                      selected.isEmpty
                  ? null
                  : () => Navigator.of(context).pop(true),
              child: const Text('Export PDF'),
            ),
          ],
        ),
      ),
    );
    if (accepted != true || !mounted) return;
    setState(() => _busy = true);
    try {
      final bytes = await buildWithdrawalBalancesPdf(
        balances,
        version: version,
        selectedProductCodes: selected,
        saccoName: session?.saccoName.isNotEmpty == true
            ? session!.saccoName
            : 'Tereka SACCO',
        currency: session?.currency ?? 'UGX',
        generatedAt: DateTime.now(),
      );
      if (!mounted) return;
      await ReportFileService().saveAndShare(
        bytes: bytes,
        fileName: switch (version) {
          WithdrawalReportVersion.fundTotals => 'member-fund-totals.pdf',
          WithdrawalReportVersion.byProduct => 'member-balances-by-product.pdf',
          WithdrawalReportVersion.selectedProducts =>
            'selected-product-balances.pdf',
          WithdrawalReportVersion.payout => 'withdrawal-balances.pdf',
        },
        mimeType: 'application/pdf',
        title: version.title,
      );
    } catch (error) {
      if (mounted) _message('$error');
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  void _message(String text) {
    ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text(text)));
  }

  Future<void> _submit(Map<String, num> amounts, Map<String, num> fees,
      num payout, num fee) async {
    final authorization = _authorization.text.trim();
    if (authorization.isEmpty) {
      _message('Enter the signed authorization register reference.');
      return;
    }
    final confirmed = await confirmAction(
      context,
      title: 'Submit bulk withdrawals?',
      message:
          'Payout: ${Fmt.money(payout)}\nFees: ${Fmt.money(fee)}\nTotal reserved: ${Fmt.money(payout + fee)}\nConfirm that all ${amounts.length} members signed the register.',
      confirmLabel: 'Submit for approval',
    );
    if (!confirmed || !mounted) return;
    setState(() => _busy = true);
    try {
      await ref.read(adminRepositoryProvider).submitBulkWithdrawals(
            authorizationReference: authorization,
            channel: _channel,
            expectedAmounts: amounts,
            expectedFees: fees,
          );
      ref.invalidate(transactionsProvider(''));
      if (!mounted) return;
      _message('Withdrawals submitted for Chairperson approval.');
      Navigator.of(context).pop();
    } catch (error) {
      if (mounted) _message('$error');
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  void _reload() => setState(() {
        _preview = ref.read(adminRepositoryProvider).withdrawalPreview();
      });

  @override
  Widget build(BuildContext context) {
    return SafeArea(
      child: Padding(
        padding: EdgeInsets.fromLTRB(
            20, 0, 20, 20 + MediaQuery.viewInsetsOf(context).bottom),
        child: FutureBuilder<List<Map<String, dynamic>>>(
          future: _preview,
          builder: (context, snapshot) {
            if (snapshot.connectionState != ConnectionState.done) {
              return const Padding(
                padding: EdgeInsets.all(24),
                child: Center(child: CircularProgressIndicator()),
              );
            }
            if (snapshot.hasError) {
              return Column(
                mainAxisSize: MainAxisSize.min,
                children: [
                  Text('${snapshot.error}'),
                  TextButton(onPressed: _reload, child: const Text('Retry')),
                ],
              );
            }
            final rows = snapshot.data ?? [];
            final amounts = <String, num>{
              for (final row in rows)
                if (_amount(row, 'maximumWithdrawal') > 0)
                  row['memberId'] as String: _amount(row, 'maximumWithdrawal'),
            };
            final total =
                amounts.values.fold<num>(0, (sum, value) => sum + value);
            final fees = <String, num>{
              for (final row in rows)
                if (amounts.containsKey(row['memberId']))
                  row['memberId'] as String: _amount(row, 'fee'),
            };
            final totalFees =
                fees.values.fold<num>(0, (sum, value) => sum + value);
            return ListView(
              shrinkWrap: true,
              children: [
                Text('Bulk withdrawals',
                    style: Theme.of(context).textTheme.titleLarge),
                Text(
                    '${amounts.length} eligible members · ${Fmt.money(total)} payout · ${Fmt.money(totalFees)} fees'),
                Wrap(
                  children: [
                    TextButton.icon(
                      onPressed:
                          rows.isEmpty || _busy ? null : () => _export(rows),
                      icon: const Icon(Icons.file_download_outlined),
                      label: const Text('Export balances PDF'),
                    ),
                    TextButton(
                        onPressed: _busy ? null : _reload,
                        child: const Text('Refresh')),
                  ],
                ),
                TextField(
                  controller: _authorization,
                  enabled: !_busy,
                  maxLength: 120,
                  decoration: const InputDecoration(
                      labelText: 'Signed authorization register reference'),
                ),
                DropdownButtonFormField<String>(
                  initialValue: _channel,
                  decoration:
                      const InputDecoration(labelText: 'Payout channel'),
                  items: const [
                    DropdownMenuItem(value: 'cash', child: Text('Cash')),
                    DropdownMenuItem(value: 'bank', child: Text('Bank')),
                  ],
                  onChanged: _busy
                      ? null
                      : (value) => setState(() => _channel = value!),
                ),
                const SizedBox(height: 12),
                FilledButton(
                  onPressed: _busy || amounts.isEmpty
                      ? null
                      : () => _submit(amounts, fees, total, totalFees),
                  child: const Text('Submit for approval'),
                ),
                for (final row in rows)
                  ListTile(
                    contentPadding: EdgeInsets.zero,
                    title: Text('${row['memberName']}'),
                    subtitle: Text(
                        '${row['membershipNo']} · Savings ${Fmt.money(_amount(row, 'savingsBalance'))} · Fee ${Fmt.money(_amount(row, 'fee'))}'),
                    trailing:
                        Text(Fmt.money(_amount(row, 'maximumWithdrawal'))),
                  ),
              ],
            );
          },
        ),
      ),
    );
  }
}
