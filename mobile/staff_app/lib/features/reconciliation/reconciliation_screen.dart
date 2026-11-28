import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/format.dart';
import '../../core/tabular_import.dart';
import '../../core/widgets/error_retry.dart';
import '../../core/widgets/skeleton.dart';
import '../../core/widgets/ui.dart';
import '../../domain/models.dart';
import '../../providers.dart';

/// SACCO cash reconciliation: matched and unmatched statement/ledger lines.
class ReconciliationScreen extends ConsumerWidget {
  const ReconciliationScreen({
    super.key,
    this.embedded = false,
    this.canManage = false,
  });

  final bool embedded;
  final bool canManage;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final async = ref.watch(reconciliationProvider);
    const tabs = TabBar(
      tabs: [
        Tab(text: 'Summary'),
        Tab(text: 'Matches'),
        Tab(text: 'Exceptions'),
      ],
    );
    final body = async.when(
      loading: () => const ListSkeleton(),
      error: (e, _) => ErrorRetry(
        message: 'Could not load reconciliation.',
        detail: '$e',
        onRetry: () => ref.invalidate(reconciliationProvider),
      ),
      data: (report) => RefreshIndicator(
        onRefresh: () async => ref.invalidate(reconciliationProvider),
        child: TabBarView(
          children: [
            _SummaryTab(summary: report.summary),
            _MatchesTab(matches: report.matches),
            _ExceptionsTab(report: report, canManage: canManage),
          ],
        ),
      ),
    );
    if (embedded) {
      return DefaultTabController(
        length: 3,
        child: Column(
          children: [
            tabs,
            if (canManage)
              Align(
                alignment: Alignment.centerRight,
                child: Padding(
                  padding: const EdgeInsets.fromLTRB(16, 8, 16, 0),
                  child: Wrap(
                    spacing: 8,
                    children: [
                      OutlinedButton.icon(
                        key: const Key('import-statement-file'),
                        onPressed: () => _showStatementFileImport(context, ref),
                        icon: const Icon(Icons.upload_file_outlined),
                        label: const Text('Import file'),
                      ),
                      FilledButton.icon(
                        key: const Key('import-statement-line'),
                        onPressed: () => _showStatementLineDialog(context, ref),
                        icon: const Icon(Icons.add_card_outlined),
                        label: const Text('Import line'),
                      ),
                    ],
                  ),
                ),
              ),
            Expanded(child: body),
          ],
        ),
      );
    }
    return DefaultTabController(
      length: 3,
      child: Scaffold(
        appBar: AppBar(
          title: const Text('Reconciliation'),
          actions: canManage
              ? [
                  IconButton(
                    key: const Key('import-statement-file'),
                    tooltip: 'Import bank statement file',
                    onPressed: () => _showStatementFileImport(context, ref),
                    icon: const Icon(Icons.upload_file_outlined),
                  ),
                  IconButton(
                    key: const Key('import-statement-line'),
                    tooltip: 'Import statement line',
                    onPressed: () => _showStatementLineDialog(context, ref),
                    icon: const Icon(Icons.add_card_outlined),
                  ),
                ]
              : null,
          bottom: tabs,
        ),
        body: body,
      ),
    );
  }

  Future<void> _showStatementFileImport(
    BuildContext context,
    WidgetRef ref,
  ) async {
    try {
      final workbook = await pickTabularImportFile();
      if (workbook == null || !context.mounted) return;
      var sheetName = workbook.sheets.keys.first;
      if (workbook.sheets.length > 1) {
        final selected = await showDialog<String>(
          context: context,
          builder: (context) => SimpleDialog(
            title: Text('Select worksheet from ${workbook.fileName}'),
            children: workbook.sheets.keys
                .map((name) => SimpleDialogOption(
                      onPressed: () => Navigator.pop(context, name),
                      child: Text(name),
                    ))
                .toList(),
          ),
        );
        if (selected == null || !context.mounted) return;
        sheetName = selected;
      }
      final lines = buildStatementImportLines(workbook.sheets[sheetName]!);
      final confirmed = await showDialog<bool>(
        context: context,
        builder: (context) => AlertDialog(
          title: const Text('Import bank statement?'),
          content: Text(
            '${lines.length} line(s) will be imported from "${workbook.fileName}" ($sheetName). '
            'Duplicate references are rejected before any line is saved.',
          ),
          actions: [
            TextButton(
              onPressed: () => Navigator.pop(context, false),
              child: const Text('Cancel'),
            ),
            FilledButton(
              onPressed: () => Navigator.pop(context, true),
              child: const Text('Import'),
            ),
          ],
        ),
      );
      if (confirmed != true || !context.mounted) return;
      final imported =
          await ref.read(adminRepositoryProvider).importStatementLines(lines);
      ref.invalidate(reconciliationProvider);
      if (context.mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(content: Text('$imported statement line(s) imported.')),
        );
      }
    } catch (exception) {
      if (context.mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(content: Text('$exception')),
        );
      }
    }
  }

  Future<void> _showStatementLineDialog(
    BuildContext context,
    WidgetRef ref,
  ) async {
    final reference = TextEditingController();
    final amount = TextEditingController();
    final description = TextEditingController();
    var channel = 'bank';
    var statementDate = DateTime.now();
    var submitting = false;
    String? error;
    final created = await showDialog<bool>(
      context: context,
      builder: (dialogContext) => StatefulBuilder(
        builder: (context, setDialogState) => AlertDialog(
          title: const Text('Import statement line'),
          content: SingleChildScrollView(
            child: Column(
              mainAxisSize: MainAxisSize.min,
              children: [
                const Text(
                  'Enter the exact reference and signed amount. Use a positive amount for money received and a negative amount for withdrawals or charges.',
                ),
                const SizedBox(height: 12),
                DropdownButtonFormField<String>(
                  key: const Key('statement-channel'),
                  initialValue: channel,
                  decoration: const InputDecoration(labelText: 'Channel'),
                  items: const [
                    DropdownMenuItem(value: 'bank', child: Text('Bank')),
                    DropdownMenuItem(
                        value: 'mobile_money', child: Text('Mobile money')),
                    DropdownMenuItem(
                        value: 'payroll_deduction', child: Text('Payroll')),
                  ],
                  onChanged: submitting
                      ? null
                      : (value) => setDialogState(() => channel = value!),
                ),
                TextField(
                  key: const Key('statement-reference'),
                  controller: reference,
                  enabled: !submitting,
                  decoration: const InputDecoration(labelText: 'Reference'),
                ),
                TextField(
                  key: const Key('statement-amount'),
                  controller: amount,
                  enabled: !submitting,
                  keyboardType: const TextInputType.numberWithOptions(
                    decimal: true,
                    signed: true,
                  ),
                  decoration: const InputDecoration(labelText: 'Signed amount'),
                ),
                TextField(
                  controller: description,
                  enabled: !submitting,
                  decoration: const InputDecoration(labelText: 'Description'),
                ),
                ListTile(
                  contentPadding: EdgeInsets.zero,
                  title: const Text('Statement date'),
                  subtitle: Text(Fmt.date(statementDate.toIso8601String())),
                  trailing: const Icon(Icons.calendar_today_outlined),
                  onTap: submitting
                      ? null
                      : () async {
                          final selected = await showDatePicker(
                            context: context,
                            initialDate: statementDate,
                            firstDate: DateTime(2000),
                            lastDate: DateTime.now(),
                          );
                          if (selected != null) {
                            setDialogState(() => statementDate = selected);
                          }
                        },
                ),
                if (error != null)
                  Text(
                    error!,
                    key: const Key('statement-form-error'),
                    style:
                        TextStyle(color: Theme.of(context).colorScheme.error),
                  ),
              ],
            ),
          ),
          actions: [
            TextButton(
              onPressed:
                  submitting ? null : () => Navigator.pop(context, false),
              child: const Text('Cancel'),
            ),
            FilledButton(
              key: const Key('save-statement-line'),
              onPressed: submitting
                  ? null
                  : () async {
                      final parsedAmount = num.tryParse(amount.text.trim());
                      if (reference.text.trim().isEmpty) {
                        setDialogState(
                          () => error = 'Enter the statement reference.',
                        );
                        return;
                      }
                      if (parsedAmount == null || parsedAmount == 0) {
                        setDialogState(
                          () => error = 'Enter a non-zero signed amount.',
                        );
                        return;
                      }
                      setDialogState(() {
                        submitting = true;
                        error = null;
                      });
                      try {
                        await ref
                            .read(adminRepositoryProvider)
                            .createStatementLine(
                              channel: channel,
                              amount: parsedAmount,
                              externalReference: reference.text,
                              description: description.text,
                              statementDate: statementDate,
                            );
                        if (context.mounted) Navigator.pop(context, true);
                      } catch (exception) {
                        setDialogState(() {
                          submitting = false;
                          error = '$exception';
                        });
                      }
                    },
              child: submitting
                  ? const SizedBox.square(
                      dimension: 18,
                      child: CircularProgressIndicator(strokeWidth: 2),
                    )
                  : const Text('Import'),
            ),
          ],
        ),
      ),
    );
    reference.dispose();
    amount.dispose();
    description.dispose();
    if (created == true) {
      ref.invalidate(reconciliationProvider);
      if (context.mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          const SnackBar(content: Text('Statement line imported.')),
        );
      }
    }
  }
}

List<Map<String, dynamic>> buildStatementImportLines(String source) {
  final rows = parseCsvRows(source);
  if (rows.length > 2000) {
    throw const FormatException('A statement file cannot exceed 2,000 rows.');
  }
  return rows.indexed.map((entry) {
    final rowNumber = entry.$1 + 2;
    final normalized = {
      for (final value in entry.$2.entries)
        value.key.trim().toLowerCase().replaceAll(RegExp(r'[ _-]'), ''):
            '${value.value}'.trim(),
    };
    final reference =
        normalized['externalreference'] ?? normalized['reference'] ?? '';
    final amountText = normalized['amount'] ?? '';
    final amount = num.tryParse(amountText.replaceAll(',', ''));
    final dateText = normalized['statementdate'] ?? normalized['date'] ?? '';
    final date =
        dateText.isEmpty ? DateTime.now() : DateTime.tryParse(dateText);
    if (reference.isEmpty) {
      throw FormatException('Row $rowNumber: externalReference is required.');
    }
    if (amount == null || amount == 0) {
      throw FormatException(
          'Row $rowNumber: amount must be a non-zero number.');
    }
    if (date == null) {
      throw FormatException(
          'Row $rowNumber: statementDate must use YYYY-MM-DD.');
    }
    return <String, dynamic>{
      'channel': (normalized['channel'] ?? 'bank').toLowerCase(),
      'amount': amount,
      'externalReference': reference,
      'description': normalized['description'] ?? '',
      'statementDate': date.toIso8601String().split('T').first,
    };
  }).toList();
}

class _SummaryTab extends StatelessWidget {
  const _SummaryTab({required this.summary});
  final ReconciliationSummary summary;

  @override
  Widget build(BuildContext context) {
    return ListView(
      padding: const EdgeInsets.all(16),
      children: [
        Row(
          children: [
            Expanded(
              child: BalanceCard(
                label: 'Matched',
                value: Fmt.money(summary.matchedAmount),
                icon: Icons.check_circle_outline,
                color: const Color(0xFF15803D),
              ),
            ),
            const SizedBox(width: 12),
            Expanded(
              child: BalanceCard(
                label: 'Exceptions',
                value: Fmt.number(summary.exceptionCount),
                icon: Icons.warning_amber_outlined,
                color: const Color(0xFFB45309),
              ),
            ),
          ],
        ),
        const SizedBox(height: 16),
        SectionCard(
          title: 'Coverage',
          child: Column(
            children: [
              KeyValueRow(
                  'Statement lines', Fmt.number(summary.statementLines)),
              KeyValueRow('Ledger lines', Fmt.number(summary.ledgerLines)),
              KeyValueRow('Matched pairs', Fmt.number(summary.matched),
                  emphasize: true),
            ],
          ),
        ),
        const SizedBox(height: 16),
        SectionCard(
          title: 'Unmatched exposure',
          child: Column(
            children: [
              KeyValueRow(
                'Statement exceptions',
                '${Fmt.number(summary.unmatchedStatementLines)} - ${Fmt.money(summary.unmatchedStatementAmount)}',
              ),
              KeyValueRow(
                'Ledger exceptions',
                '${Fmt.number(summary.unmatchedLedgerLines)} - ${Fmt.money(summary.unmatchedLedgerAmount)}',
              ),
            ],
          ),
        ),
      ],
    );
  }
}

class _MatchesTab extends StatelessWidget {
  const _MatchesTab({required this.matches});
  final List<ReconciliationMatch> matches;

  @override
  Widget build(BuildContext context) {
    if (matches.isEmpty) {
      return const EmptyState(
        icon: Icons.checklist_rtl_outlined,
        message: 'No reconciliation matches yet.',
      );
    }
    return ListView.separated(
      physics: const AlwaysScrollableScrollPhysics(),
      padding: const EdgeInsets.all(16),
      itemCount: matches.length,
      separatorBuilder: (_, __) => const SizedBox(height: 8),
      itemBuilder: (_, i) => _MatchTile(match: matches[i]),
    );
  }
}

class _ExceptionsTab extends StatelessWidget {
  const _ExceptionsTab({required this.report, required this.canManage});
  final ReconciliationReport report;
  final bool canManage;

  @override
  Widget build(BuildContext context) {
    final count = report.unmatchedStatementLines.length +
        report.unmatchedLedgerLines.length;
    if (count == 0) {
      return const EmptyState(
        icon: Icons.verified_outlined,
        message: 'No reconciliation exceptions.',
      );
    }
    return ListView(
      physics: const AlwaysScrollableScrollPhysics(),
      padding: const EdgeInsets.all(16),
      children: [
        if (report.unmatchedStatementLines.isNotEmpty) ...[
          Text('Unmatched statement lines',
              style: Theme.of(context).textTheme.titleMedium),
          const SizedBox(height: 8),
          for (final line in report.unmatchedStatementLines)
            Padding(
              padding: const EdgeInsets.only(bottom: 8),
              child: _StatementLineTile(line: line, canManage: canManage),
            ),
          const SizedBox(height: 8),
        ],
        if (report.unmatchedLedgerLines.isNotEmpty) ...[
          Text('Unmatched ledger lines',
              style: Theme.of(context).textTheme.titleMedium),
          const SizedBox(height: 8),
          for (final line in report.unmatchedLedgerLines)
            Padding(
              padding: const EdgeInsets.only(bottom: 8),
              child: _LedgerLineTile(line: line),
            ),
        ],
      ],
    );
  }
}

class _MatchTile extends StatelessWidget {
  const _MatchTile({required this.match});
  final ReconciliationMatch match;

  @override
  Widget build(BuildContext context) {
    return Card(
      margin: EdgeInsets.zero,
      child: Padding(
        padding: const EdgeInsets.all(14),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Row(
              children: [
                const Icon(Icons.check_circle_outline,
                    color: Color(0xFF15803D), size: 18),
                const SizedBox(width: 8),
                Expanded(
                  child: Text(
                    match.statementLine.externalReference,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: const TextStyle(fontWeight: FontWeight.w700),
                  ),
                ),
                const SizedBox(width: 8),
                Text(
                  Fmt.money(match.statementLine.amount),
                  style: const TextStyle(fontWeight: FontWeight.w800),
                ),
              ],
            ),
            const SizedBox(height: 8),
            KeyValueRow('Statement', match.statementLine.description),
            KeyValueRow('Ledger', match.ledgerLine.description),
            KeyValueRow('Account', match.ledgerLine.accountName),
          ],
        ),
      ),
    );
  }
}

class _StatementLineTile extends StatelessWidget {
  const _StatementLineTile({required this.line, required this.canManage});
  final ReconciliationStatementLine line;
  final bool canManage;

  @override
  Widget build(BuildContext context) {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        _ReconciliationTile(
          icon: Icons.account_balance_wallet_outlined,
          color: const Color(0xFFB45309),
          title: line.externalReference.isEmpty
              ? Fmt.label(line.channel)
              : line.externalReference,
          subtitle: line.description,
          amount: line.amount,
          date: line.statementDate,
          trailing: line.accountLabel,
        ),
        if (canManage)
          Align(
            alignment: Alignment.centerRight,
            child: TextButton.icon(
              key: Key('attribute-statement-${line.id}'),
              onPressed: () => _selectCollectionAccount(context),
              icon: const Icon(Icons.account_balance_outlined),
              label: Text(
                line.collectionAccountId.isEmpty
                    ? 'Attribute account'
                    : 'Change account',
              ),
            ),
          ),
      ],
    );
  }

  Future<void> _selectCollectionAccount(BuildContext context) async {
    final container = ProviderScope.containerOf(context);
    try {
      final accounts =
          await container.read(reconciliationBankAccountsProvider.future);
      if (!context.mounted) return;
      final activeAccounts =
          accounts.where((account) => account.active).toList();
      final selected = await showDialog<String?>(
        context: context,
        builder: (dialogContext) => SimpleDialog(
          title: const Text('Attribute collection account'),
          children: [
            if (line.suggestedCollectionAccountId.isNotEmpty)
              SimpleDialogOption(
                key: const Key('confirm-suggested-account'),
                onPressed: () => Navigator.pop(
                  dialogContext,
                  line.suggestedCollectionAccountId,
                ),
                child: Text(
                  'Confirm suggestion: ${line.suggestedCollectionAccount}',
                ),
              ),
            for (final account in activeAccounts)
              SimpleDialogOption(
                onPressed: () => Navigator.pop(dialogContext, account.id),
                child: Text(
                  '${account.accountName} - ${account.bankName} - ${account.accountNumber}',
                ),
              ),
            if (line.collectionAccountId.isNotEmpty)
              SimpleDialogOption(
                key: const Key('clear-account-attribution'),
                onPressed: () => Navigator.pop(dialogContext, ''),
                child: const Text('Clear attribution'),
              ),
            if (activeAccounts.isEmpty &&
                line.suggestedCollectionAccountId.isEmpty)
              const Padding(
                padding: EdgeInsets.all(16),
                child: Text('No active SACCO bank account is available.'),
              ),
          ],
        ),
      );
      if (selected == null || !context.mounted) return;
      await container
          .read(adminRepositoryProvider)
          .assignStatementLineCollectionAccount(
            line.id,
            selected.isEmpty ? null : selected,
          );
      container.invalidate(reconciliationProvider);
      if (context.mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(
            content: Text(
              selected.isEmpty
                  ? 'Account attribution cleared.'
                  : 'Collection account attributed.',
            ),
          ),
        );
      }
    } catch (error) {
      if (context.mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(content: Text('$error')),
        );
      }
    }
  }
}

class _LedgerLineTile extends StatelessWidget {
  const _LedgerLineTile({required this.line});
  final ReconciliationLedgerLine line;

  @override
  Widget build(BuildContext context) {
    return _ReconciliationTile(
      icon: Icons.receipt_long_outlined,
      color: const Color(0xFFB91C1C),
      title:
          line.reference.isEmpty ? Fmt.label(line.sourceType) : line.reference,
      subtitle: line.description,
      amount: line.amount,
      date: line.postedAt,
      trailing: line.accountName,
    );
  }
}

class _ReconciliationTile extends StatelessWidget {
  const _ReconciliationTile({
    required this.icon,
    required this.color,
    required this.title,
    required this.subtitle,
    required this.amount,
    required this.date,
    required this.trailing,
  });

  final IconData icon;
  final Color color;
  final String title;
  final String subtitle;
  final num amount;
  final String date;
  final String trailing;

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    return Card(
      margin: EdgeInsets.zero,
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
              child: Icon(icon, color: color, size: 18),
            ),
            const SizedBox(width: 12),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    title.isEmpty ? 'No reference' : title,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: const TextStyle(fontWeight: FontWeight.w700),
                  ),
                  if (subtitle.isNotEmpty) ...[
                    const SizedBox(height: 2),
                    Text(
                      subtitle,
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: TextStyle(
                        fontSize: 12,
                        color: scheme.onSurfaceVariant,
                      ),
                    ),
                  ],
                  const SizedBox(height: 2),
                  Text(
                    trailing.isEmpty
                        ? Fmt.date(date)
                        : '$trailing - ${Fmt.date(date)}',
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
            Text(
              Fmt.money(amount),
              style: const TextStyle(fontWeight: FontWeight.w800),
            ),
          ],
        ),
      ),
    );
  }
}
