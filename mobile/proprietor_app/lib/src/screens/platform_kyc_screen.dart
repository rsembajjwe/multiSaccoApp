import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:intl/intl.dart';

import '../models.dart';
import '../providers.dart';
import '../widgets.dart';

class PlatformKycScreen extends ConsumerWidget {
  const PlatformKycScreen({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final saccos = ref.watch(platformKycSaccosProvider);
    return Scaffold(
      appBar: AppBar(title: const Text('SACCO & Member KYC')),
      body: RefreshIndicator(
        onRefresh: () async {
          ref.invalidate(platformKycSaccosProvider);
          await ref.read(platformKycSaccosProvider.future);
        },
        child: AsyncPane(
          value: saccos,
          onRetry: () => ref.invalidate(platformKycSaccosProvider),
          builder: (items) => ListView(
            padding: const EdgeInsets.fromLTRB(16, 16, 16, 32),
            children: [
              const Card(
                child: ListTile(
                  leading: Icon(Icons.fact_check_outlined),
                  title: Text('Platform KYC oversight'),
                  subtitle: Text(
                    'SACCOs require independently verified registration certificates and bylaws, four group leaders with contacts, and a confirmed bank account backed by bank-issued evidence. Members require a name, National ID or passport, and telephone or email.',
                  ),
                ),
              ),
              const SizedBox(height: 12),
              if (items.isEmpty)
                const Card(
                  child: ListTile(title: Text('No registered SACCOs found.')),
                )
              else
                ...items.map((item) => _SaccoKycCard(item: item)),
            ],
          ),
        ),
      ),
    );
  }
}

class _SaccoKycCard extends StatelessWidget {
  const _SaccoKycCard({required this.item});
  final SaccoKycSummary item;

  @override
  Widget build(BuildContext context) => Card(
    margin: const EdgeInsets.only(bottom: 12),
    child: InkWell(
      borderRadius: BorderRadius.circular(18),
      onTap: () => Navigator.push(
        context,
        MaterialPageRoute(builder: (_) => SaccoMemberKycScreen(sacco: item)),
      ),
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Row(
              children: [
                Expanded(
                  child: Text(
                    item.name,
                    style: const TextStyle(
                      fontSize: 17,
                      fontWeight: FontWeight.w900,
                    ),
                  ),
                ),
                StatusPill(item.kycStatus),
              ],
            ),
            const SizedBox(height: 4),
            Text(
              '${item.saccoCode} • ${item.registrationNo.isEmpty ? 'Registration missing' : item.registrationNo} • ${item.district}',
            ),
            const SizedBox(height: 12),
            _EvidenceLine(
              labelText: 'Registration certificate',
              complete: item.registrationCertificatePresent,
            ),
            _EvidenceLine(
              labelText: 'SACCO bylaws',
              complete: item.bylawsPresent,
            ),
            _EvidenceLine(
              labelText:
                  'Group leaders with contacts (${item.leadersWithContact}/${item.officialsRequired})',
              complete:
                  item.officialsAssigned == item.officialsRequired &&
                  item.leadersWithContact == item.officialsRequired,
            ),
            _EvidenceLine(
              labelText: 'Bank confirmation document',
              complete: item.bankConfirmationDocumentPresent,
            ),
            _EvidenceLine(
              labelText: 'Confirmed bank account in SACCO name',
              complete: item.bankAccountInGroupName,
            ),
            const SizedBox(height: 10),
            Wrap(
              spacing: 8,
              runSpacing: 8,
              children: [
                _Count('Members', item.totalMembers),
                _Count('Verified', item.verifiedMembers),
                _Count('Pending', item.pendingMembers),
                _Count(
                  'Officials',
                  item.officialsAssigned,
                  suffix: '/${item.officialsRequired}',
                ),
              ],
            ),
            if (item.missingGroupEvidence.isNotEmpty) ...[
              const SizedBox(height: 10),
              Text(
                'Missing: ${item.missingGroupEvidence.join(', ')}',
                style: TextStyle(
                  color: Theme.of(context).colorScheme.error,
                  fontWeight: FontWeight.w700,
                ),
              ),
            ],
          ],
        ),
      ),
    ),
  );
}

class _Count extends StatelessWidget {
  const _Count(this.labelText, this.value, {this.suffix = ''});
  final String labelText;
  final int value;
  final String suffix;

  @override
  Widget build(BuildContext context) => Chip(
    label: Text('$labelText: $value$suffix'),
    visualDensity: VisualDensity.compact,
  );
}

class _EvidenceLine extends StatelessWidget {
  const _EvidenceLine({required this.labelText, required this.complete});
  final String labelText;
  final bool complete;

  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsets.only(bottom: 6),
    child: Row(
      children: [
        Icon(
          complete ? Icons.check_circle : Icons.error_outline,
          size: 18,
          color: complete
              ? const Color(0xFF087F5B)
              : Theme.of(context).colorScheme.error,
        ),
        const SizedBox(width: 8),
        Expanded(
          child: Text(
            labelText,
            style: const TextStyle(fontWeight: FontWeight.w700),
          ),
        ),
      ],
    ),
  );
}

class SaccoMemberKycScreen extends ConsumerStatefulWidget {
  const SaccoMemberKycScreen({super.key, required this.sacco});
  final SaccoKycSummary sacco;

  @override
  ConsumerState<SaccoMemberKycScreen> createState() =>
      _SaccoMemberKycScreenState();
}

class _SaccoMemberKycScreenState extends ConsumerState<SaccoMemberKycScreen> {
  final _search = TextEditingController();
  String _query = '';
  int _page = 0;

  @override
  void dispose() {
    _search.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final key = (tenantId: widget.sacco.tenantId, search: _query, page: _page);
    final members = ref.watch(platformKycMembersProvider(key));
    final documents = ref.watch(
      tenantKycDocumentsProvider(widget.sacco.tenantId),
    );
    return Scaffold(
      appBar: AppBar(title: Text('${widget.sacco.saccoCode} member KYC')),
      body: Column(
        children: [
          AsyncPane(
            value: documents,
            onRetry: () => ref.invalidate(
              tenantKycDocumentsProvider(widget.sacco.tenantId),
            ),
            builder: (items) => SizedBox(
              height: items.isEmpty ? 88 : 178,
              child: items.isEmpty
                  ? const Padding(
                      padding: EdgeInsets.fromLTRB(16, 12, 16, 0),
                      child: Card(
                        child: ListTile(
                          title: Text('No organization evidence submitted.'),
                        ),
                      ),
                    )
                  : ListView.separated(
                      scrollDirection: Axis.horizontal,
                      padding: const EdgeInsets.fromLTRB(16, 12, 16, 0),
                      itemCount: items.length,
                      separatorBuilder: (_, _) => const SizedBox(width: 10),
                      itemBuilder: (context, index) {
                        final document = items[index];
                        return SizedBox(
                          width: 300,
                          child: Card(
                            child: Padding(
                              padding: const EdgeInsets.all(12),
                              child: Column(
                                crossAxisAlignment: CrossAxisAlignment.start,
                                children: [
                                  Text(
                                    document.originalName,
                                    maxLines: 1,
                                    overflow: TextOverflow.ellipsis,
                                    style: const TextStyle(
                                      fontWeight: FontWeight.w800,
                                    ),
                                  ),
                                  Text(
                                    document.documentType.replaceAll('_', ' '),
                                  ),
                                  const Spacer(),
                                  Row(
                                    children: [
                                      StatusPill(document.expired
                                          ? 'expired'
                                          : document.verificationStatus),
                                      const Spacer(),
                                      IconButton(
                                        tooltip: 'Preview',
                                        onPressed: () => _preview(document),
                                        icon: const Icon(
                                          Icons.visibility_outlined,
                                        ),
                                      ),
                                      if (document.verificationStatus ==
                                          'pending_review') ...[
                                        IconButton(
                                          tooltip: 'Reject',
                                          onPressed: () =>
                                              _review(document, 'rejected'),
                                          icon: const Icon(
                                            Icons.close,
                                            color: Colors.red,
                                          ),
                                        ),
                                        IconButton(
                                          tooltip: 'Verify',
                                          onPressed: () =>
                                              _review(document, 'verified'),
                                          icon: const Icon(
                                            Icons.check,
                                            color: Color(0xFF087F5B),
                                          ),
                                        ),
                                      ],
                                    ],
                                  ),
                                ],
                              ),
                            ),
                          ),
                        );
                      },
                    ),
            ),
          ),
          Padding(
            padding: const EdgeInsets.fromLTRB(16, 16, 16, 8),
            child: TextField(
              controller: _search,
              textInputAction: TextInputAction.search,
              decoration: InputDecoration(
                labelText: 'Search member or membership number',
                prefixIcon: const Icon(Icons.search),
                suffixIcon: IconButton(
                  tooltip: 'Search',
                  onPressed: _applySearch,
                  icon: const Icon(Icons.arrow_forward),
                ),
              ),
              onSubmitted: (_) => _applySearch(),
            ),
          ),
          Expanded(
            child: AsyncPane(
              value: members,
              onRetry: () => ref.invalidate(platformKycMembersProvider(key)),
              builder: (result) => ListView(
                padding: const EdgeInsets.fromLTRB(16, 8, 16, 24),
                children: [
                  Text(
                    '${result.total} member${result.total == 1 ? '' : 's'}',
                    style: Theme.of(context).textTheme.titleMedium,
                  ),
                  const SizedBox(height: 8),
                  if (result.items.isEmpty)
                    const Card(
                      child: ListTile(title: Text('No matching members.')),
                    )
                  else
                    ...result.items.map(_MemberKycCard.new),
                  if (result.totalPages > 1)
                    Row(
                      mainAxisAlignment: MainAxisAlignment.spaceBetween,
                      children: [
                        TextButton(
                          onPressed: result.page > 0
                              ? () => setState(() => _page--)
                              : null,
                          child: const Text('Previous'),
                        ),
                        Text('Page ${result.page + 1} of ${result.totalPages}'),
                        TextButton(
                          onPressed: result.page + 1 < result.totalPages
                              ? () => setState(() => _page++)
                              : null,
                          child: const Text('Next'),
                        ),
                      ],
                    ),
                ],
              ),
            ),
          ),
        ],
      ),
    );
  }

  void _applySearch() => setState(() {
    _query = _search.text.trim();
    _page = 0;
  });

  Future<void> _preview(TenantKycDocumentItem document) async {
    try {
      final content = await ref
          .read(platformRepositoryProvider)
          .tenantKycDocumentContent(
            tenantId: widget.sacco.tenantId,
            documentId: document.id,
          );
      if (!mounted) return;
      if (!content.contentType.startsWith('image/')) {
        ScaffoldMessenger.of(context).showSnackBar(
          const SnackBar(
            content: Text('PDF evidence is available through the web console.'),
          ),
        );
        return;
      }
      await showDialog<void>(
        context: context,
        builder: (context) => Dialog(
          child: InteractiveViewer(
            child: Image.memory(content.bytes, fit: BoxFit.contain),
          ),
        ),
      );
    } catch (error) {
      if (mounted) {
        ScaffoldMessenger.of(
          context,
        ).showSnackBar(SnackBar(content: Text('$error')));
      }
    }
  }

  Future<void> _review(TenantKycDocumentItem document, String status) async {
    String reason = '';
    if (status == 'rejected') {
      final controller = TextEditingController();
      final submitted = await showDialog<bool>(
        context: context,
        builder: (dialogContext) => AlertDialog(
          title: const Text('Reject organization evidence?'),
          content: TextField(
            controller: controller,
            maxLength: 500,
            maxLines: 3,
            decoration: const InputDecoration(labelText: 'Reason'),
          ),
          actions: [
            TextButton(
              onPressed: () => Navigator.pop(dialogContext, false),
              child: const Text('Cancel'),
            ),
            FilledButton(
              onPressed: () => Navigator.pop(dialogContext, true),
              child: const Text('Reject'),
            ),
          ],
        ),
      );
      reason = controller.text.trim();
      controller.dispose();
      if (submitted != true || reason.isEmpty) return;
    }
    try {
      await ref
          .read(platformRepositoryProvider)
          .reviewTenantKycDocument(
            tenantId: widget.sacco.tenantId,
            documentId: document.id,
            status: status,
            reason: reason,
          );
      ref.invalidate(tenantKycDocumentsProvider(widget.sacco.tenantId));
      ref.invalidate(platformKycSaccosProvider);
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(content: Text('Organization evidence $status.')),
        );
      }
    } catch (error) {
      if (mounted) {
        ScaffoldMessenger.of(
          context,
        ).showSnackBar(SnackBar(content: Text('$error')));
      }
    }
  }
}

class _MemberKycCard extends StatelessWidget {
  const _MemberKycCard(this.member);
  final PlatformMemberKycItem member;

  @override
  Widget build(BuildContext context) => Card(
    child: ListTile(
      leading: CircleAvatar(
        child: Text(member.fullName.isEmpty ? '?' : member.fullName[0]),
      ),
      title: Text(member.fullName),
      subtitle: Text(
        [
          member.membershipNo,
          label(member.memberType),
          'Name: ${member.namePresent ? 'Yes' : 'Missing'}',
          'ID/passport: ${member.identityDocumentPresent ? 'Yes' : 'Missing'}',
          'Contact: ${member.contactPresent
              ? member.phonePresent && member.emailPresent
                    ? 'Telephone & email'
                    : member.phonePresent
                    ? 'Telephone'
                    : 'Email'
              : 'Missing'}',
          if (member.missingEvidence.isNotEmpty)
            'Missing: ${member.missingEvidence.join(', ')}',
          if (member.reviewedAt != null)
            'Reviewed ${DateFormat.yMMMd().format(member.reviewedAt!.toLocal())}',
          if (member.reviewDueAt != null)
            'Review due ${DateFormat.yMMMd().format(member.reviewDueAt!.toLocal())}',
        ].join(' • '),
      ),
      trailing: StatusPill(
        member.missingEvidence.isEmpty ? member.kycStatus : 'incomplete',
      ),
      isThreeLine: true,
    ),
  );
}
