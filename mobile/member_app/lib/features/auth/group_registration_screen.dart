import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/mobile_money.dart';
import '../../providers.dart';

class GroupRegistrationScreen extends ConsumerStatefulWidget {
  const GroupRegistrationScreen({super.key});

  @override
  ConsumerState<GroupRegistrationScreen> createState() =>
      _GroupRegistrationScreenState();
}

class _GroupRegistrationScreenState
    extends ConsumerState<GroupRegistrationScreen> {
  final _formKey = GlobalKey<FormState>();
  final _groupName = TextEditingController();
  final _address = TextEditingController();
  final _chairmanName = TextEditingController();
  final _chairmanPhone = TextEditingController();
  final _chairmanEmail = TextEditingController();
  final _viceChairName = TextEditingController();
  final _viceChairPhone = TextEditingController();
  final _viceChairEmail = TextEditingController();
  final _secretaryName = TextEditingController();
  final _secretaryPhone = TextEditingController();
  final _secretaryEmail = TextEditingController();
  final _treasurerName = TextEditingController();
  final _treasurerPhone = TextEditingController();
  final _treasurerEmail = TextEditingController();
  bool _busy = false;
  String? _error;
  String? _nameFeedback;
  bool _checkingName = false;

  @override
  void dispose() {
    for (final controller in [
      _groupName,
      _address,
      _chairmanName,
      _chairmanPhone,
      _chairmanEmail,
      _viceChairName,
      _viceChairPhone,
      _viceChairEmail,
      _secretaryName,
      _secretaryPhone,
      _secretaryEmail,
      _treasurerName,
      _treasurerPhone,
      _treasurerEmail,
    ]) {
      controller.dispose();
    }
    super.dispose();
  }

  String? _required(String? value) =>
      value == null || value.trim().isEmpty ? 'This field is required.' : null;

  String? _phone(String? value) {
    final requiredError = _required(value);
    if (requiredError != null) return requiredError;
    final number = normalizeUgandanMobileNumber(value!);
    return number != null && number.startsWith('+2567')
        ? null
        : 'Enter a Ugandan mobile number, such as 0772 123 456.';
  }

  String? _email(String? value) {
    final email = value?.trim() ?? '';
    return email.isEmpty ||
            RegExp(r'^[^@\s]+@[^@\s]+\.[^@\s]+$').hasMatch(email)
        ? null
        : 'Enter a valid email address.';
  }

  Future<void> _submit() async {
    if (!_formKey.currentState!.validate()) return;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      final repository = ref.read(memberRepositoryProvider);
      final name = _groupName.text.trim();
      final available = await repository.isGroupNameAvailable(name);
      if (!mounted || _groupName.text.trim() != name) return;
      if (!available) {
        setState(
          () => _error =
              'That organization name is too similar to an existing SACCO. Choose a distinctive name.',
        );
        return;
      }
      final registration = await repository.registerGroup(
        groupName: _groupName.text.trim(),
        address: _address.text.trim(),
        chairman: _official(_chairmanName, _chairmanPhone, _chairmanEmail),
        secretary: _official(_secretaryName, _secretaryPhone, _secretaryEmail),
        treasurer: _official(_treasurerName, _treasurerPhone, _treasurerEmail),
        viceChairPerson: _official(
          _viceChairName,
          _viceChairPhone,
          _viceChairEmail,
        ),
      );
      if (!mounted) return;
      await showDialog<void>(
        context: context,
        builder: (context) => AlertDialog(
          title: const Text('Registration submitted'),
          content: Text(
            '${registration.status == 'active' ? 'Your organization is active. All four officials should check their active telephone for an SMS temporary password. Registration SMS costs are covered by the proprietor account. Email is optional. Mobile money requires proprietor approval. ' : 'Your group is awaiting platform approval. '}'
            'Your organization code is ${registration.organizationCode}. '
            'Keep this code for signing in. Reference: ${registration.reference}',
          ),
          actions: [
            FilledButton(
              onPressed: () => Navigator.pop(context),
              child: const Text('Done'),
            ),
          ],
        ),
      );
      if (mounted) Navigator.pop(context);
    } catch (error) {
      if (mounted) setState(() => _error = error.toString());
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _checkName() async {
    final name = _groupName.text.trim();
    if (name.isEmpty) {
      setState(() => _nameFeedback = 'Enter an organization name first.');
      return;
    }
    setState(() => _checkingName = true);
    try {
      final available = await ref
          .read(memberRepositoryProvider)
          .isGroupNameAvailable(name);
      if (!mounted || _groupName.text.trim() != name) return;
      setState(
        () => _nameFeedback = available
            ? 'Name is available.'
            : 'Name is already in use or too similar. Choose a distinctive name.',
      );
    } catch (error) {
      if (mounted && _groupName.text.trim() == name) {
        setState(() => _nameFeedback = error.toString());
      }
    } finally {
      if (mounted) setState(() => _checkingName = false);
    }
  }

  Map<String, String> _official(
    TextEditingController name,
    TextEditingController phone,
    TextEditingController email,
  ) => {
    'fullName': name.text.trim(),
    'phone': normalizeUgandanMobileNumber(phone.text) ?? phone.text.trim(),
    'email': email.text.trim().toLowerCase(),
  };

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(title: const Text('Register an organization')),
      body: SafeArea(
        child: Form(
          key: _formKey,
          child: SingleChildScrollView(
            padding: const EdgeInsets.all(20),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                TextFormField(
                  controller: _groupName,
                  onChanged: (_) => setState(() => _nameFeedback = null),
                  decoration: const InputDecoration(
                    labelText: 'Group or organization name',
                    helperText: 'For a group, CBO, cooperative, or SACCO',
                  ),
                  validator: _required,
                ),
                if (_nameFeedback != null) Text(_nameFeedback!),
                TextButton(
                  onPressed: _busy || _checkingName ? null : _checkName,
                  child: Text(_checkingName ? 'Checking name…' : 'Check name'),
                ),
                const SizedBox(height: 12),
                TextFormField(
                  controller: _address,
                  decoration: const InputDecoration(labelText: 'Group address'),
                  maxLines: 2,
                  validator: _required,
                ),
                const SizedBox(height: 24),
                _OfficialFields(
                  title: 'Chairperson',
                  name: _chairmanName,
                  phone: _chairmanPhone,
                  email: _chairmanEmail,
                  nameValidator: _required,
                  phoneValidator: _phone,
                  emailValidator: _email,
                ),
                _OfficialFields(
                  title: 'Vice chairperson',
                  name: _viceChairName,
                  phone: _viceChairPhone,
                  email: _viceChairEmail,
                  nameValidator: _required,
                  phoneValidator: _phone,
                  emailValidator: _email,
                ),
                _OfficialFields(
                  title: 'Secretary',
                  name: _secretaryName,
                  phone: _secretaryPhone,
                  email: _secretaryEmail,
                  nameValidator: _required,
                  phoneValidator: _phone,
                  emailValidator: _email,
                ),
                _OfficialFields(
                  title: 'Treasurer',
                  name: _treasurerName,
                  phone: _treasurerPhone,
                  email: _treasurerEmail,
                  nameValidator: _required,
                  phoneValidator: _phone,
                  emailValidator: _email,
                ),
                if (_error != null) ...[
                  Text(
                    _error!,
                    style: TextStyle(
                      color: Theme.of(context).colorScheme.error,
                    ),
                  ),
                  const SizedBox(height: 12),
                ],
                FilledButton.icon(
                  onPressed: _busy ? null : _submit,
                  icon: _busy
                      ? const SizedBox(
                          width: 18,
                          height: 18,
                          child: CircularProgressIndicator(strokeWidth: 2),
                        )
                      : const Icon(Icons.group_add_outlined),
                  label: const Text('Submit registration'),
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }
}

class _OfficialFields extends StatelessWidget {
  const _OfficialFields({
    required this.title,
    required this.name,
    required this.phone,
    required this.email,
    required this.nameValidator,
    required this.phoneValidator,
    required this.emailValidator,
  });

  final String title;
  final TextEditingController name;
  final TextEditingController phone;
  final TextEditingController email;
  final String? Function(String?) nameValidator;
  final String? Function(String?) phoneValidator;
  final String? Function(String?) emailValidator;

  @override
  Widget build(BuildContext context) {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Text(title, style: Theme.of(context).textTheme.titleMedium),
        const SizedBox(height: 8),
        TextFormField(
          controller: name,
          decoration: const InputDecoration(labelText: 'Full name'),
          validator: nameValidator,
        ),
        const SizedBox(height: 12),
        TextFormField(
          controller: phone,
          keyboardType: TextInputType.phone,
          decoration: const InputDecoration(
            labelText: 'Active telephone',
            helperText: 'Required Ugandan mobile number for the SMS password',
          ),
          validator: phoneValidator,
        ),
        const SizedBox(height: 12),
        TextFormField(
          controller: email,
          keyboardType: TextInputType.emailAddress,
          autocorrect: false,
          decoration: const InputDecoration(
            labelText: 'Email address (optional)',
          ),
          validator: emailValidator,
        ),
        const SizedBox(height: 20),
      ],
    );
  }
}
