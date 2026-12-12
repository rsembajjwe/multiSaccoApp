import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../providers.dart';
import '../widgets.dart';

class OfficialOnboardingScreen extends ConsumerStatefulWidget {
  const OfficialOnboardingScreen({
    super.key,
    required this.tenantId,
    required this.tenantName,
  });

  final String tenantId;
  final String tenantName;

  @override
  ConsumerState<OfficialOnboardingScreen> createState() =>
      _OfficialOnboardingScreenState();
}

class _OfficialOnboardingScreenState
    extends ConsumerState<OfficialOnboardingScreen> {
  static const _offices = [
    'chairperson',
    'vice-chairperson',
    'treasurer',
    'secretary',
  ];

  final _formKey = GlobalKey<FormState>();
  final _names = <String, TextEditingController>{};
  final _emails = <String, TextEditingController>{};
  final _phones = <String, TextEditingController>{};
  final _channels = <String, String>{};
  bool _saving = false;

  @override
  void initState() {
    super.initState();
    for (final office in _offices) {
      _names[office] = TextEditingController();
      _emails[office] = TextEditingController();
      _phones[office] = TextEditingController();
      _channels[office] = 'sms';
    }
  }

  @override
  void dispose() {
    for (final controller in [
      ..._names.values,
      ..._emails.values,
      ..._phones.values,
    ]) {
      controller.dispose();
    }
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => Scaffold(
    appBar: AppBar(title: const Text('Onboard SACCO officials')),
    body: Form(
      key: _formKey,
      child: ListView(
        padding: const EdgeInsets.all(16),
        children: [
          Card(
            child: Padding(
              padding: const EdgeInsets.all(16),
              child: Text(
                'Create the four member-official records and their Staff App accounts for ${widget.tenantName}. Every official needs an active Ugandan mobile number; email is optional. Registration SMS costs use the proprietor SMS account.',
              ),
            ),
          ),
          const SizedBox(height: 12),
          for (final office in _offices) _officialCard(office),
          const SizedBox(height: 8),
          FilledButton.icon(
            onPressed: _saving ? null : _submit,
            icon: _saving
                ? const SizedBox.square(
                    dimension: 18,
                    child: CircularProgressIndicator(strokeWidth: 2),
                  )
                : const Icon(Icons.person_add_alt_1),
            label: Text(_saving ? 'Creating accounts...' : 'Create and invite'),
          ),
        ],
      ),
    ),
  );

  Widget _officialCard(String office) => Card(
    margin: const EdgeInsets.only(bottom: 12),
    child: Padding(
      padding: const EdgeInsets.all(14),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(
            label(office),
            style: const TextStyle(fontWeight: FontWeight.w800),
          ),
          const SizedBox(height: 10),
          TextFormField(
            controller: _names[office],
            decoration: const InputDecoration(labelText: 'Full name *'),
            validator: (value) => value == null || value.trim().isEmpty
                ? 'Enter the official’s full name.'
                : null,
          ),
          const SizedBox(height: 10),
          TextFormField(
            controller: _emails[office],
            keyboardType: TextInputType.emailAddress,
            decoration: const InputDecoration(
              labelText: 'Email (optional)',
              helperText: 'Required only when email delivery is selected',
            ),
            validator: (value) {
              final email = value?.trim() ?? '';
              if (email.isNotEmpty &&
                  !RegExp(r'^[^@\s]+@[^@\s]+\.[^@\s]+$').hasMatch(email)) {
                return 'Enter a valid email address.';
              }
              if (_channels[office] == 'email' && email.isEmpty) {
                return 'Email is required for email delivery.';
              }
              return null;
            },
          ),
          const SizedBox(height: 10),
          TextFormField(
            controller: _phones[office],
            keyboardType: TextInputType.phone,
            decoration: const InputDecoration(
              labelText: 'Active telephone',
              hintText: '+256 700 123456',
            ),
            validator: (value) {
              final phone = _normalizeUgandanPhone(value);
              if (phone == null) {
                return 'Enter an active Ugandan mobile number, such as 0772 123456.';
              }
              return null;
            },
          ),
          const SizedBox(height: 10),
          DropdownButtonFormField<String>(
            initialValue: _channels[office],
            decoration: const InputDecoration(
              labelText: 'Temporary-password channel',
            ),
            items: const [
              DropdownMenuItem(value: 'email', child: Text('Email')),
              DropdownMenuItem(value: 'sms', child: Text('SMS')),
            ],
            onChanged: (value) => setState(() {
              _channels[office] = value ?? 'sms';
            }),
          ),
        ],
      ),
    ),
  );

  Future<void> _submit() async {
    if (!(_formKey.currentState?.validate() ?? false)) return;
    setState(() => _saving = true);
    try {
      await ref.read(platformRepositoryProvider).onboardTenantOfficials(
        widget.tenantId,
        [
          for (final office in _offices)
            {
              'office': office,
              'fullName': _names[office]!.text.trim(),
              'email': _emails[office]!.text.trim(),
              'phone': _normalizeUgandanPhone(_phones[office]!.text)!,
              'deliveryChannel': _channels[office]!,
            },
        ],
      );
      if (!mounted) return;
      await showDialog<void>(
        context: context,
        builder: (context) => AlertDialog(
          title: const Text('Officials created'),
          content: const Text(
            'All four Staff App accounts were created. Their active telephone numbers receive SMS credentials from the proprietor SMS account; email remains optional.',
          ),
          actions: [
            TextButton(
              onPressed: () => Navigator.pop(context),
              child: const Text('Continue'),
            ),
          ],
        ),
      );
      if (mounted) Navigator.pop(context, true);
    } catch (error) {
      if (mounted) {
        ScaffoldMessenger.of(
          context,
        ).showSnackBar(SnackBar(content: Text('$error')));
      }
    } finally {
      if (mounted) setState(() => _saving = false);
    }
  }

  String? _normalizeUgandanPhone(String? value) {
    final compact = (value ?? '').replaceAll(RegExp(r'[()\s-]'), '');
    final normalized = compact.startsWith('+256')
        ? compact
        : compact.startsWith('256')
        ? '+$compact'
        : compact.startsWith('0')
        ? '+256${compact.substring(1)}'
        : compact;
    return RegExp(r'^\+2567\d{8}$').hasMatch(normalized) ? normalized : null;
  }
}
