import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/format.dart';
import '../../core/widgets/skeleton.dart';
import '../../core/widgets/ui.dart';
import '../../domain/models.dart';
import '../../providers.dart';
import 'document_viewer_screen.dart';

/// A member's KYC context: next of kin, beneficiaries and documents.
class MemberKycScreen extends ConsumerWidget {
  const MemberKycScreen(
      {super.key, required this.memberId, required this.memberName});
  final String memberId;
  final String memberName;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    return Scaffold(
      appBar: AppBar(title: const Text('Details')),
      body: RefreshIndicator(
        onRefresh: () async {
          ref.invalidate(memberProvider(memberId));
          ref.invalidate(memberNextOfKinProvider(memberId));
          ref.invalidate(memberBeneficiariesProvider(memberId));
          ref.invalidate(memberDocumentsProvider(memberId));
        },
        child: ListView(
          padding: const EdgeInsets.all(16),
          children: [
            if (memberName.isNotEmpty) ...[
              Text(memberName,
                  style: Theme.of(context)
                      .textTheme
                      .titleMedium
                      ?.copyWith(fontWeight: FontWeight.w800)),
              const SizedBox(height: 16),
            ],
            _KycDecisionSection(memberId: memberId),
            const SizedBox(height: 16),
            _NextOfKinSection(memberId: memberId),
            const SizedBox(height: 16),
            _BeneficiariesSection(memberId: memberId),
            const SizedBox(height: 16),
            _DocumentsSection(memberId: memberId),
            const SizedBox(height: 24),
          ],
        ),
      ),
    );
  }
}

class _KycDecisionSection extends ConsumerWidget {
  const _KycDecisionSection({required this.memberId});
  final String memberId;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final canReview =
        ref.watch(sessionProvider).asData?.value.can('members:approve') ??
            false;
    return ref.watch(memberProvider(memberId)).when(
          loading: () => const SectionCard(
              title: 'KYC decision', child: LinearProgressIndicator()),
          error: (error, _) => SectionCard(
              title: 'KYC decision',
              child: Text('Could not load KYC status. $error')),
          data: (member) => SectionCard(
            title: 'KYC decision',
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Row(children: [
                  const Expanded(child: Text('Current status')),
                  StatusChip(member.kycStatus),
                ]),
                if (member.kycDecisionReason.isNotEmpty) ...[
                  const SizedBox(height: 8),
                  Text(member.kycDecisionReason),
                ],
                if (member.kycReviewDueAt.isNotEmpty) ...[
                  const SizedBox(height: 4),
                  Text('Review due ${Fmt.date(member.kycReviewDueAt)}',
                      style: TextStyle(
                          fontSize: 12,
                          color:
                              Theme.of(context).colorScheme.onSurfaceVariant)),
                ],
                if (canReview) ...[
                  const SizedBox(height: 12),
                  Row(children: [
                    Expanded(
                      child: FilledButton.icon(
                        onPressed: member.kycStatus == 'verified'
                            ? null
                            : () => _reviewMemberKyc(
                                context, ref, memberId, 'verified'),
                        icon: const Icon(Icons.verified_user_outlined),
                        label: const Text('Verify'),
                      ),
                    ),
                    const SizedBox(width: 8),
                    Expanded(
                      child: OutlinedButton.icon(
                        onPressed: () => _reviewMemberKyc(
                            context, ref, memberId, 'rejected'),
                        icon: const Icon(Icons.block_outlined),
                        label: const Text('Reject'),
                      ),
                    ),
                  ]),
                ],
              ],
            ),
          ),
        );
  }
}

class _AsyncSection<T> extends StatelessWidget {
  const _AsyncSection({
    required this.title,
    required this.async,
    required this.empty,
    required this.itemBuilder,
    this.trailing,
  });
  final String title;
  final AsyncValue<List<T>> async;
  final String empty;
  final Widget Function(T) itemBuilder;
  final Widget? trailing;

  @override
  Widget build(BuildContext context) {
    return SectionCard(
      title: title,
      trailing: trailing,
      child: async.when(
        loading: () => const Padding(
          padding: EdgeInsets.symmetric(vertical: 8),
          child: Shimmer(child: SkeletonBox(height: 44, radius: 12)),
        ),
        error: (e, _) => Text('Could not load. $e',
            style: TextStyle(color: Theme.of(context).colorScheme.error)),
        data: (items) => items.isEmpty
            ? Text(empty,
                style: TextStyle(
                    color: Theme.of(context).colorScheme.onSurfaceVariant))
            : Column(
                children: [
                  for (var i = 0; i < items.length; i++) ...[
                    if (i > 0) const Divider(height: 18),
                    itemBuilder(items[i]),
                  ],
                ],
              ),
      ),
    );
  }
}

class _NextOfKinSection extends ConsumerWidget {
  const _NextOfKinSection({required this.memberId});
  final String memberId;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final canManage = ref.watch(sessionProvider).asData?.value.canAny(
          const ['members:create', 'members:approve'],
        ) ??
        false;
    return _AsyncSection<NextOfKin>(
      title: 'Next of kin',
      async: ref.watch(memberNextOfKinProvider(memberId)),
      empty: 'No next of kin on record.',
      trailing: canManage
          ? IconButton(
              key: const Key('add-next-of-kin'),
              tooltip: 'Add next of kin',
              onPressed: () => _addNextOfKin(context, ref),
              icon: const Icon(Icons.person_add_alt_1_outlined),
            )
          : null,
      itemBuilder: (n) => _person(
        context,
        name: n.fullName,
        relationship: n.relationship,
        phone: n.phone,
        trailing: n.primaryContact ? const StatusChip('primary') : null,
        extra: n.address,
      ),
    );
  }

  Future<void> _addNextOfKin(BuildContext context, WidgetRef ref) async {
    final created = await showModalBottomSheet<bool>(
      context: context,
      isScrollControlled: true,
      showDragHandle: true,
      builder: (_) => _NextOfKinForm(memberId: memberId),
    );
    if (created == true) {
      ref.invalidate(memberNextOfKinProvider(memberId));
      if (context.mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          const SnackBar(content: Text('Next of kin added.')),
        );
      }
    }
  }
}

class _BeneficiariesSection extends ConsumerWidget {
  const _BeneficiariesSection({required this.memberId});
  final String memberId;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final async = ref.watch(memberBeneficiariesProvider(memberId));
    final allocated = async.asData?.value.fold<num>(
          0,
          (total, beneficiary) => total + beneficiary.allocationPercent,
        ) ??
        0;
    final remaining = (100 - allocated).clamp(0, 100);
    final canManage = ref.watch(sessionProvider).asData?.value.canAny(
          const ['members:create', 'members:approve'],
        ) ??
        false;
    return _AsyncSection<Beneficiary>(
      title: 'Beneficiaries (${_percent(allocated)}% allocated)',
      async: async,
      empty: 'No beneficiaries on record.',
      trailing: canManage
          ? IconButton(
              key: const Key('add-beneficiary'),
              tooltip: remaining > 0
                  ? 'Add beneficiary'
                  : 'All beneficiary allocation is assigned',
              onPressed: remaining > 0
                  ? () => _addBeneficiary(context, ref, remaining)
                  : null,
              icon: const Icon(Icons.group_add_outlined),
            )
          : null,
      itemBuilder: (b) => _person(
        context,
        name: b.fullName,
        relationship: b.relationship,
        phone: b.phone,
        trailing: b.allocationPercent > 0
            ? Text('${b.allocationPercent.toStringAsFixed(0)}%',
                style: const TextStyle(fontWeight: FontWeight.w800))
            : null,
      ),
    );
  }

  Future<void> _addBeneficiary(
    BuildContext context,
    WidgetRef ref,
    num remaining,
  ) async {
    final created = await showModalBottomSheet<bool>(
      context: context,
      isScrollControlled: true,
      showDragHandle: true,
      builder: (_) => _BeneficiaryForm(
        memberId: memberId,
        remainingAllocation: remaining,
      ),
    );
    if (created == true) {
      ref.invalidate(memberBeneficiariesProvider(memberId));
      if (context.mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          const SnackBar(content: Text('Beneficiary added.')),
        );
      }
    }
  }
}

String _percent(num value) => value.toStringAsFixed(
      value == value.roundToDouble() ? 0 : 2,
    );

class _NextOfKinForm extends ConsumerStatefulWidget {
  const _NextOfKinForm({required this.memberId});

  final String memberId;

  @override
  ConsumerState<_NextOfKinForm> createState() => _NextOfKinFormState();
}

class _NextOfKinFormState extends ConsumerState<_NextOfKinForm> {
  final _formKey = GlobalKey<FormState>();
  final _fullName = TextEditingController();
  final _relationship = TextEditingController();
  final _phone = TextEditingController();
  final _address = TextEditingController();
  bool _primaryContact = false;
  bool _busy = false;
  String? _error;

  @override
  void dispose() {
    _fullName.dispose();
    _relationship.dispose();
    _phone.dispose();
    _address.dispose();
    super.dispose();
  }

  Future<void> _submit() async {
    if (!_formKey.currentState!.validate()) return;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      await ref.read(adminRepositoryProvider).createNextOfKin(
            memberId: widget.memberId,
            fullName: _fullName.text,
            relationship: _relationship.text,
            phone: _phone.text,
            address: _address.text,
            primaryContact: _primaryContact,
          );
      if (mounted) Navigator.pop(context, true);
    } catch (error) {
      if (mounted) {
        setState(() {
          _busy = false;
          _error = '$error';
        });
      }
    }
  }

  @override
  Widget build(BuildContext context) => SafeArea(
        child: AnimatedPadding(
          duration: const Duration(milliseconds: 150),
          padding: EdgeInsets.fromLTRB(
            20,
            0,
            20,
            20 + MediaQuery.viewInsetsOf(context).bottom,
          ),
          child: SingleChildScrollView(
            child: Form(
              key: _formKey,
              autovalidateMode: AutovalidateMode.onUserInteraction,
              child: Column(
                mainAxisSize: MainAxisSize.min,
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  Text(
                    'Add next of kin',
                    style: Theme.of(context).textTheme.titleLarge,
                  ),
                  const SizedBox(height: 16),
                  TextFormField(
                    key: const Key('next-of-kin-name'),
                    controller: _fullName,
                    textCapitalization: TextCapitalization.words,
                    decoration: const InputDecoration(labelText: 'Full name'),
                    validator: _requiredValue,
                  ),
                  const SizedBox(height: 12),
                  TextFormField(
                    key: const Key('next-of-kin-relationship'),
                    controller: _relationship,
                    textCapitalization: TextCapitalization.words,
                    decoration:
                        const InputDecoration(labelText: 'Relationship'),
                    validator: _requiredValue,
                  ),
                  const SizedBox(height: 12),
                  TextFormField(
                    key: const Key('next-of-kin-phone'),
                    controller: _phone,
                    keyboardType: TextInputType.phone,
                    decoration: const InputDecoration(
                      labelText: 'Telephone number',
                      hintText: '+256...',
                    ),
                    validator: (value) => _phoneValidation(value, false),
                  ),
                  const SizedBox(height: 12),
                  TextFormField(
                    key: const Key('next-of-kin-address'),
                    controller: _address,
                    textCapitalization: TextCapitalization.words,
                    decoration:
                        const InputDecoration(labelText: 'Address (optional)'),
                  ),
                  SwitchListTile(
                    contentPadding: EdgeInsets.zero,
                    value: _primaryContact,
                    onChanged: _busy
                        ? null
                        : (value) => setState(() => _primaryContact = value),
                    title: const Text('Primary emergency contact'),
                  ),
                  if (_error != null) ...[
                    const SizedBox(height: 8),
                    Text(
                      _error!,
                      style: TextStyle(
                        color: Theme.of(context).colorScheme.error,
                      ),
                    ),
                  ],
                  const SizedBox(height: 16),
                  FilledButton.icon(
                    key: const Key('save-next-of-kin'),
                    onPressed: _busy ? null : _submit,
                    icon: _busy
                        ? const SizedBox.square(
                            dimension: 18,
                            child: CircularProgressIndicator(strokeWidth: 2),
                          )
                        : const Icon(Icons.save_outlined),
                    label: const Text('Save next of kin'),
                  ),
                ],
              ),
            ),
          ),
        ),
      );
}

class _BeneficiaryForm extends ConsumerStatefulWidget {
  const _BeneficiaryForm({
    required this.memberId,
    required this.remainingAllocation,
  });

  final String memberId;
  final num remainingAllocation;

  @override
  ConsumerState<_BeneficiaryForm> createState() => _BeneficiaryFormState();
}

class _BeneficiaryFormState extends ConsumerState<_BeneficiaryForm> {
  final _formKey = GlobalKey<FormState>();
  final _fullName = TextEditingController();
  final _relationship = TextEditingController();
  final _phone = TextEditingController();
  final _allocation = TextEditingController();
  bool _busy = false;
  String? _error;

  @override
  void dispose() {
    _fullName.dispose();
    _relationship.dispose();
    _phone.dispose();
    _allocation.dispose();
    super.dispose();
  }

  Future<void> _submit() async {
    if (!_formKey.currentState!.validate()) return;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      await ref.read(adminRepositoryProvider).createBeneficiary(
            memberId: widget.memberId,
            fullName: _fullName.text,
            relationship: _relationship.text,
            phone: _phone.text,
            allocationPercent: num.parse(_allocation.text.trim()),
          );
      if (mounted) Navigator.pop(context, true);
    } catch (error) {
      if (mounted) {
        setState(() {
          _busy = false;
          _error = '$error';
        });
      }
    }
  }

  @override
  Widget build(BuildContext context) => SafeArea(
        child: AnimatedPadding(
          duration: const Duration(milliseconds: 150),
          padding: EdgeInsets.fromLTRB(
            20,
            0,
            20,
            20 + MediaQuery.viewInsetsOf(context).bottom,
          ),
          child: SingleChildScrollView(
            child: Form(
              key: _formKey,
              autovalidateMode: AutovalidateMode.onUserInteraction,
              child: Column(
                mainAxisSize: MainAxisSize.min,
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  Text(
                    'Add beneficiary',
                    style: Theme.of(context).textTheme.titleLarge,
                  ),
                  const SizedBox(height: 4),
                  Text(
                    '${_percent(widget.remainingAllocation)}% remains available.',
                    style: TextStyle(
                      color: Theme.of(context).colorScheme.onSurfaceVariant,
                    ),
                  ),
                  const SizedBox(height: 16),
                  TextFormField(
                    key: const Key('beneficiary-name'),
                    controller: _fullName,
                    textCapitalization: TextCapitalization.words,
                    decoration: const InputDecoration(labelText: 'Full name'),
                    validator: _requiredValue,
                  ),
                  const SizedBox(height: 12),
                  TextFormField(
                    key: const Key('beneficiary-relationship'),
                    controller: _relationship,
                    textCapitalization: TextCapitalization.words,
                    decoration:
                        const InputDecoration(labelText: 'Relationship'),
                    validator: _requiredValue,
                  ),
                  const SizedBox(height: 12),
                  TextFormField(
                    key: const Key('beneficiary-phone'),
                    controller: _phone,
                    keyboardType: TextInputType.phone,
                    decoration: const InputDecoration(
                      labelText: 'Telephone number (optional)',
                      hintText: '+256...',
                    ),
                    validator: (value) => _phoneValidation(value, true),
                  ),
                  const SizedBox(height: 12),
                  TextFormField(
                    key: const Key('beneficiary-allocation'),
                    controller: _allocation,
                    keyboardType: const TextInputType.numberWithOptions(
                      decimal: true,
                    ),
                    decoration: const InputDecoration(
                      labelText: 'Allocation percentage',
                      suffixText: '%',
                    ),
                    validator: (value) {
                      final allocation = num.tryParse(value?.trim() ?? '');
                      if (allocation == null || allocation <= 0) {
                        return 'Enter an allocation greater than 0%.';
                      }
                      if (allocation > widget.remainingAllocation) {
                        return 'Only ${_percent(widget.remainingAllocation)}% remains.';
                      }
                      return null;
                    },
                  ),
                  if (_error != null) ...[
                    const SizedBox(height: 8),
                    Text(
                      _error!,
                      style: TextStyle(
                        color: Theme.of(context).colorScheme.error,
                      ),
                    ),
                  ],
                  const SizedBox(height: 20),
                  FilledButton.icon(
                    key: const Key('save-beneficiary'),
                    onPressed: _busy ? null : _submit,
                    icon: _busy
                        ? const SizedBox.square(
                            dimension: 18,
                            child: CircularProgressIndicator(strokeWidth: 2),
                          )
                        : const Icon(Icons.save_outlined),
                    label: const Text('Save beneficiary'),
                  ),
                ],
              ),
            ),
          ),
        ),
      );
}

String? _requiredValue(String? value) =>
    value == null || value.trim().isEmpty ? 'This field is required.' : null;

String? _phoneValidation(String? value, bool optional) {
  final phone = value?.trim() ?? '';
  if (phone.isEmpty) return optional ? null : 'Telephone number is required.';
  if (!RegExp(r'^\+[1-9]\d{7,14}$').hasMatch(phone)) {
    return 'Use an international number such as +256700000000.';
  }
  return null;
}

class _DocumentsSection extends ConsumerWidget {
  const _DocumentsSection({required this.memberId});
  final String memberId;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final canReview =
        ref.watch(sessionProvider).asData?.value.can('members:approve') ??
            false;
    return _AsyncSection<MemberDocument>(
      title: 'Documents',
      async: ref.watch(memberDocumentsProvider(memberId)),
      empty: 'No documents uploaded.',
      itemBuilder: (d) => InkWell(
        borderRadius: BorderRadius.circular(8),
        onTap: () => Navigator.of(context).push(MaterialPageRoute(
            builder: (_) => DocumentViewerScreen(
                memberId: memberId, documentId: d.id, title: d.documentType))),
        child: Padding(
          padding: const EdgeInsets.symmetric(vertical: 4),
          child: Row(
            children: [
              Icon(
                  d.isPdf
                      ? Icons.picture_as_pdf_outlined
                      : Icons.image_outlined,
                  size: 20,
                  color: Theme.of(context).colorScheme.onSurfaceVariant),
              const SizedBox(width: 10),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(Fmt.label(d.documentType),
                        style: const TextStyle(fontWeight: FontWeight.w600)),
                    Text('Uploaded ${Fmt.date(d.createdAt)}',
                        style: TextStyle(
                            fontSize: 11,
                            color: Theme.of(context)
                                .colorScheme
                                .onSurfaceVariant)),
                    if (d.verificationStatus == 'verified' &&
                        d.verificationMethod.isNotEmpty)
                      Text(
                        '${Fmt.label(d.verificationMethod)} · ${Fmt.label(d.presenceMethod)}',
                        style: TextStyle(
                            fontSize: 11,
                            color:
                                Theme.of(context).colorScheme.onSurfaceVariant),
                      ),
                  ],
                ),
              ),
              StatusChip(d.verificationStatus.isEmpty
                  ? d.retentionStatus
                  : d.verificationStatus),
              if (canReview && d.verificationStatus == 'pending_verification')
                PopupMenuButton<String>(
                  tooltip: 'Review evidence',
                  onSelected: (decision) =>
                      _reviewDocument(context, ref, memberId, d.id, decision),
                  itemBuilder: (_) => const [
                    PopupMenuItem(
                        value: 'verified', child: Text('Verify evidence')),
                    PopupMenuItem(
                        value: 'rejected', child: Text('Reject evidence')),
                  ],
                )
              else ...[
                const SizedBox(width: 4),
                Icon(Icons.chevron_right,
                    size: 18,
                    color: Theme.of(context).colorScheme.onSurfaceVariant),
              ],
            ],
          ),
        ),
      ),
    );
  }
}

Future<void> _reviewMemberKyc(BuildContext context, WidgetRef ref,
    String memberId, String decision) async {
  _FinalKycReviewDecision? review;
  String? reason;
  if (decision == 'verified') {
    review = await _finalKycReviewDialog(context);
    if (!context.mounted) return;
    reason = review?.reason;
  } else {
    reason = await _reviewReason(context, decision, subject: 'member KYC');
    if (!context.mounted) return;
  }
  if (reason == null) return;
  try {
    await ref.read(adminRepositoryProvider).reviewMemberKyc(memberId, decision,
        reason:
            reason.isEmpty ? 'Required identity evidence reviewed.' : reason,
        independentReviewConfirmed:
            decision == 'verified' && review!.independentReviewConfirmed,
        verificationMethod: decision == 'verified' ? 'manual' : '',
        presenceMethod: review?.presenceMethod ?? '',
        consentConfirmed: review?.consentConfirmed ?? false,
        originalDocumentSeen: review?.originalDocumentSeen ?? false,
        identityDetailsMatch: review?.identityDetailsMatch ?? false,
        photoMatch: review?.photoMatch ?? false);
    ref.invalidate(memberProvider(memberId));
    ref.invalidate(membersProvider);
    if (context.mounted) {
      final message = decision == 'verified'
          ? 'Member KYC verified and membership activated.'
          : 'Member KYC marked ${Fmt.label(decision)}.';
      ScaffoldMessenger.of(context)
          .showSnackBar(SnackBar(content: Text(message)));
    }
  } catch (error) {
    if (context.mounted) {
      ScaffoldMessenger.of(context)
          .showSnackBar(SnackBar(content: Text('KYC review failed: $error')));
    }
  }
}

Future<void> _reviewDocument(BuildContext context, WidgetRef ref,
    String memberId, String documentId, String decision) async {
  _ManualVerificationDecision? manualReview;
  String? reason;
  if (decision == 'verified') {
    manualReview = await _manualVerificationDialog(context);
    if (!context.mounted) return;
    reason = manualReview?.reason;
  } else {
    reason = await _reviewReason(context, decision, subject: 'document');
    if (!context.mounted) return;
  }
  if (reason == null) return;
  try {
    await ref.read(adminRepositoryProvider).reviewMemberDocument(
        memberId, documentId, decision,
        reason: reason.isEmpty ? 'Identity evidence reviewed.' : reason,
        verificationMethod: decision == 'verified' ? 'manual' : '',
        presenceMethod: manualReview?.presenceMethod ?? '',
        consentConfirmed: manualReview?.consentConfirmed ?? false,
        originalDocumentSeen: manualReview?.originalDocumentSeen ?? false,
        identityDetailsMatch: manualReview?.identityDetailsMatch ?? false,
        photoMatch: manualReview?.photoMatch ?? false);
    ref.invalidate(memberDocumentsProvider(memberId));
    ref.invalidate(memberProvider(memberId));
    if (context.mounted) {
      ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(content: Text('Evidence marked ${Fmt.label(decision)}.')));
    }
  } catch (error) {
    if (context.mounted) {
      ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(content: Text('Evidence review failed: $error')));
    }
  }
}

class _ManualVerificationDecision {
  const _ManualVerificationDecision({
    required this.reason,
    required this.presenceMethod,
    required this.consentConfirmed,
    required this.originalDocumentSeen,
    required this.identityDetailsMatch,
    required this.photoMatch,
  });

  final String reason;
  final String presenceMethod;
  final bool consentConfirmed;
  final bool originalDocumentSeen;
  final bool identityDetailsMatch;
  final bool photoMatch;
}

class _FinalKycReviewDecision {
  const _FinalKycReviewDecision({
    required this.reason,
    required this.independentReviewConfirmed,
    required this.presenceMethod,
    required this.consentConfirmed,
    required this.originalDocumentSeen,
    required this.identityDetailsMatch,
    required this.photoMatch,
  });

  final String reason;
  final bool independentReviewConfirmed;
  final String presenceMethod;
  final bool consentConfirmed;
  final bool originalDocumentSeen;
  final bool identityDetailsMatch;
  final bool photoMatch;
}

Future<_ManualVerificationDecision?> _manualVerificationDialog(
    BuildContext context) async {
  final reasonController = TextEditingController();
  var presenceMethod = 'in_person';
  var consentConfirmed = false;
  var originalDocumentSeen = false;
  var identityDetailsMatch = false;
  var photoMatch = false;
  final result = await showDialog<_ManualVerificationDecision>(
    context: context,
    builder: (dialogContext) => StatefulBuilder(
      builder: (context, setState) {
        final complete = consentConfirmed &&
            originalDocumentSeen &&
            identityDetailsMatch &&
            photoMatch;
        return AlertDialog(
          title: const Text('Manual identity verification'),
          content: SingleChildScrollView(
            child: Column(
              mainAxisSize: MainAxisSize.min,
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                const Text(
                    'Complete every check using the original document. Do not capture a PIN, fingerprint or other biometric.'),
                const SizedBox(height: 16),
                DropdownButtonFormField<String>(
                  initialValue: presenceMethod,
                  decoration:
                      const InputDecoration(labelText: 'Member presence'),
                  items: const [
                    DropdownMenuItem(
                        value: 'in_person', child: Text('In person')),
                    DropdownMenuItem(
                        value: 'video', child: Text('Live video call')),
                  ],
                  onChanged: (value) =>
                      setState(() => presenceMethod = value ?? 'in_person'),
                ),
                CheckboxListTile(
                  contentPadding: EdgeInsets.zero,
                  value: consentConfirmed,
                  onChanged: (value) =>
                      setState(() => consentConfirmed = value ?? false),
                  title: const Text('Member consent confirmed'),
                ),
                CheckboxListTile(
                  contentPadding: EdgeInsets.zero,
                  value: originalDocumentSeen,
                  onChanged: (value) =>
                      setState(() => originalDocumentSeen = value ?? false),
                  title: const Text('Original document inspected'),
                ),
                CheckboxListTile(
                  contentPadding: EdgeInsets.zero,
                  value: identityDetailsMatch,
                  onChanged: (value) =>
                      setState(() => identityDetailsMatch = value ?? false),
                  title: const Text('Name and identity details match'),
                ),
                CheckboxListTile(
                  contentPadding: EdgeInsets.zero,
                  value: photoMatch,
                  onChanged: (value) =>
                      setState(() => photoMatch = value ?? false),
                  title: const Text('Document photo matches the member'),
                ),
                TextField(
                  controller: reasonController,
                  maxLines: 2,
                  decoration: const InputDecoration(labelText: 'Review note'),
                ),
              ],
            ),
          ),
          actions: [
            TextButton(
                onPressed: () => Navigator.pop(dialogContext),
                child: const Text('Cancel')),
            FilledButton(
              onPressed: complete
                  ? () => Navigator.pop(
                        dialogContext,
                        _ManualVerificationDecision(
                          reason: reasonController.text.trim(),
                          presenceMethod: presenceMethod,
                          consentConfirmed: consentConfirmed,
                          originalDocumentSeen: originalDocumentSeen,
                          identityDetailsMatch: identityDetailsMatch,
                          photoMatch: photoMatch,
                        ),
                      )
                  : null,
              child: const Text('Verify evidence'),
            ),
          ],
        );
      },
    ),
  );
  reasonController.dispose();
  return result;
}

Future<_FinalKycReviewDecision?> _finalKycReviewDialog(
    BuildContext context) async {
  final reasonController = TextEditingController();
  var confirmed = false;
  var presenceMethod = 'in_person';
  var consentConfirmed = false;
  var originalDocumentSeen = false;
  var identityDetailsMatch = false;
  var photoMatch = false;
  final result = await showDialog<_FinalKycReviewDecision>(
    context: context,
    builder: (dialogContext) => StatefulBuilder(
      builder: (context, setState) {
        final complete = confirmed &&
            consentConfirmed &&
            originalDocumentSeen &&
            identityDetailsMatch &&
            photoMatch;
        return AlertDialog(
          title: const Text('Approve member KYC'),
          content: SingleChildScrollView(
            child: Column(
              mainAxisSize: MainAxisSize.min,
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                const Text(
                    'Document upload is optional. Inspect the original identity document and complete every check. Do not retain a copy unless needed.'),
                const SizedBox(height: 16),
                DropdownButtonFormField<String>(
                  initialValue: presenceMethod,
                  decoration:
                      const InputDecoration(labelText: 'Member presence'),
                  items: const [
                    DropdownMenuItem(
                        value: 'in_person', child: Text('In person')),
                    DropdownMenuItem(
                        value: 'video', child: Text('Live video call')),
                  ],
                  onChanged: (value) =>
                      setState(() => presenceMethod = value ?? 'in_person'),
                ),
                CheckboxListTile(
                  contentPadding: EdgeInsets.zero,
                  value: consentConfirmed,
                  onChanged: (value) =>
                      setState(() => consentConfirmed = value ?? false),
                  title: const Text('Member consent confirmed'),
                ),
                CheckboxListTile(
                  contentPadding: EdgeInsets.zero,
                  value: originalDocumentSeen,
                  onChanged: (value) =>
                      setState(() => originalDocumentSeen = value ?? false),
                  title: const Text('Original identity document inspected'),
                ),
                CheckboxListTile(
                  contentPadding: EdgeInsets.zero,
                  value: identityDetailsMatch,
                  onChanged: (value) =>
                      setState(() => identityDetailsMatch = value ?? false),
                  title: const Text('Name and identity details match'),
                ),
                CheckboxListTile(
                  contentPadding: EdgeInsets.zero,
                  value: photoMatch,
                  onChanged: (value) =>
                      setState(() => photoMatch = value ?? false),
                  title: const Text('Document photo matches the member'),
                ),
                CheckboxListTile(
                  contentPadding: EdgeInsets.zero,
                  value: confirmed,
                  onChanged: (value) =>
                      setState(() => confirmed = value ?? false),
                  title: const Text('Independent final review completed'),
                ),
                TextField(
                  controller: reasonController,
                  maxLines: 2,
                  decoration: const InputDecoration(labelText: 'Decision note'),
                ),
              ],
            ),
          ),
          actions: [
            TextButton(
                onPressed: () => Navigator.pop(dialogContext),
                child: const Text('Cancel')),
            FilledButton(
              onPressed: complete
                  ? () => Navigator.pop(
                        dialogContext,
                        _FinalKycReviewDecision(
                          reason: reasonController.text.trim(),
                          independentReviewConfirmed: confirmed,
                          presenceMethod: presenceMethod,
                          consentConfirmed: consentConfirmed,
                          originalDocumentSeen: originalDocumentSeen,
                          identityDetailsMatch: identityDetailsMatch,
                          photoMatch: photoMatch,
                        ),
                      )
                  : null,
              child: const Text('Approve KYC'),
            ),
          ],
        );
      },
    ),
  );
  reasonController.dispose();
  return result;
}

Future<String?> _reviewReason(BuildContext context, String decision,
    {required String subject}) async {
  final controller = TextEditingController();
  final reasonRequired = decision == 'rejected' || decision == 'expired';
  final result = await showDialog<String>(
    context: context,
    builder: (dialogContext) => AlertDialog(
      title: Text('${Fmt.label(decision)} $subject'),
      content: TextField(
        controller: controller,
        autofocus: true,
        maxLines: 3,
        decoration: InputDecoration(
            labelText: reasonRequired ? 'Reason (required)' : 'Review note'),
      ),
      actions: [
        TextButton(
            onPressed: () => Navigator.pop(dialogContext),
            child: const Text('Cancel')),
        FilledButton(
          onPressed: () {
            if (reasonRequired && controller.text.trim().isEmpty) return;
            Navigator.pop(dialogContext, controller.text.trim());
          },
          child: const Text('Confirm'),
        ),
      ],
    ),
  );
  controller.dispose();
  return result;
}

Widget _person(
  BuildContext context, {
  required String name,
  required String relationship,
  required String phone,
  Widget? trailing,
  String extra = '',
}) {
  final scheme = Theme.of(context).colorScheme;
  return Row(
    crossAxisAlignment: CrossAxisAlignment.start,
    children: [
      Expanded(
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text(name.isEmpty ? '—' : name,
                style: const TextStyle(fontWeight: FontWeight.w600)),
            const SizedBox(height: 2),
            Text(
                [Fmt.label(relationship), phone]
                    .where((s) => s.isNotEmpty && s != '—')
                    .join(' · '),
                style: TextStyle(fontSize: 12, color: scheme.onSurfaceVariant)),
            if (extra.isNotEmpty)
              Text(extra,
                  style:
                      TextStyle(fontSize: 12, color: scheme.onSurfaceVariant)),
          ],
        ),
      ),
      if (trailing != null) ...[const SizedBox(width: 8), trailing],
    ],
  );
}
