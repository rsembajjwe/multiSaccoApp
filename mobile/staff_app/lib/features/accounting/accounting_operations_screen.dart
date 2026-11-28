import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/format.dart';
import '../../core/tabular_import.dart';
import '../../core/widgets/confirm_action.dart';
import '../../core/widgets/ui.dart';
import '../../domain/models.dart';
import '../../providers.dart';

class AccountingOperationsScreen extends ConsumerWidget {
  const AccountingOperationsScreen({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final session = ref.watch(sessionProvider).asData?.value;
    final canPost = session?.can('accounting:post') ?? false;
    return DefaultTabController(
      length: 3,
      child: Scaffold(
        appBar: AppBar(
          title: const Text('Accounting operations'),
          bottom: const TabBar(
            tabs: [
              Tab(text: 'Periods'),
              Tab(text: 'Assets'),
              Tab(text: 'Imports'),
            ],
          ),
        ),
        body: TabBarView(
          children: [
            _PeriodsTab(canPost: canPost),
            _AssetsTab(canPost: canPost),
            _ImportsTab(session: session),
          ],
        ),
      ),
    );
  }
}

class _PeriodsTab extends ConsumerWidget {
  const _PeriodsTab({required this.canPost});
  final bool canPost;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final periods = ref.watch(accountingPeriodsProvider);
    return Scaffold(
      floatingActionButton: canPost
          ? FloatingActionButton.extended(
              onPressed: () => _createPeriod(context, ref),
              icon: const Icon(Icons.add),
              label: const Text('Add period'),
            )
          : null,
      body: RefreshIndicator(
        onRefresh: () => ref.refresh(accountingPeriodsProvider.future),
        child: periods.when(
          loading: () => const Center(child: CircularProgressIndicator()),
          error: (error, _) => ListView(children: [
            Padding(
              padding: const EdgeInsets.all(24),
              child: Text('Could not load accounting periods. $error'),
            ),
          ]),
          data: (rows) => ListView(
            padding: const EdgeInsets.all(16),
            children: [
              const _InfoBanner(
                text:
                    'Closing a month blocks financial postings dated in that month. Reopen only when an approved correction must be posted.',
              ),
              const SizedBox(height: 12),
              if (rows.isEmpty)
                const SectionCard(
                  title: 'Accounting periods',
                  child: Text('No periods created yet.'),
                ),
              ...rows.map((period) => Card(
                    child: ListTile(
                      leading: const Icon(Icons.calendar_month_outlined),
                      title: Text(period.period),
                      subtitle: Text(period.closedAt.isEmpty
                          ? 'Open for posting'
                          : 'Closed ${Fmt.dateTime(period.closedAt)}'),
                      trailing: Row(
                        mainAxisSize: MainAxisSize.min,
                        children: [
                          StatusChip(period.status),
                          if (canPost)
                            PopupMenuButton<String>(
                              onSelected: (status) =>
                                  _changeStatus(context, ref, period, status),
                              itemBuilder: (_) => [
                                PopupMenuItem(
                                  value: period.status == 'closed'
                                      ? 'open'
                                      : 'closed',
                                  child: Text(period.status == 'closed'
                                      ? 'Reopen period'
                                      : 'Close period'),
                                ),
                              ],
                            ),
                        ],
                      ),
                    ),
                  )),
              const SizedBox(height: 80),
            ],
          ),
        ),
      ),
    );
  }

  Future<void> _createPeriod(BuildContext context, WidgetRef ref) async {
    final now = DateTime.now();
    final controller = TextEditingController(
        text: '${now.year}-${now.month.toString().padLeft(2, '0')}');
    final period = await showDialog<String>(
      context: context,
      builder: (context) => AlertDialog(
        title: const Text('Create accounting period'),
        content: TextField(
          controller: controller,
          decoration: const InputDecoration(
            labelText: 'Period',
            hintText: 'YYYY-MM',
          ),
        ),
        actions: [
          TextButton(
              onPressed: () => Navigator.pop(context),
              child: const Text('Cancel')),
          FilledButton(
              onPressed: () => Navigator.pop(context, controller.text.trim()),
              child: const Text('Create')),
        ],
      ),
    );
    controller.dispose();
    if (period == null || period.isEmpty) return;
    try {
      await ref.read(adminRepositoryProvider).createAccountingPeriod(period);
      ref.invalidate(accountingPeriodsProvider);
    } catch (error) {
      if (context.mounted) {
        ScaffoldMessenger.of(context)
            .showSnackBar(SnackBar(content: Text('$error')));
      }
    }
  }

  Future<void> _changeStatus(BuildContext context, WidgetRef ref,
      AccountingPeriodRecord period, String status) async {
    final confirmed = await confirmAction(
      context,
      title: status == 'closed'
          ? 'Close ${period.period}?'
          : 'Reopen ${period.period}?',
      message: status == 'closed'
          ? 'All ordinary postings dated in this month will be blocked.'
          : 'Authorized financial postings will become possible again.',
    );
    if (!confirmed) return;
    try {
      await ref.read(adminRepositoryProvider).setAccountingPeriodStatus(
            id: period.id,
            status: status,
          );
      ref.invalidate(accountingPeriodsProvider);
    } catch (error) {
      if (context.mounted) {
        ScaffoldMessenger.of(context)
            .showSnackBar(SnackBar(content: Text('$error')));
      }
    }
  }
}

class _AssetsTab extends ConsumerWidget {
  const _AssetsTab({required this.canPost});
  final bool canPost;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final assets = ref.watch(fixedAssetsProvider);
    return Scaffold(
      floatingActionButton: canPost
          ? FloatingActionButton.extended(
              onPressed: () => _addAsset(context, ref),
              icon: const Icon(Icons.add_business_outlined),
              label: const Text('Register asset'),
            )
          : null,
      body: RefreshIndicator(
        onRefresh: () => ref.refresh(fixedAssetsProvider.future),
        child: assets.when(
          loading: () => const Center(child: CircularProgressIndicator()),
          error: (error, _) => ListView(children: [
            Padding(
              padding: const EdgeInsets.all(24),
              child: Text('Could not load fixed assets. $error'),
            ),
          ]),
          data: (rows) {
            final cost = rows.fold<num>(0, (sum, item) => sum + item.cost);
            final netBook =
                rows.fold<num>(0, (sum, item) => sum + item.netBookValue);
            return ListView(
              padding: const EdgeInsets.all(16),
              children: [
                Row(children: [
                  Expanded(
                    child: BalanceCard(
                      label: 'Asset cost',
                      value: Fmt.money(cost),
                      icon: Icons.business_outlined,
                      color: const Color(0xFF2563EB),
                    ),
                  ),
                  const SizedBox(width: 12),
                  Expanded(
                    child: BalanceCard(
                      label: 'Net book value',
                      value: Fmt.money(netBook),
                      icon: Icons.account_balance_outlined,
                      color: const Color(0xFF0F766E),
                    ),
                  ),
                ]),
                const SizedBox(height: 12),
                if (rows.isEmpty)
                  const SectionCard(
                    title: 'Fixed assets',
                    child: Text('No fixed assets registered.'),
                  ),
                ...rows.map((asset) => Card(
                      child: ListTile(
                        onTap: () => _showAssetHistory(context, asset),
                        leading: const Icon(Icons.devices_other_outlined),
                        title: Text(asset.name),
                        subtitle: Text(
                          '${Fmt.label(asset.category)} · ${asset.reference}\n'
                          'Cost ${Fmt.money(asset.cost)} · NBV ${Fmt.money(asset.netBookValue)}',
                        ),
                        isThreeLine: true,
                        trailing: canPost && asset.status == 'active'
                            ? PopupMenuButton<String>(
                                tooltip: 'Asset actions',
                                onSelected: (action) =>
                                    _manageAsset(context, ref, asset, action),
                                itemBuilder: (_) => const [
                                  PopupMenuItem(
                                      value: 'transfer',
                                      child: Text('Transfer / assign')),
                                  PopupMenuItem(
                                      value: 'revalue', child: Text('Revalue')),
                                  PopupMenuItem(
                                      value: 'impair',
                                      child: Text('Record impairment')),
                                  PopupMenuItem(
                                      value: 'maintenance',
                                      child: Text('Record maintenance')),
                                  PopupMenuItem(
                                      value: 'dispose',
                                      child: Text('Dispose asset')),
                                ],
                              )
                            : StatusChip(asset.status),
                      ),
                    )),
                const SizedBox(height: 80),
              ],
            );
          },
        ),
      ),
    );
  }

  Future<void> _addAsset(BuildContext context, WidgetRef ref) async {
    final saved = await showModalBottomSheet<bool>(
      context: context,
      isScrollControlled: true,
      showDragHandle: true,
      builder: (_) => const _AssetForm(),
    );
    if (saved == true) ref.invalidate(fixedAssetsProvider);
  }

  Future<void> _manageAsset(BuildContext context, WidgetRef ref,
      FixedAssetRecord asset, String action) async {
    final saved = await showModalBottomSheet<bool>(
      context: context,
      isScrollControlled: true,
      showDragHandle: true,
      builder: (_) => _AssetLifecycleForm(asset: asset, action: action),
    );
    if (saved == true) ref.invalidate(fixedAssetsProvider);
  }

  Future<void> _showAssetHistory(
      BuildContext context, FixedAssetRecord asset) async {
    await showModalBottomSheet<void>(
      context: context,
      isScrollControlled: true,
      showDragHandle: true,
      builder: (_) => _AssetHistorySheet(asset: asset),
    );
  }
}

class _AssetHistorySheet extends ConsumerWidget {
  const _AssetHistorySheet({required this.asset});
  final FixedAssetRecord asset;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final history = ref.watch(fixedAssetLifecycleProvider(asset.id));
    return SafeArea(
      child: SizedBox(
        height: MediaQuery.sizeOf(context).height * 0.78,
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Padding(
              padding: const EdgeInsets.fromLTRB(20, 0, 20, 12),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(asset.name,
                      style: Theme.of(context).textTheme.titleLarge),
                  Text('${asset.reference} · ${Fmt.label(asset.status)}'),
                ],
              ),
            ),
            Expanded(
              child: history.when(
                loading: () => const Center(child: CircularProgressIndicator()),
                error: (error, _) => Center(
                  child: Padding(
                    padding: const EdgeInsets.all(24),
                    child: Text('Could not load asset history. $error'),
                  ),
                ),
                data: (events) => events.isEmpty
                    ? const Center(
                        child: Text('No lifecycle actions recorded yet.'))
                    : ListView.separated(
                        padding: const EdgeInsets.fromLTRB(16, 0, 16, 24),
                        itemCount: events.length,
                        separatorBuilder: (_, __) => const SizedBox(height: 8),
                        itemBuilder: (_, index) {
                          final event = events[index];
                          final valueChanged =
                              event.previousValue != event.newValue;
                          final locationChanged =
                              event.previousLocation != event.newLocation;
                          return Card(
                            child: ListTile(
                              leading: const Icon(Icons.history_outlined),
                              title: Text(Fmt.label(event.action)),
                              subtitle: Text([
                                Fmt.date(event.effectiveDate),
                                if (valueChanged)
                                  '${Fmt.money(event.previousValue)} → ${Fmt.money(event.newValue)}',
                                if (locationChanged)
                                  '${event.previousLocation.isEmpty ? 'Unassigned' : event.previousLocation} → ${event.newLocation.isEmpty ? 'Unassigned' : event.newLocation}',
                                event.notes,
                              ].join('\n')),
                              isThreeLine: true,
                            ),
                          );
                        },
                      ),
              ),
            ),
          ],
        ),
      ),
    );
  }
}

class _AssetLifecycleForm extends ConsumerStatefulWidget {
  const _AssetLifecycleForm({required this.asset, required this.action});

  final FixedAssetRecord asset;
  final String action;

  @override
  ConsumerState<_AssetLifecycleForm> createState() =>
      _AssetLifecycleFormState();
}

class _AssetLifecycleFormState extends ConsumerState<_AssetLifecycleForm> {
  final amount = TextEditingController();
  final location = TextEditingController();
  final notes = TextEditingController();
  final date = TextEditingController(
      text: DateTime.now().toIso8601String().substring(0, 10));
  bool busy = false;
  String? error;
  String disposalChannel = 'bank';
  late final String idempotencyKey;

  bool get needsAmount =>
      const {'revalue', 'impair', 'dispose'}.contains(widget.action);
  bool get needsLocation => widget.action == 'transfer';

  @override
  void initState() {
    super.initState();
    idempotencyKey =
        '${widget.asset.id}-${widget.action}-${DateTime.now().microsecondsSinceEpoch}';
    location.text = widget.asset.location;
    if (widget.action == 'revalue' || widget.action == 'impair') {
      amount.text = '${widget.asset.netBookValue}';
    }
    if (widget.action == 'dispose') amount.text = '0';
  }

  @override
  void dispose() {
    amount.dispose();
    location.dispose();
    notes.dispose();
    date.dispose();
    super.dispose();
  }

  Future<void> _save() async {
    final parsedAmount = needsAmount ? num.tryParse(amount.text.trim()) : null;
    if ((needsAmount && parsedAmount == null) ||
        (needsLocation && location.text.trim().isEmpty) ||
        notes.text.trim().isEmpty ||
        DateTime.tryParse(date.text.trim()) == null) {
      setState(() => error = 'Complete all required fields with valid values.');
      return;
    }
    setState(() {
      busy = true;
      error = null;
    });
    try {
      await ref.read(adminRepositoryProvider).updateFixedAssetLifecycle(
            assetId: widget.asset.id,
            action: widget.action,
            amount: parsedAmount,
            effectiveDate: date.text.trim(),
            channel: widget.action == 'dispose' ? disposalChannel : null,
            idempotencyKey: idempotencyKey,
            location: location.text,
            notes: notes.text,
          );
      if (mounted) Navigator.pop(context, true);
    } catch (exception) {
      if (mounted) setState(() => error = '$exception');
    } finally {
      if (mounted) setState(() => busy = false);
    }
  }

  @override
  Widget build(BuildContext context) => Padding(
        padding: EdgeInsets.fromLTRB(
            20, 0, 20, MediaQuery.viewInsetsOf(context).bottom + 20),
        child: SingleChildScrollView(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Text('${Fmt.label(widget.action)} ${widget.asset.name}',
                  style: Theme.of(context).textTheme.titleLarge),
              const SizedBox(height: 12),
              if (needsAmount)
                TextField(
                  controller: amount,
                  keyboardType:
                      const TextInputType.numberWithOptions(decimal: true),
                  decoration: InputDecoration(
                    labelText: widget.action == 'dispose'
                        ? 'Disposal proceeds'
                        : 'Current asset value',
                  ),
                ),
              if (needsLocation)
                TextField(
                  controller: location,
                  decoration: const InputDecoration(labelText: 'New location'),
                ),
              if (widget.action == 'dispose')
                DropdownButtonFormField<String>(
                  initialValue: disposalChannel,
                  decoration: const InputDecoration(
                    labelText: 'Proceeds received through',
                  ),
                  items: const [
                    DropdownMenuItem(
                        value: 'bank', child: Text('Bank account')),
                    DropdownMenuItem(
                        value: 'cash', child: Text('Cash on hand')),
                    DropdownMenuItem(
                        value: 'mobile_money',
                        child: Text('Mobile money wallet')),
                    DropdownMenuItem(
                        value: 'payroll_deduction',
                        child: Text('Payroll clearing')),
                  ],
                  onChanged: busy
                      ? null
                      : (value) =>
                          setState(() => disposalChannel = value ?? 'bank'),
                ),
              TextField(
                controller: date,
                decoration: const InputDecoration(
                    labelText: 'Effective date (YYYY-MM-DD)'),
              ),
              TextField(
                controller: notes,
                minLines: 2,
                maxLines: 4,
                decoration: InputDecoration(
                  labelText: widget.action == 'maintenance'
                      ? 'Maintenance details'
                      : 'Reason / supporting notes',
                ),
              ),
              if (widget.action == 'dispose')
                const Padding(
                  padding: EdgeInsets.only(top: 8),
                  child: Text(
                      'Disposal is final. The asset will remain in the register for audit purposes.'),
                ),
              if (error != null)
                Text(error!,
                    style:
                        TextStyle(color: Theme.of(context).colorScheme.error)),
              const SizedBox(height: 16),
              SizedBox(
                width: double.infinity,
                child: FilledButton(
                  onPressed: busy ? null : _save,
                  child: Text(busy ? 'Saving...' : 'Save asset action'),
                ),
              ),
            ],
          ),
        ),
      );
}

class _AssetForm extends ConsumerStatefulWidget {
  const _AssetForm();

  @override
  ConsumerState<_AssetForm> createState() => _AssetFormState();
}

class _AssetFormState extends ConsumerState<_AssetForm> {
  final name = TextEditingController();
  final cost = TextEditingController();
  final salvage = TextEditingController(text: '0');
  final life = TextEditingController(text: '36');
  final date = TextEditingController(
      text: DateTime.now().toIso8601String().substring(0, 10));
  final reference = TextEditingController();
  final location = TextEditingController();
  String category = 'technology';
  String channel = 'bank';
  bool busy = false;
  String? error;

  @override
  void dispose() {
    for (final controller in [
      name,
      cost,
      salvage,
      life,
      date,
      reference,
      location
    ]) {
      controller.dispose();
    }
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => Padding(
        padding: EdgeInsets.only(
          left: 20,
          right: 20,
          bottom: MediaQuery.viewInsetsOf(context).bottom + 20,
        ),
        child: SingleChildScrollView(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Text('Register fixed asset',
                  style: Theme.of(context).textTheme.titleLarge),
              TextField(
                  controller: name,
                  decoration: const InputDecoration(labelText: 'Asset name')),
              DropdownButtonFormField<String>(
                initialValue: category,
                decoration: const InputDecoration(labelText: 'Category'),
                items: const [
                  'equipment',
                  'furniture',
                  'vehicle',
                  'building',
                  'technology',
                  'other'
                ]
                    .map((value) =>
                        DropdownMenuItem(value: value, child: Text(value)))
                    .toList(),
                onChanged:
                    busy ? null : (value) => setState(() => category = value!),
              ),
              TextField(
                  controller: cost,
                  keyboardType: TextInputType.number,
                  decoration: const InputDecoration(labelText: 'Cost')),
              TextField(
                  controller: salvage,
                  keyboardType: TextInputType.number,
                  decoration:
                      const InputDecoration(labelText: 'Salvage value')),
              TextField(
                  controller: life,
                  keyboardType: TextInputType.number,
                  decoration:
                      const InputDecoration(labelText: 'Useful life (months)')),
              TextField(
                  controller: date,
                  decoration: const InputDecoration(
                      labelText: 'Purchase date (YYYY-MM-DD)')),
              DropdownButtonFormField<String>(
                initialValue: channel,
                decoration: const InputDecoration(labelText: 'Payment channel'),
                items: const ['bank', 'cash']
                    .map((value) =>
                        DropdownMenuItem(value: value, child: Text(value)))
                    .toList(),
                onChanged:
                    busy ? null : (value) => setState(() => channel = value!),
              ),
              TextField(
                  controller: reference,
                  decoration:
                      const InputDecoration(labelText: 'Reference (optional)')),
              TextField(
                  controller: location,
                  decoration: const InputDecoration(labelText: 'Location')),
              if (error != null)
                Text(error!,
                    style:
                        TextStyle(color: Theme.of(context).colorScheme.error)),
              const SizedBox(height: 16),
              SizedBox(
                width: double.infinity,
                child: FilledButton(
                  onPressed: busy ? null : _save,
                  child: Text(busy ? 'Saving…' : 'Register asset'),
                ),
              ),
            ],
          ),
        ),
      );

  Future<void> _save() async {
    final parsedCost = num.tryParse(cost.text.trim());
    final parsedSalvage = num.tryParse(salvage.text.trim());
    final parsedLife = int.tryParse(life.text.trim());
    if (name.text.trim().isEmpty ||
        parsedCost == null ||
        parsedCost <= 0 ||
        parsedSalvage == null ||
        parsedLife == null ||
        parsedLife <= 0 ||
        DateTime.tryParse(date.text.trim()) == null) {
      setState(
          () => error = 'Enter a valid name, cost, life and purchase date.');
      return;
    }
    setState(() {
      busy = true;
      error = null;
    });
    try {
      await ref.read(adminRepositoryProvider).createFixedAsset(
            name: name.text,
            category: category,
            cost: parsedCost,
            salvageValue: parsedSalvage,
            usefulLifeMonths: parsedLife,
            purchaseDate: date.text.trim(),
            channel: channel,
            reference: reference.text,
            location: location.text,
          );
      if (mounted) Navigator.pop(context, true);
    } catch (exception) {
      setState(() {
        busy = false;
        error = '$exception';
      });
    }
  }
}

class _ImportsTab extends StatelessWidget {
  const _ImportsTab({required this.session});
  final StaffSession? session;

  @override
  Widget build(BuildContext context) {
    final definitions = _imports
        .where((item) => session?.can(item.permission) == true)
        .toList();
    return ListView(
      padding: const EdgeInsets.all(16),
      children: [
        const _InfoBanner(
          text:
              'Every import must pass a dry run before Commit is enabled. Rows are tenant-scoped and committed all-or-nothing.',
        ),
        const SizedBox(height: 12),
        if (definitions.isEmpty)
          const SectionCard(
            title: 'Bulk imports',
            child: Text('Your role does not have bulk import permission.'),
          ),
        ...definitions.map((item) => Card(
              child: ListTile(
                leading: Icon(item.icon),
                title: Text(item.title),
                subtitle: Text(item.description),
                trailing: const Icon(Icons.chevron_right),
                onTap: () => Navigator.of(context).push(MaterialPageRoute(
                  builder: (_) => _ImportEditor(definition: item),
                )),
              ),
            )),
      ],
    );
  }
}

class _ImportEditor extends ConsumerStatefulWidget {
  const _ImportEditor({required this.definition});
  final _ImportDefinition definition;

  @override
  ConsumerState<_ImportEditor> createState() => _ImportEditorState();
}

class _ImportEditorState extends ConsumerState<_ImportEditor> {
  final csv = TextEditingController();
  bool loading = true;
  bool busy = false;
  String? error;
  MigrationImportResult? result;
  String? validatedCsv;

  @override
  void initState() {
    super.initState();
    _loadTemplate();
  }

  @override
  void dispose() {
    csv.dispose();
    super.dispose();
  }

  Future<void> _loadTemplate() async {
    try {
      final template = await ref
          .read(adminRepositoryProvider)
          .migrationTemplate(widget.definition.templatePath);
      if (mounted) {
        setState(() {
          csv.text = template.csv;
          loading = false;
        });
      }
    } catch (exception) {
      if (mounted) {
        setState(() {
          loading = false;
          error = '$exception';
        });
      }
    }
  }

  Future<void> _pickImportFile() async {
    try {
      final workbook = await pickTabularImportFile();
      if (workbook == null || !mounted) return;
      var selectedSheet = workbook.sheets.keys.first;
      if (workbook.sheets.length > 1) {
        final choice = await showDialog<String>(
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
        if (choice == null || !mounted) return;
        selectedSheet = choice;
      }
      setState(() {
        csv.text = workbook.sheets[selectedSheet]!;
        validatedCsv = null;
        result = null;
        error = null;
      });
    } catch (_) {
      setState(() => error =
          'The selected file could not be read. Use a valid UTF-8 CSV or Excel workbook.');
    }
  }

  @override
  Widget build(BuildContext context) => Scaffold(
        appBar: AppBar(title: Text(widget.definition.title)),
        body: loading
            ? const Center(child: CircularProgressIndicator())
            : ListView(
                padding: const EdgeInsets.all(16),
                children: [
                  Text(widget.definition.description),
                  const SizedBox(height: 12),
                  OutlinedButton.icon(
                    onPressed: busy ? null : _pickImportFile,
                    icon: const Icon(Icons.folder_open_outlined),
                    label: const Text('Select CSV or Excel file'),
                  ),
                  const SizedBox(height: 12),
                  TextField(
                    controller: csv,
                    minLines: 12,
                    maxLines: 24,
                    enabled: !busy,
                    style:
                        const TextStyle(fontFamily: 'monospace', fontSize: 12),
                    decoration: const InputDecoration(
                      labelText: 'Import data',
                      alignLabelWithHint: true,
                      border: OutlineInputBorder(),
                    ),
                    onChanged: (_) => setState(() {
                      validatedCsv = null;
                      result = null;
                    }),
                  ),
                  if (error != null) ...[
                    const SizedBox(height: 10),
                    Text(error!,
                        style: TextStyle(
                            color: Theme.of(context).colorScheme.error)),
                  ],
                  if (result != null) ...[
                    const SizedBox(height: 12),
                    SectionCard(
                      title: result!.valid
                          ? 'Validation passed'
                          : 'Validation errors',
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          Text(
                              '${result!.totalRows} row(s) checked · ${result!.createdCount} created'),
                          ...result!.errors.take(20).map((item) => Padding(
                                padding: const EdgeInsets.only(top: 6),
                                child: Text(
                                    'Row ${item.row} · ${item.field}: ${item.message}'),
                              )),
                        ],
                      ),
                    ),
                  ],
                  const SizedBox(height: 16),
                  Row(children: [
                    Expanded(
                      child: OutlinedButton.icon(
                        onPressed: busy ? null : () => _run(dryRun: true),
                        icon: const Icon(Icons.fact_check_outlined),
                        label: const Text('Validate'),
                      ),
                    ),
                    const SizedBox(width: 12),
                    Expanded(
                      child: FilledButton.icon(
                        onPressed: busy
                            ? null
                            : validatedCsv == csv.text && result?.valid == true
                                ? () => _run(dryRun: false)
                                : null,
                        icon: const Icon(Icons.upload_file_outlined),
                        label: Text(busy ? 'Working…' : 'Commit'),
                      ),
                    ),
                  ]),
                ],
              ),
      );

  Future<void> _run({required bool dryRun}) async {
    List<Map<String, dynamic>> rows;
    try {
      rows = parseMigrationCsv(csv.text);
    } catch (exception) {
      setState(() => error = '$exception');
      return;
    }
    if (!dryRun) {
      final confirmed = await confirmAction(
        context,
        title: 'Commit ${rows.length} row(s)?',
        message:
            'This posts the validated import. Financial records must be corrected through audited reversals, not deletion.',
      );
      if (!confirmed) return;
    }
    setState(() {
      busy = true;
      error = null;
    });
    try {
      final response =
          await ref.read(adminRepositoryProvider).runMigrationImport(
                path: widget.definition.importPath,
                rows: rows,
                dryRun: dryRun,
              );
      if (!mounted) return;
      setState(() {
        busy = false;
        result = response;
        validatedCsv = dryRun && response.valid ? csv.text : null;
      });
      if (!dryRun && response.valid) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(
              content: Text(
                  'Import completed: ${response.createdCount} record(s) created.')),
        );
      }
    } catch (exception) {
      if (mounted) {
        setState(() {
          busy = false;
          error = '$exception';
        });
      }
    }
  }
}

List<Map<String, dynamic>> parseMigrationCsv(String source) =>
    parseCsvRows(source);

class _InfoBanner extends StatelessWidget {
  const _InfoBanner({required this.text});
  final String text;

  @override
  Widget build(BuildContext context) => Container(
        padding: const EdgeInsets.all(14),
        decoration: BoxDecoration(
          color: Theme.of(context).colorScheme.primaryContainer,
          borderRadius: BorderRadius.circular(12),
        ),
        child: Row(children: [
          const Icon(Icons.info_outline),
          const SizedBox(width: 10),
          Expanded(child: Text(text)),
        ]),
      );
}

class _ImportDefinition {
  const _ImportDefinition(this.title, this.description, this.templatePath,
      this.importPath, this.permission, this.icon);
  final String title;
  final String description;
  final String templatePath;
  final String importPath;
  final String permission;
  final IconData icon;
}

const _imports = [
  _ImportDefinition(
      'Members',
      'Create member accounts from approved source data.',
      '/members/import-template',
      '/members/import',
      'members:create',
      Icons.groups_outlined),
  _ImportDefinition(
      'Member KYC and contacts',
      'Import next of kin, beneficiaries, documents and KYC status.',
      '/members/metadata-import-template',
      '/members/metadata-import',
      'members:create',
      Icons.badge_outlined),
  _ImportDefinition(
      'Opening balances',
      'Post approved savings, shares and welfare opening balances.',
      '/financial-transactions/opening-balances/import-template',
      '/financial-transactions/opening-balances/import',
      'accounting:post',
      Icons.account_balance_wallet_outlined),
  _ImportDefinition(
      'Savings deposits',
      'Create bulk savings deposits for existing members.',
      '/financial-transactions/savings/import-template',
      '/financial-transactions/savings/import',
      'accounting:post',
      Icons.savings_outlined),
  _ImportDefinition(
      'Loan book',
      'Migrate active or paid historical loans.',
      '/loans/import-template',
      '/loans/import',
      'loans:approve',
      Icons.request_quote_outlined),
  _ImportDefinition(
      'Loan repayments',
      'Migrate historical repayments without reducing balances twice.',
      '/loans/repayments/import-template',
      '/loans/repayments/import',
      'loans:approve',
      Icons.payments_outlined),
];
