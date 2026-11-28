import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../models.dart';
import '../providers.dart';
import '../widgets.dart';
import 'official_onboarding_screen.dart';

class SaccoLifecycleScreen extends ConsumerStatefulWidget {
  const SaccoLifecycleScreen({
    super.key,
    required this.tenantId,
    required this.session,
  });
  final String tenantId;
  final PlatformSession session;

  @override
  ConsumerState<SaccoLifecycleScreen> createState() =>
      _SaccoLifecycleScreenState();
}

class _SaccoLifecycleScreenState extends ConsumerState<SaccoLifecycleScreen> {
  bool _changed = false;
  String? _resendingOffice;

  @override
  Widget build(BuildContext context) {
    final lifecycle = ref.watch(saccoLifecycleProvider(widget.tenantId));
    return PopScope(
      canPop: false,
      onPopInvokedWithResult: (didPop, result) {
        if (!didPop) Navigator.pop(context, _changed);
      },
      child: Scaffold(
        appBar: AppBar(
          title: const Text('Manage SACCO'),
          actions: [
            IconButton(onPressed: _refresh, icon: const Icon(Icons.refresh)),
          ],
        ),
        body: AsyncPane(
          value: lifecycle,
          onRetry: _refresh,
          builder: (data) => ListView(
            padding: const EdgeInsets.all(16),
            children: [
              _detailsCard(data),
              const SizedBox(height: 12),
              _collectionCard(data),
              const SizedBox(height: 12),
              _officialsCard(data),
              const SizedBox(height: 12),
              _accountsCard(data),
              if (widget.session.can('tenants:delete')) ...[
                const SizedBox(height: 18),
                _deletionCard(data.tenant),
              ],
            ],
          ),
        ),
      ),
    );
  }

  bool get _canManage => widget.session.can('tenants:manage');

  Widget _detailsCard(SaccoLifecycleData data) => Card(
    child: Padding(
      padding: const EdgeInsets.all(16),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            children: [
              Expanded(
                child: Text(
                  data.tenant.name,
                  style: const TextStyle(
                    fontSize: 20,
                    fontWeight: FontWeight.w900,
                  ),
                ),
              ),
              StatusPill(data.tenant.status),
              if (_canManage)
                IconButton(
                  onPressed: () => _editDetails(data.tenant),
                  icon: const Icon(Icons.edit_outlined),
                ),
            ],
          ),
          _line('SACCO code', data.tenant.code),
          _line('Registration', data.tenant.registrationNo),
          _line('District', data.tenant.district),
          _line('Country', data.tenant.country),
          _line('Package', data.tenant.packageId),
        ],
      ),
    ),
  );

  Widget _collectionCard(SaccoLifecycleData data) => Card(
    child: Padding(
      padding: const EdgeInsets.all(16),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          const Text(
            'Collection controls',
            style: TextStyle(fontSize: 18, fontWeight: FontWeight.w900),
          ),
          const SizedBox(height: 8),
          _line('Allowed mode', label(data.tenant.allowedCollectionMode)),
          _line(
            'Mobile money active',
            data.tenant.mobileMoneyActive ? 'Yes' : 'No',
          ),
          _line('Bank active', data.tenant.bankActive ? 'Yes' : 'No'),
          if (_canManage) ...[
            const SizedBox(height: 10),
            OutlinedButton.icon(
              onPressed: () => _editCollections(data.tenant),
              icon: const Icon(Icons.tune),
              label: const Text('Configure collections'),
            ),
          ],
        ],
      ),
    ),
  );

  Widget _officialsCard(SaccoLifecycleData data) {
    final officialsByOffice = {
      for (final official in data.officials) official.office: official,
    };
    return Card(
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            const Text(
              'SACCO officials',
              style: TextStyle(fontSize: 18, fontWeight: FontWeight.w900),
            ),
            const SizedBox(height: 8),
            if (_canManage &&
                data.officials.every((item) => item.memberId.isEmpty)) ...[
              FilledButton.icon(
                onPressed: () => _onboardOfficials(data),
                icon: const Icon(Icons.group_add_outlined),
                label: const Text('Create four staff accounts'),
              ),
              const SizedBox(height: 8),
            ],
            for (final office in const [
              'chairperson',
              'vice-chairperson',
              'treasurer',
              'secretary',
            ])
              _officialTile(data, office, officialsByOffice[office]),
          ],
        ),
      ),
    );
  }

  Future<void> _onboardOfficials(SaccoLifecycleData data) async {
    final changed = await Navigator.push<bool>(
      context,
      MaterialPageRoute(
        builder: (_) => OfficialOnboardingScreen(
          tenantId: data.tenant.id,
          tenantName: data.tenant.name,
        ),
      ),
    );
    if (changed == true) {
      _changed = true;
      _refresh();
    }
  }

  Widget _officialTile(
    SaccoLifecycleData data,
    String office,
    SaccoOfficialItem? official,
  ) {
    final assigned = official?.fullName.isNotEmpty == true;
    final canResend =
        _canManage &&
        assigned &&
        official!.staffAccessGranted &&
        (official.email.isNotEmpty || official.phone.isNotEmpty);
    return Column(
      children: [
        ListTile(
          contentPadding: EdgeInsets.zero,
          leading: const Icon(Icons.badge_outlined),
          title: Text(label(office)),
          subtitle: Text(
            assigned
                ? '${official!.fullName} (${official.membershipNo})\n'
                      'Email: ${official.email.isEmpty ? 'Not provided' : official.email}\n'
                      'Phone: ${official.phone.isEmpty ? 'Not provided' : official.phone}\n'
                      'Login username: email or phone number'
                : 'Not assigned',
          ),
          isThreeLine: assigned,
          trailing: _canManage ? const Icon(Icons.swap_horiz) : null,
          onTap: _canManage
              ? () => _assignOfficial(data, office, official?.memberId ?? '')
              : null,
        ),
        if (canResend)
          Align(
            alignment: Alignment.centerLeft,
            child: Wrap(
              spacing: 8,
              children: [
                if (official.email.isNotEmpty)
                  OutlinedButton.icon(
                    onPressed: _resendingOffice == null
                        ? () => _resendInvitation(official, 'email')
                        : null,
                    icon: const Icon(Icons.email_outlined),
                    label: Text(
                      _resendingOffice == office
                          ? 'Sending...'
                          : 'Resend by email',
                    ),
                  ),
                if (official.phone.isNotEmpty)
                  OutlinedButton.icon(
                    onPressed: _resendingOffice == null
                        ? () => _resendInvitation(official, 'sms')
                        : null,
                    icon: const Icon(Icons.sms_outlined),
                    label: Text(
                      _resendingOffice == office
                          ? 'Sending...'
                          : 'Resend by SMS',
                    ),
                  ),
              ],
            ),
          ),
        if (assigned && official?.staffAccessGranted != true)
          const Align(
            alignment: Alignment.centerLeft,
            child: Text(
              'Staff access must be granted before invitations can be resent.',
            ),
          ),
      ],
    );
  }

  Future<void> _resendInvitation(
    SaccoOfficialItem official,
    String channel,
  ) async {
    setState(() => _resendingOffice = official.office);
    try {
      final result = await ref
          .read(platformRepositoryProvider)
          .resendOfficialInvitation(
            memberId: official.memberId,
            office: official.office,
            deliveryChannel: channel,
          );
      if (!mounted) return;
      final recipient = stringValue(result['recipient']);
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(
          content: Text(
            'A new temporary password was sent by ${label(channel)}${recipient.isEmpty ? '' : ' to $recipient'}.',
          ),
        ),
      );
    } catch (error) {
      if (mounted) {
        ScaffoldMessenger.of(
          context,
        ).showSnackBar(SnackBar(content: Text('$error')));
      }
    } finally {
      if (mounted) setState(() => _resendingOffice = null);
    }
  }

  Widget _accountsCard(SaccoLifecycleData data) => Card(
    child: Padding(
      padding: const EdgeInsets.all(16),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            children: [
              const Expanded(
                child: Text(
                  'Collection accounts',
                  style: TextStyle(fontSize: 18, fontWeight: FontWeight.w900),
                ),
              ),
              if (_canManage)
                IconButton(
                  onPressed: () => _addAccount(data.tenant),
                  icon: const Icon(Icons.add_card),
                ),
            ],
          ),
          if (data.paymentAccounts.isEmpty)
            const Padding(
              padding: EdgeInsets.symmetric(vertical: 12),
              child: Text('No collection accounts configured.'),
            )
          else
            ...data.paymentAccounts.map(
              (account) => Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  SwitchListTile(
                    contentPadding: EdgeInsets.zero,
                    value: account.active,
                    onChanged: _canManage
                        ? (value) => _toggleAccount(account, value)
                        : null,
                    title: Text(account.accountName),
                    subtitle: Text(
                      '${label(account.channel)}${account.network.isEmpty ? '' : ' - ${account.network}'}\n${account.accountNumber}'
                      '${account.channel == 'bank' ? '\nVerification: ${label(account.verificationStatus)}' : ''}'
                      '${account.bankDocumentPresent ? '\nEvidence: ${account.bankDocumentOriginalName}' : ''}'
                      '${account.reviewReason.isNotEmpty ? '\nReview note: ${account.reviewReason}' : ''}',
                    ),
                    isThreeLine: true,
                  ),
                  if (_canManage &&
                      account.channel == 'bank' &&
                      account.verificationStatus == 'pending_review')
                    Wrap(
                      spacing: 8,
                      children: [
                        FilledButton.icon(
                          onPressed: () => _reviewBankAccount(account, true),
                          icon: const Icon(Icons.verified_outlined),
                          label: const Text('Confirm bank account'),
                        ),
                        OutlinedButton.icon(
                          onPressed: () => _reviewBankAccount(account, false),
                          icon: const Icon(Icons.block_outlined),
                          label: const Text('Reject'),
                        ),
                      ],
                    ),
                  const Divider(),
                ],
              ),
            ),
        ],
      ),
    ),
  );

  Widget _deletionCard(TenantLifecycleDetail tenant) => Card(
    color: Theme.of(context).colorScheme.errorContainer,
    child: Padding(
      padding: const EdgeInsets.all(16),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          const Text(
            'Permanent deletion',
            style: TextStyle(fontWeight: FontWeight.w900),
          ),
          const SizedBox(height: 6),
          const Text(
            'Deletion is blocked when financial history exists and may be disabled on production.',
          ),
          const SizedBox(height: 10),
          OutlinedButton.icon(
            onPressed: () => _deleteTenant(tenant),
            icon: const Icon(Icons.delete_forever),
            label: const Text('Delete SACCO'),
          ),
        ],
      ),
    ),
  );

  Widget _line(String name, String value) => Padding(
    padding: const EdgeInsets.symmetric(vertical: 4),
    child: Row(
      children: [
        Expanded(child: Text(name)),
        Flexible(
          child: Text(
            value.isEmpty ? 'Not set' : value,
            textAlign: TextAlign.right,
            style: const TextStyle(fontWeight: FontWeight.w800),
          ),
        ),
      ],
    ),
  );

  void _refresh() => ref.invalidate(saccoLifecycleProvider(widget.tenantId));

  Future<void> _run(Future<void> Function() action, String success) async {
    try {
      await action();
      _changed = true;
      _refresh();
      if (mounted) {
        ScaffoldMessenger.of(
          context,
        ).showSnackBar(SnackBar(content: Text(success)));
      }
    } catch (error) {
      if (mounted) {
        ScaffoldMessenger.of(
          context,
        ).showSnackBar(SnackBar(content: Text('$error')));
      }
    }
  }

  Future<void> _editDetails(TenantLifecycleDetail tenant) async {
    final name = TextEditingController(text: tenant.name);
    final registration = TextEditingController(text: tenant.registrationNo);
    final district = TextEditingController(text: tenant.district);
    final country = TextEditingController(text: tenant.country);
    final submit = await showDialog<bool>(
      context: context,
      builder: (dialogContext) => AlertDialog(
        title: const Text('Edit SACCO details'),
        content: SingleChildScrollView(
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              _field(name, 'SACCO name'),
              _field(registration, 'Registration number'),
              _field(district, 'District'),
              _field(country, 'Country'),
            ],
          ),
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(dialogContext, false),
            child: const Text('Cancel'),
          ),
          FilledButton(
            onPressed: () => Navigator.pop(dialogContext, true),
            child: const Text('Save'),
          ),
        ],
      ),
    );
    if (submit == true) {
      await _run(
        () => ref
            .read(platformRepositoryProvider)
            .updateTenantDetails(
              tenant.id,
              name: name.text.trim(),
              registrationNo: registration.text.trim(),
              district: district.text.trim(),
              country: country.text.trim(),
            ),
        'SACCO details updated.',
      );
    }
    name.dispose();
    registration.dispose();
    district.dispose();
    country.dispose();
  }

  Future<void> _editCollections(TenantLifecycleDetail tenant) async {
    var mode = tenant.allowedCollectionMode;
    var mobile = tenant.mobileMoneyActive;
    var bank = tenant.bankActive;
    final submit = await showDialog<bool>(
      context: context,
      builder: (dialogContext) => StatefulBuilder(
        builder: (context, setDialogState) => AlertDialog(
          title: const Text('Collection controls'),
          content: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              DropdownButtonFormField<String>(
                initialValue: mode,
                decoration: const InputDecoration(
                  labelText: 'Allowed collection mode',
                ),
                items: const [
                  DropdownMenuItem(value: 'NONE', child: Text('None')),
                  DropdownMenuItem(
                    value: 'MOBILE_MONEY_ONLY',
                    enabled: false,
                    child: Text('Mobile money only'),
                  ),
                  DropdownMenuItem(
                    value: 'BANK_ONLY',
                    child: Text('Bank only'),
                  ),
                  DropdownMenuItem(
                    value: 'BOTH',
                    enabled: false,
                    child: Text('Both'),
                  ),
                ],
                onChanged: (value) => setDialogState(() {
                  mode = value ?? mode;
                  if (mode == 'NONE' || mode == 'BANK_ONLY') mobile = false;
                  if (mode == 'NONE' || mode == 'MOBILE_MONEY_ONLY') {
                    bank = false;
                  }
                }),
              ),
              SwitchListTile(
                value: mobile,
                onChanged: null,
                title: const Text('Activate mobile money'),
                subtitle: const Text(
                  'Temporarily disabled while provider configuration is completed. Verified SACCO KYC will be required when activation becomes available.',
                ),
              ),
              SwitchListTile(
                value: bank,
                onChanged: mode == 'BANK_ONLY' || mode == 'BOTH'
                    ? (value) => setDialogState(() => bank = value)
                    : null,
                title: const Text('Activate bank collection'),
              ),
            ],
          ),
          actions: [
            TextButton(
              onPressed: () => Navigator.pop(dialogContext, false),
              child: const Text('Cancel'),
            ),
            FilledButton(
              onPressed: () => Navigator.pop(dialogContext, true),
              child: const Text('Apply'),
            ),
          ],
        ),
      ),
    );
    if (submit == true) {
      await _run(() async {
        final repository = ref.read(platformRepositoryProvider);
        await repository.updateCollectionMode(tenant.id, mode);
        await repository.updateCollectionSettings(
          tenant.id,
          mobileMoneyActive: mobile,
          bankActive: bank,
        );
      }, 'Collection controls updated.');
    }
  }

  Future<void> _assignOfficial(
    SaccoLifecycleData data,
    String office,
    String currentMemberId,
  ) async {
    if (data.members.isEmpty) {
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(
          content: Text('Add SACCO members before assigning officials.'),
        ),
      );
      return;
    }
    var memberId = currentMemberId.isEmpty
        ? data.members.first.id
        : currentMemberId;
    final submit = await showDialog<bool>(
      context: context,
      builder: (dialogContext) => StatefulBuilder(
        builder: (context, setDialogState) => AlertDialog(
          title: Text('Assign ${label(office)}'),
          content: DropdownButtonFormField<String>(
            initialValue: memberId,
            isExpanded: true,
            items: data.members
                .map(
                  (member) => DropdownMenuItem(
                    value: member.id,
                    child: Text(member.name),
                  ),
                )
                .toList(),
            onChanged: (value) =>
                setDialogState(() => memberId = value ?? memberId),
          ),
          actions: [
            TextButton(
              onPressed: () => Navigator.pop(dialogContext, false),
              child: const Text('Cancel'),
            ),
            FilledButton(
              onPressed: () => Navigator.pop(dialogContext, true),
              child: const Text('Assign'),
            ),
          ],
        ),
      ),
    );
    if (submit == true) {
      await _run(
        () => ref
            .read(platformRepositoryProvider)
            .assignOfficial(data.tenant.id, office, memberId),
        '${label(office)} updated.',
      );
    }
  }

  Future<void> _addAccount(TenantLifecycleDetail tenant) async {
    var channel = 'bank';
    final network = TextEditingController();
    final accountName = TextEditingController();
    final accountNumber = TextEditingController();
    final bankName = TextEditingController();
    final submit = await showDialog<bool>(
      context: context,
      builder: (dialogContext) => StatefulBuilder(
        builder: (context, setDialogState) => AlertDialog(
          title: const Text('Add collection account'),
          content: SingleChildScrollView(
            child: Column(
              mainAxisSize: MainAxisSize.min,
              children: [
                DropdownButtonFormField<String>(
                  initialValue: channel,
                  items: const [
                    DropdownMenuItem(value: 'bank', child: Text('Bank')),
                  ],
                  onChanged: (value) =>
                      setDialogState(() => channel = value ?? channel),
                ),
                _field(network, 'Network (MTN/Airtel)'),
                _field(accountName, 'Account name'),
                _field(accountNumber, 'Account number'),
                if (channel == 'bank') _field(bankName, 'Bank name'),
              ],
            ),
          ),
          actions: [
            TextButton(
              onPressed: () => Navigator.pop(dialogContext, false),
              child: const Text('Cancel'),
            ),
            FilledButton(
              onPressed: () => Navigator.pop(dialogContext, true),
              child: const Text('Add'),
            ),
          ],
        ),
      ),
    );
    if (submit == true) {
      await _run(
        () =>
            ref.read(platformRepositoryProvider).addPaymentAccount(tenant.id, {
              'channel': channel,
              'network': network.text.trim(),
              'accountName': accountName.text.trim(),
              'accountNumber': accountNumber.text.trim(),
              'bankName': bankName.text.trim(),
              'active': true,
            }),
        'Collection account added.',
      );
    }
    network.dispose();
    accountName.dispose();
    accountNumber.dispose();
    bankName.dispose();
  }

  Future<void> _toggleAccount(SaccoPaymentAccountItem account, bool active) =>
      _run(
        () => ref
            .read(platformRepositoryProvider)
            .updatePaymentAccount(widget.tenantId, account, active),
        'Collection account updated.',
      );

  Future<void> _reviewBankAccount(
    SaccoPaymentAccountItem account,
    bool confirmed,
  ) async {
    final reason = confirmed
        ? 'Bank document and account ownership confirmed by Proprietor.'
        : await reasonDialog(
            context,
            title: 'Reject bank account evidence',
            actionLabel: 'Reject',
          );
    if (reason == null || reason.trim().isEmpty) return;
    await _run(
      () => ref
          .read(platformRepositoryProvider)
          .reviewBankAccount(
            tenantId: widget.tenantId,
            accountId: account.id,
            status: confirmed ? 'confirmed' : 'rejected',
            reason: reason,
          ),
      confirmed ? 'Bank account confirmed.' : 'Bank account rejected.',
    );
  }

  Future<void> _deleteTenant(TenantLifecycleDetail tenant) async {
    final confirmation = TextEditingController();
    final submit = await showDialog<bool>(
      context: context,
      builder: (dialogContext) => AlertDialog(
        title: Text('Delete ${tenant.name}?'),
        content: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            const Text(
              'This is permanent. Type the SACCO code exactly to continue.',
            ),
            const SizedBox(height: 12),
            TextField(
              controller: confirmation,
              decoration: InputDecoration(labelText: tenant.code),
            ),
          ],
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(dialogContext, false),
            child: const Text('Cancel'),
          ),
          FilledButton(
            onPressed: () => Navigator.pop(dialogContext, true),
            child: const Text('Delete permanently'),
          ),
        ],
      ),
    );
    if (submit == true && mounted) {
      try {
        await ref
            .read(platformRepositoryProvider)
            .deleteTenant(tenant.id, confirmation.text.trim());
        if (mounted) {
          Navigator.pop(context, true);
        }
      } catch (error) {
        if (mounted) {
          ScaffoldMessenger.of(
            context,
          ).showSnackBar(SnackBar(content: Text('$error')));
        }
      }
    }
    confirmation.dispose();
  }

  Widget _field(TextEditingController controller, String labelText) => Padding(
    padding: const EdgeInsets.only(bottom: 10),
    child: TextField(
      controller: controller,
      decoration: InputDecoration(labelText: labelText),
    ),
  );
}
