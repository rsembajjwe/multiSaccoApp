import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:intl/intl.dart';

import '../models.dart';
import '../providers.dart';
import '../widgets.dart';
import 'billing_administration_screen.dart';

class WalletSettingsScreen extends ConsumerWidget {
  const WalletSettingsScreen({super.key, required this.session});

  final PlatformSession session;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final wallet = ref.watch(proprietorWalletSettingsProvider);
    final inventory = ref.watch(smsInventoryProvider);
    final canManage = session.can('subscriptions:manage');
    return Scaffold(
      appBar: AppBar(title: const Text('Pesapal merchant verification')),
      body: RefreshIndicator(
        onRefresh: () async {
          ref.invalidate(proprietorWalletSettingsProvider);
          ref.invalidate(smsInventoryProvider);
          await Future.wait([
            ref.read(proprietorWalletSettingsProvider.future),
            ref.read(smsInventoryProvider.future),
          ]);
        },
        child: ListView(
          padding: const EdgeInsets.fromLTRB(16, 16, 16, 32),
          children: [
            const _PesapalOnlyCard(),
            const SizedBox(height: 12),
            AsyncPane(
              value: wallet,
              onRetry: () => ref.invalidate(proprietorWalletSettingsProvider),
              builder: (settings) => _PesapalSettingsCard(
                settings: settings,
                canManage: canManage,
                onEdit: () => _editSettings(context, ref, settings),
                onEditKyc: () => _editMerchantKyc(context, ref, settings),
              ),
            ),
            const SizedBox(height: 16),
            Text(
              'SMS wallet policy',
              style: Theme.of(
                context,
              ).textTheme.titleLarge?.copyWith(fontWeight: FontWeight.w900),
            ),
            const SizedBox(height: 10),
            AsyncPane(
              value: inventory,
              onRetry: () => ref.invalidate(smsInventoryProvider),
              builder: (summary) => _SmsPolicyCard(
                summary: summary,
                canManage: canManage,
                onOpen: () => Navigator.push(
                  context,
                  MaterialPageRoute(
                    builder: (_) =>
                        BillingAdministrationScreen(session: session),
                  ),
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }

  Future<void> _editSettings(
    BuildContext context,
    WidgetRef ref,
    ProprietorWalletSettings settings,
  ) async {
    var environment = settings.environment == 'live' ? 'live' : 'sandbox';
    var enabled = settings.enabled;
    final merchantName = TextEditingController(text: settings.merchantName);
    final consumerKey = TextEditingController();
    final consumerSecret = TextEditingController();
    final ipnId = TextEditingController(text: settings.ipnId);
    final ipnUrl = TextEditingController(text: settings.ipnUrl);
    final callbackUrl = TextEditingController(text: settings.callbackUrl);
    final formKey = GlobalKey<FormState>();
    final submit = await showDialog<bool>(
      context: context,
      builder: (dialogContext) => StatefulBuilder(
        builder: (context, setDialogState) => AlertDialog(
          title: const Text('Pesapal settings'),
          content: Form(
            key: formKey,
            child: SingleChildScrollView(
              child: Column(
                mainAxisSize: MainAxisSize.min,
                children: [
                  DropdownButtonFormField<String>(
                    initialValue: environment,
                    decoration: const InputDecoration(labelText: 'Environment'),
                    items: const [
                      DropdownMenuItem(
                        value: 'sandbox',
                        child: Text('Sandbox / testing'),
                      ),
                      DropdownMenuItem(
                        value: 'live',
                        child: Text('Live / production'),
                      ),
                    ],
                    onChanged: (value) => setDialogState(() {
                      environment = value ?? environment;
                      if (environment == 'live' &&
                          !settings.merchantKycApproved) {
                        enabled = false;
                      }
                    }),
                  ),
                  const SizedBox(height: 12),
                  _field(merchantName, 'Merchant name', required: true),
                  _secretField(
                    consumerKey,
                    'Consumer key',
                    settings.consumerKeyConfigured,
                  ),
                  _secretField(
                    consumerSecret,
                    'Consumer secret',
                    settings.consumerSecretConfigured,
                  ),
                  _field(ipnId, 'Registered IPN ID', required: enabled),
                  _field(
                    ipnUrl,
                    'Public IPN URL',
                    required: enabled,
                    keyboardType: TextInputType.url,
                  ),
                  _field(
                    callbackUrl,
                    'Customer callback URL',
                    required: enabled,
                    keyboardType: TextInputType.url,
                  ),
                  SwitchListTile(
                    contentPadding: EdgeInsets.zero,
                    value: enabled,
                    onChanged:
                        environment == 'live' && !settings.merchantKycApproved
                        ? null
                        : (value) => setDialogState(() => enabled = value),
                    title: const Text('Enable Pesapal collections'),
                    subtitle: Text(
                      environment == 'live' && !settings.merchantKycApproved
                          ? 'Record Pesapal merchant KYC approval before enabling live collections.'
                          : 'Enable only after sandbox verification.',
                    ),
                  ),
                ],
              ),
            ),
          ),
          actions: [
            TextButton(
              onPressed: () => Navigator.pop(dialogContext, false),
              child: const Text('Cancel'),
            ),
            FilledButton(
              onPressed: () {
                if (formKey.currentState?.validate() == true) {
                  Navigator.pop(dialogContext, true);
                }
              },
              child: const Text('Save'),
            ),
          ],
        ),
      ),
    );
    if (submit == true) {
      try {
        await ref
            .read(platformRepositoryProvider)
            .updateProprietorWalletSettings(
              environment: environment,
              merchantName: merchantName.text.trim(),
              consumerKey: consumerKey.text.trim(),
              consumerSecret: consumerSecret.text.trim(),
              ipnId: ipnId.text.trim(),
              ipnUrl: ipnUrl.text.trim(),
              callbackUrl: callbackUrl.text.trim(),
              enabled: enabled,
            );
        ref.invalidate(proprietorWalletSettingsProvider);
        if (context.mounted) {
          ScaffoldMessenger.of(context).showSnackBar(
            const SnackBar(content: Text('Pesapal wallet settings updated.')),
          );
        }
      } catch (error) {
        if (context.mounted) {
          ScaffoldMessenger.of(
            context,
          ).showSnackBar(SnackBar(content: Text('$error')));
        }
      }
    }
    merchantName.dispose();
    consumerKey.dispose();
    consumerSecret.dispose();
    ipnId.dispose();
    ipnUrl.dispose();
    callbackUrl.dispose();
  }

  Future<void> _editMerchantKyc(
    BuildContext context,
    WidgetRef ref,
    ProprietorWalletSettings settings,
  ) async {
    var status =
        const {
          'not_submitted',
          'pending',
          'approved',
          'rejected',
        }.contains(settings.merchantKycStatus)
        ? settings.merchantKycStatus
        : 'not_submitted';
    final reference = TextEditingController(
      text: settings.merchantKycReference,
    );
    final note = TextEditingController(text: settings.merchantKycNote);
    final formKey = GlobalKey<FormState>();
    final submit = await showDialog<bool>(
      context: context,
      builder: (dialogContext) => StatefulBuilder(
        builder: (context, setDialogState) => AlertDialog(
          title: const Text('Merchant KYC status'),
          content: Form(
            key: formKey,
            child: SingleChildScrollView(
              child: Column(
                mainAxisSize: MainAxisSize.min,
                children: [
                  const Text(
                    'Record the decision shown in the Pesapal merchant portal. Do not upload identity documents here.',
                  ),
                  const SizedBox(height: 12),
                  DropdownButtonFormField<String>(
                    initialValue: status,
                    decoration: const InputDecoration(labelText: 'Status'),
                    items: const [
                      DropdownMenuItem(
                        value: 'not_submitted',
                        child: Text('Not submitted'),
                      ),
                      DropdownMenuItem(
                        value: 'pending',
                        child: Text('Pending review'),
                      ),
                      DropdownMenuItem(
                        value: 'approved',
                        child: Text('Approved'),
                      ),
                      DropdownMenuItem(
                        value: 'rejected',
                        child: Text('Rejected'),
                      ),
                    ],
                    onChanged: (value) =>
                        setDialogState(() => status = value ?? status),
                  ),
                  const SizedBox(height: 12),
                  TextFormField(
                    controller: reference,
                    decoration: const InputDecoration(
                      labelText: 'Pesapal approval / case reference',
                    ),
                    validator: (value) =>
                        status == 'approved' &&
                            (value == null || value.trim().isEmpty)
                        ? 'Approval evidence is required.'
                        : null,
                  ),
                  const SizedBox(height: 12),
                  TextFormField(
                    controller: note,
                    maxLines: 3,
                    decoration: const InputDecoration(labelText: 'Review note'),
                  ),
                ],
              ),
            ),
          ),
          actions: [
            TextButton(
              onPressed: () => Navigator.pop(dialogContext, false),
              child: const Text('Cancel'),
            ),
            FilledButton(
              onPressed: () {
                if (formKey.currentState?.validate() == true) {
                  Navigator.pop(dialogContext, true);
                }
              },
              child: const Text('Record status'),
            ),
          ],
        ),
      ),
    );
    if (submit == true) {
      try {
        await ref
            .read(platformRepositoryProvider)
            .updateProprietorMerchantKyc(
              status: status,
              reference: reference.text.trim(),
              note: note.text.trim(),
            );
        ref.invalidate(proprietorWalletSettingsProvider);
        if (context.mounted) {
          ScaffoldMessenger.of(context).showSnackBar(
            const SnackBar(content: Text('Merchant KYC status recorded.')),
          );
        }
      } catch (error) {
        if (context.mounted) {
          ScaffoldMessenger.of(
            context,
          ).showSnackBar(SnackBar(content: Text('$error')));
        }
      }
    }
    reference.dispose();
    note.dispose();
  }

  Widget _field(
    TextEditingController controller,
    String label, {
    bool required = false,
    TextInputType? keyboardType,
  }) => Padding(
    padding: const EdgeInsets.only(bottom: 12),
    child: TextFormField(
      controller: controller,
      keyboardType: keyboardType,
      decoration: InputDecoration(labelText: label),
      validator: required
          ? (value) => value == null || value.trim().isEmpty
                ? 'This field is required.'
                : null
          : null,
    ),
  );

  Widget _secretField(
    TextEditingController controller,
    String label,
    bool configured,
  ) => Padding(
    padding: const EdgeInsets.only(bottom: 12),
    child: TextFormField(
      controller: controller,
      obscureText: true,
      enableSuggestions: false,
      autocorrect: false,
      decoration: InputDecoration(
        labelText: label,
        hintText: configured
            ? 'Configured — leave blank to keep'
            : 'Required before activation',
      ),
    ),
  );
}

class _PesapalOnlyCard extends StatelessWidget {
  const _PesapalOnlyCard();

  @override
  Widget build(BuildContext context) => Card(
    color: Theme.of(context).colorScheme.primaryContainer,
    child: const Padding(
      padding: EdgeInsets.all(16),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Icon(Icons.verified_user_outlined),
          SizedBox(width: 12),
          Expanded(
            child: Text(
              'Pesapal is the only payment gateway for money paid to the proprietor. SACCO-owned payment methods are configured separately.',
            ),
          ),
        ],
      ),
    ),
  );
}

class _PesapalSettingsCard extends StatelessWidget {
  const _PesapalSettingsCard({
    required this.settings,
    required this.canManage,
    required this.onEdit,
    required this.onEditKyc,
  });

  final ProprietorWalletSettings settings;
  final bool canManage;
  final VoidCallback onEdit;
  final VoidCallback onEditKyc;

  @override
  Widget build(BuildContext context) {
    final color = settings.enabled && settings.ready
        ? Colors.green.shade700
        : settings.ready
        ? Colors.orange.shade800
        : Theme.of(context).colorScheme.error;
    return Card(
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Row(
              children: [
                const Expanded(
                  child: Text(
                    'Pesapal merchant verification',
                    style: TextStyle(fontSize: 18, fontWeight: FontWeight.w900),
                  ),
                ),
                StatusPill(
                  settings.enabled
                      ? 'active'
                      : settings.ready
                      ? 'ready'
                      : 'setup_required',
                ),
              ],
            ),
            const SizedBox(height: 12),
            _line('Environment', label(settings.environment)),
            _line(
              'Merchant',
              settings.merchantName.isEmpty ? 'Not set' : settings.merchantName,
            ),
            _line('Currency', settings.currency),
            _line(
              'Consumer key',
              settings.consumerKeyConfigured ? 'Configured' : 'Missing',
            ),
            _line(
              'Consumer secret',
              settings.consumerSecretConfigured ? 'Configured' : 'Missing',
            ),
            _line(
              'IPN ID',
              settings.ipnId.isEmpty ? 'Missing' : settings.ipnId,
            ),
            _line('Merchant KYC', label(settings.merchantKycStatus)),
            if (settings.merchantKycReference.isNotEmpty)
              _line('KYC reference', settings.merchantKycReference),
            if (settings.merchantKycReviewedAt != null)
              _line(
                'KYC recorded',
                DateFormat.yMMMd().add_jm().format(
                  settings.merchantKycReviewedAt!.toLocal(),
                ),
              ),
            const SizedBox(height: 8),
            Text(
              settings.ready
                  ? settings.enabled
                        ? 'Pesapal collections are enabled.'
                        : 'Configuration is ready. Enable it after completing sandbox verification.'
                  : 'Missing: ${settings.missingSettings.join(', ')}',
              style: TextStyle(color: color, fontWeight: FontWeight.w800),
            ),
            if (canManage) ...[
              const SizedBox(height: 12),
              Row(
                children: [
                  Expanded(
                    child: OutlinedButton.icon(
                      onPressed: onEditKyc,
                      icon: const Icon(Icons.verified_user_outlined),
                      label: const Text('Update KYC'),
                    ),
                  ),
                  const SizedBox(width: 8),
                  Expanded(
                    child: FilledButton.icon(
                      onPressed: onEdit,
                      icon: const Icon(Icons.tune),
                      label: const Text('Configure'),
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

  Widget _line(String title, String value) => Padding(
    padding: const EdgeInsets.symmetric(vertical: 4),
    child: Row(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Expanded(child: Text(title)),
        Flexible(
          child: Text(
            value,
            textAlign: TextAlign.right,
            style: const TextStyle(fontWeight: FontWeight.w800),
          ),
        ),
      ],
    ),
  );
}

class _SmsPolicyCard extends StatelessWidget {
  const _SmsPolicyCard({
    required this.summary,
    required this.canManage,
    required this.onOpen,
  });

  final SmsInventorySummary summary;
  final bool canManage;
  final VoidCallback onOpen;

  @override
  Widget build(BuildContext context) {
    final formatter = NumberFormat.decimalPattern();
    return Card(
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            _line('Supply cost per SMS', money(summary.providerUnitCost)),
            _line('Customer selling rate', money(summary.saccoSellingRate)),
            _line(
              'Low-stock reserve',
              formatter.format(summary.lowStockThreshold),
            ),
            _line('Current reserve', formatter.format(summary.reserveCredits)),
            const SizedBox(height: 10),
            SizedBox(
              width: double.infinity,
              child: FilledButton.tonalIcon(
                onPressed: onOpen,
                icon: const Icon(Icons.tune),
                label: Text(
                  canManage
                      ? 'Manage SMS wallet policy'
                      : 'View SMS wallet policy',
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }

  Widget _line(String title, String value) => Padding(
    padding: const EdgeInsets.symmetric(vertical: 5),
    child: Row(
      children: [
        Expanded(child: Text(title)),
        Text(value, style: const TextStyle(fontWeight: FontWeight.w800)),
      ],
    ),
  );
}
