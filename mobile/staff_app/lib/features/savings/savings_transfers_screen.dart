import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/format.dart';
import '../../core/widgets/error_retry.dart';
import '../../core/widgets/skeleton.dart';
import '../../core/widgets/ui.dart';
import '../../domain/models.dart';
import '../../providers.dart';

class _Filter {
  const _Filter(this.label, this.match);
  final String label;
  final String? match;
}

const _filters = <_Filter>[
  _Filter('All', null),
  _Filter('Pending', 'pending'),
  _Filter('Posted', 'posted'),
  _Filter('Rejected', 'rejected'),
];

/// Treasurer-driven product transfers, under maker-checker control.
/// A different officer posts or rejects a pending transfer.
class SavingsTransfersScreen extends ConsumerStatefulWidget {
  const SavingsTransfersScreen({super.key, this.embedded = false});

  final bool embedded;

  @override
  ConsumerState<SavingsTransfersScreen> createState() =>
      _SavingsTransfersScreenState();
}

class _SavingsTransfersScreenState
    extends ConsumerState<SavingsTransfersScreen> {
  int _filter = 0;

  @override
  Widget build(BuildContext context) {
    final async = ref.watch(savingsTransfersProvider);
    final names = ref.watch(memberNamesProvider).asData?.value ?? const {};
    final canApprove = ref
            .watch(sessionProvider)
            .asData
            ?.value
            .can('savings-transfer:approve') ??
        false;
    final canCreate = ref
            .watch(sessionProvider)
            .asData
            ?.value
            .can('savings-transfer:create') ??
        false;
    return Scaffold(
      appBar: widget.embedded
          ? null
          : AppBar(title: const Text('Fund transfers')),
      floatingActionButton: canCreate
          ? FloatingActionButton.extended(
              onPressed: _createTransfer,
              icon: const Icon(Icons.swap_horiz),
              label: const Text('New transfer'),
            )
          : null,
      body: Column(
        children: [
          SizedBox(
            height: 44,
            child: Padding(
              padding: const EdgeInsets.only(top: 8),
              child: ListView.separated(
                scrollDirection: Axis.horizontal,
                padding: const EdgeInsets.symmetric(horizontal: 16),
                itemCount: _filters.length,
                separatorBuilder: (_, __) => const SizedBox(width: 8),
                itemBuilder: (_, i) => ChoiceChip(
                  label: Text(_filters[i].label),
                  selected: _filter == i,
                  onSelected: (_) => setState(() => _filter = i),
                ),
              ),
            ),
          ),
          Expanded(
            child: async.when(
              loading: () => const ListSkeleton(),
              error: (e, _) => ErrorRetry(
                message: 'Could not load fund transfers.',
                detail: '$e',
                onRetry: () => ref.invalidate(savingsTransfersProvider),
              ),
              data: (transfers) {
                final match = _filters[_filter].match;
                final rows = match == null
                    ? transfers
                    : transfers
                        .where((t) => match == 'pending'
                            ? t.isPending
                            : t.status == match)
                        .toList();
                if (rows.isEmpty) {
                  return const EmptyState(
                    icon: Icons.swap_horiz_outlined,
                    message: 'No fund transfers here.',
                  );
                }
                return RefreshIndicator(
                  onRefresh: () async =>
                      ref.invalidate(savingsTransfersProvider),
                  child: ListView.separated(
                    padding: const EdgeInsets.fromLTRB(16, 12, 16, 24),
                    itemCount: rows.length,
                    separatorBuilder: (_, __) => const SizedBox(height: 8),
                    itemBuilder: (_, i) => _TransferTile(
                      transfer: rows[i],
                      memberName: names[rows[i].sourceMemberId],
                      canApprove: canApprove,
                    ),
                  ),
                );
              },
            ),
          ),
        ],
      ),
    );
  }

  Future<void> _createTransfer() async {
    try {
      final repository = ref.read(adminRepositoryProvider);
      final results = await Future.wait([
        repository.members(),
        repository.financialProducts(),
      ]);
      if (!mounted) return;
      final members = (results[0] as List<Member>)
          .where((member) => member.status == 'active')
          .toList();
      final products = (results[1] as List<FinancialProduct>)
          .where((product) =>
              product.status == 'active' && product.productType != 'loan')
          .toList();
      if (members.isEmpty || products.length < 2) {
        ScaffoldMessenger.of(context).showSnackBar(const SnackBar(
            content: Text(
                'At least one active member and two active fund products are required.')));
        return;
      }
      final amount = TextEditingController();
      final reason = TextEditingController();
      final authorization = TextEditingController();
      String memberId = members.first.id;
      String sourceCode = products.first.ledgerCode;
      String destinationCode = products
          .firstWhere((product) => product.ledgerCode != sourceCode)
          .ledgerCode;
      final submit = await showDialog<bool>(
        context: context,
        builder: (dialogContext) => StatefulBuilder(
          builder: (context, setDialogState) => AlertDialog(
            title: const Text('Transfer between products'),
            content: SingleChildScrollView(
              child: Column(mainAxisSize: MainAxisSize.min, children: [
                DropdownButtonFormField<String>(
                  initialValue: memberId,
                  decoration: const InputDecoration(labelText: 'Member'),
                  items: [
                    for (final member in members)
                      DropdownMenuItem(
                          value: member.id, child: Text(member.fullName)),
                  ],
                  onChanged: (value) =>
                      setDialogState(() => memberId = value!),
                ),
                const SizedBox(height: 10),
                DropdownButtonFormField<String>(
                  initialValue: sourceCode,
                  decoration:
                      const InputDecoration(labelText: 'From product'),
                  items: [
                    for (final product in products)
                      DropdownMenuItem(
                          value: product.ledgerCode,
                          child: Text(
                              '${product.name} (${Fmt.label(product.productType)})')),
                  ],
                  onChanged: (value) => setDialogState(() {
                    sourceCode = value!;
                    if (destinationCode == sourceCode) {
                      destinationCode = products
                          .firstWhere((p) => p.ledgerCode != sourceCode)
                          .ledgerCode;
                    }
                  }),
                ),
                const SizedBox(height: 10),
                DropdownButtonFormField<String>(
                  initialValue: destinationCode,
                  decoration: const InputDecoration(labelText: 'To product'),
                  items: [
                    for (final product
                        in products.where((p) => p.ledgerCode != sourceCode))
                      DropdownMenuItem(
                          value: product.ledgerCode,
                          child: Text(
                              '${product.name} (${Fmt.label(product.productType)})')),
                  ],
                  onChanged: (value) =>
                      setDialogState(() => destinationCode = value!),
                ),
                const SizedBox(height: 10),
                TextField(
                  controller: amount,
                  keyboardType:
                      const TextInputType.numberWithOptions(decimal: true),
                  decoration: const InputDecoration(labelText: 'Amount'),
                ),
                const SizedBox(height: 10),
                TextField(
                  controller: reason,
                  decoration: const InputDecoration(labelText: 'Reason'),
                ),
                const SizedBox(height: 10),
                TextField(
                  controller: authorization,
                  decoration: const InputDecoration(
                    labelText: 'Member authorization reference',
                    helperText: 'Required for high-value transfers.',
                  ),
                ),
              ]),
            ),
            actions: [
              TextButton(
                  onPressed: () => Navigator.pop(dialogContext, false),
                  child: const Text('Cancel')),
              FilledButton(
                onPressed: () {
                  final value = num.tryParse(amount.text.replaceAll(',', ''));
                  if (value == null || value <= 0 || reason.text.trim().isEmpty) {
                    ScaffoldMessenger.of(context).showSnackBar(const SnackBar(
                        content: Text('Enter a valid amount and reason.')));
                    return;
                  }
                  Navigator.pop(dialogContext, true);
                },
                child: const Text('Submit for approval'),
              ),
            ],
          ),
        ),
      );
      if (submit == true) {
        await repository.createFundTransfer(
          memberId: memberId,
          sourceFundCode: sourceCode,
          destinationFundCode: destinationCode,
          amount: num.parse(amount.text.replaceAll(',', '')),
          reason: reason.text,
          authorizationReference: authorization.text,
        );
        ref.invalidate(savingsTransfersProvider);
        if (mounted) {
          ScaffoldMessenger.of(context).showSnackBar(const SnackBar(
              content: Text('Transfer submitted for independent approval.')));
        }
      }
      amount.dispose();
      reason.dispose();
      authorization.dispose();
    } catch (error) {
      if (mounted) {
        ScaffoldMessenger.of(context)
            .showSnackBar(SnackBar(content: Text('$error')));
      }
    }
  }
}

class _TransferTile extends ConsumerStatefulWidget {
  const _TransferTile({
    required this.transfer,
    required this.memberName,
    required this.canApprove,
  });
  final SavingsTransfer transfer;
  final String? memberName;
  final bool canApprove;

  @override
  ConsumerState<_TransferTile> createState() => _TransferTileState();
}

class _TransferTileState extends ConsumerState<_TransferTile> {
  bool _busy = false;

  Future<void> _decide(String status) async {
    final t = widget.transfer;
    String? reason;
    if (status == 'rejected') {
      final controller = TextEditingController();
      reason = await showDialog<String>(
        context: context,
        builder: (ctx) => AlertDialog(
          title: const Text('Reject transfer'),
          content: TextField(
            controller: controller,
            autofocus: true,
            decoration: const InputDecoration(hintText: 'Reason'),
          ),
          actions: [
            TextButton(
                onPressed: () => Navigator.pop(ctx),
                child: const Text('Cancel')),
            FilledButton(
              style: FilledButton.styleFrom(
                  backgroundColor: const Color(0xFFB91C1C)),
              onPressed: () {
                final r = controller.text.trim();
                if (r.isNotEmpty) Navigator.pop(ctx, r);
              },
              child: const Text('Reject'),
            ),
          ],
        ),
      );
      if (reason == null || reason.isEmpty) return;
    } else {
      final ok = await showDialog<bool>(
        context: context,
        builder: (ctx) => AlertDialog(
          title: const Text('Post transfer'),
          content: Text(
              'Post ${Fmt.money(t.amount)} — ${t.destinationLabel}? This moves the money and cannot be undone except by reversal.'),
          actions: [
            TextButton(
                onPressed: () => Navigator.pop(ctx),
                child: const Text('Cancel')),
            FilledButton(
                onPressed: () => Navigator.pop(ctx, true),
                child: const Text('Post')),
          ],
        ),
      );
      if (ok != true) return;
    }
    setState(() => _busy = true);
    try {
      await ref
          .read(adminRepositoryProvider)
          .decideSavingsTransfer(t.id, status, reason: reason);
      ref.invalidate(savingsTransfersProvider);
      ref.invalidate(saccoStatusProvider);
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(SnackBar(
            content: Text(status == 'posted'
                ? 'Transfer posted.'
                : 'Transfer rejected.')));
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
    final t = widget.transfer;
    final scheme = Theme.of(context).colorScheme;
    return Card(
      margin: EdgeInsets.zero,
      child: Padding(
        padding: const EdgeInsets.all(14),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Row(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(widget.memberName ?? t.sourceMemberId,
                          style: const TextStyle(
                              fontWeight: FontWeight.w600, fontSize: 15)),
                      const SizedBox(height: 2),
                      Text(t.destinationLabel,
                          style:
                              TextStyle(fontSize: 12.5, color: scheme.outline)),
                    ],
                  ),
                ),
                Column(
                  crossAxisAlignment: CrossAxisAlignment.end,
                  children: [
                    Text(Fmt.money(t.amount),
                        style: const TextStyle(
                            fontWeight: FontWeight.w700, fontSize: 15)),
                    const SizedBox(height: 4),
                    StatusChip(t.status),
                  ],
                ),
              ],
            ),
            const SizedBox(height: 8),
            Text(t.reference,
                style: TextStyle(fontSize: 11.5, color: scheme.outline)),
            if (t.batchId != null)
              Text('Group deduction',
                  style: TextStyle(fontSize: 11.5, color: scheme.outline)),
            if ((t.reason ?? '').isNotEmpty)
              Padding(
                padding: const EdgeInsets.only(top: 4),
                child: Text(t.reason!, style: const TextStyle(fontSize: 12.5)),
              ),
            if (t.status == 'rejected' && (t.decisionReason ?? '').isNotEmpty)
              Padding(
                padding: const EdgeInsets.only(top: 4),
                child: Text('Rejected: ${t.decisionReason}',
                    style: const TextStyle(
                        fontSize: 12.5, color: Color(0xFFB91C1C))),
              ),
            if (widget.canApprove && t.isPending) ...[
              const SizedBox(height: 12),
              Row(
                children: [
                  Expanded(
                    child: OutlinedButton(
                      style: OutlinedButton.styleFrom(
                          foregroundColor: const Color(0xFFB91C1C)),
                      onPressed: _busy ? null : () => _decide('rejected'),
                      child: const Text('Reject'),
                    ),
                  ),
                  const SizedBox(width: 10),
                  Expanded(
                    child: FilledButton(
                      onPressed: _busy ? null : () => _decide('posted'),
                      child: _busy
                          ? const SizedBox(
                              height: 18,
                              width: 18,
                              child: CircularProgressIndicator(strokeWidth: 2))
                          : const Text('Post'),
                    ),
                  ),
                ],
              ),
            ],
          ],
        ),
      ),
    );
  }
}
