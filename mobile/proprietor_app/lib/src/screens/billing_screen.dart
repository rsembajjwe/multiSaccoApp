import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../models.dart';
import '../providers.dart';
import '../widgets.dart';
import 'billing_administration_screen.dart';

class BillingScreen extends ConsumerWidget {
  const BillingScreen({super.key, required this.session});
  final PlatformSession session;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final subscriptions = ref.watch(subscriptionsProvider);
    final packages =
        ref.watch(packagesProvider).asData?.value ??
        const <SubscriptionPackage>[];
    final catalog =
        ref.watch(billingCatalogProvider).asData?.value ??
        const <BillingRate>[];
    final smsRates = catalog.where((item) => item.code == 'sms_rate');
    final smsRate = smsRates.isEmpty ? null : smsRates.first;
    return Scaffold(
      appBar: AppBar(
        title: const Text('Staff app billing'),
        actions: [
          if (session.can('subscriptions:view'))
            IconButton(
              tooltip: 'Billing administration',
              onPressed: () => Navigator.push(
                context,
                MaterialPageRoute(
                  builder: (_) => BillingAdministrationScreen(session: session),
                ),
              ),
              icon: const Icon(Icons.settings_outlined),
            ),
          IconButton(
            onPressed: () => ref.invalidate(subscriptionsProvider),
            icon: const Icon(Icons.refresh),
          ),
        ],
      ),
      body: AsyncPane(
        value: subscriptions,
        onRetry: () => ref.invalidate(subscriptionsProvider),
        builder: (items) {
          final collected = items.fold<num>(0, (sum, item) => sum + item.paid);
          final outstanding = items.fold<num>(
            0,
            (sum, item) => sum + item.balance,
          );
          return RefreshIndicator(
            onRefresh: () async => ref.invalidate(subscriptionsProvider),
            child: ListView(
              padding: const EdgeInsets.all(16),
              children: [
                _SmsRevenueCard(
                  rate: smsRate,
                  canManage: session.can('subscriptions:manage'),
                  onSetRate: () => _setSmsRate(context, ref, smsRate),
                  onRecordSaccoCash: () =>
                      _recordSmsCashPayment(context, ref, items, smsRate),
                  onRecordMemberCash: () =>
                      _recordMemberSmsCashPayment(context, ref, items, smsRate),
                ),
                if (session.can('subscriptions:manage')) ...[
                  const SizedBox(height: 14),
                  Card(
                    child: Padding(
                      padding: const EdgeInsets.all(16),
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          const Row(
                            children: [
                              Icon(Icons.card_giftcard_outlined),
                              SizedBox(width: 10),
                              Expanded(
                                child: Text(
                                  'Complimentary member access',
                                  style: TextStyle(fontWeight: FontWeight.w800),
                                ),
                              ),
                            ],
                          ),
                          const SizedBox(height: 8),
                          const Text(
                            'Grant temporary access without recording a subscription payment.',
                          ),
                          const SizedBox(height: 12),
                          Wrap(
                            spacing: 8,
                            runSpacing: 8,
                            children: [
                              FilledButton.tonalIcon(
                                onPressed: () => _grantMemberAccess(
                                  context,
                                  ref,
                                  items,
                                  presetDays: 30,
                                ),
                                icon: const Icon(Icons.card_giftcard_outlined),
                                label: const Text('Free month'),
                              ),
                              OutlinedButton.icon(
                                onPressed: () =>
                                    _grantMemberAccess(context, ref, items),
                                icon: const Icon(Icons.more_time),
                                label: const Text('Custom extension'),
                              ),
                            ],
                          ),
                        ],
                      ),
                    ),
                  ),
                ],
                const SizedBox(height: 14),
                Row(
                  children: [
                    Expanded(
                      child: MetricCard(
                        label: 'Collected',
                        value: money(collected),
                        icon: Icons.savings_outlined,
                        tone: const Color(0xFF087F5B),
                      ),
                    ),
                    const SizedBox(width: 10),
                    Expanded(
                      child: MetricCard(
                        label: 'Outstanding',
                        value: money(outstanding),
                        icon: Icons.pending_actions,
                        tone: const Color(0xFFC92A2A),
                      ),
                    ),
                  ],
                ),
                const SizedBox(height: 14),
                Text(
                  '${items.length} SACCO staff-app subscription account(s)',
                  style: Theme.of(context).textTheme.titleMedium?.copyWith(
                    fontWeight: FontWeight.w800,
                  ),
                ),
                const SizedBox(height: 8),
                if (items.isEmpty)
                  const Card(
                    child: Padding(
                      padding: EdgeInsets.all(24),
                      child: Text('No subscription accounts found.'),
                    ),
                  ),
                ...items.map(
                  (item) => _SubscriptionCard(
                    subscription: item,
                    canManage: session.can('subscriptions:manage'),
                    onFreeMonth: () =>
                        _grantSaccoAccess(context, ref, item, presetDays: 30),
                    onExtendAccess: () => _grantSaccoAccess(context, ref, item),
                    onUpgrade: () =>
                        _upgradePackage(context, ref, item, packages),
                    canUpgrade: _upgradeOptions(item, packages).isNotEmpty,
                  ),
                ),
              ],
            ),
          );
        },
      ),
    );
  }

  Future<void> _setSmsRate(
    BuildContext context,
    WidgetRef ref,
    BillingRate? current,
  ) async {
    final controller = TextEditingController(
      text: current == null ? '' : '${current.unitPrice}',
    );
    final submit = await showDialog<bool>(
      context: context,
      builder: (dialogContext) => AlertDialog(
        title: const Text('Set SMS selling rate'),
        content: TextField(
          controller: controller,
          keyboardType: TextInputType.number,
          decoration: const InputDecoration(
            labelText: 'Price per SMS (UGX)',
            helperText: 'Used for cash and mobile-money purchases.',
          ),
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(dialogContext, false),
            child: const Text('Cancel'),
          ),
          FilledButton(
            onPressed: () => Navigator.pop(dialogContext, true),
            child: const Text('Save rate'),
          ),
        ],
      ),
    );
    final rate = num.tryParse(controller.text.trim());
    controller.dispose();
    if (submit != true || rate == null || rate <= 0) return;
    try {
      await ref
          .read(platformRepositoryProvider)
          .updateBillingRate(code: 'sms_rate', unitPrice: rate, active: true);
      ref.invalidate(billingCatalogProvider);
      if (context.mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          const SnackBar(content: Text('SMS selling rate updated.')),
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

  Future<void> _recordSmsCashPayment(
    BuildContext context,
    WidgetRef ref,
    List<PlatformSubscription> subscriptions,
    BillingRate? smsRate,
  ) async {
    if (subscriptions.isEmpty || smsRate == null || smsRate.unitPrice <= 0) {
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(
          content: Text('Set the SMS rate and register a SACCO first.'),
        ),
      );
      return;
    }
    String tenantId = subscriptions.first.tenantId;
    final credits = TextEditingController(text: '100');
    final reference = TextEditingController();
    final submit = await showDialog<bool>(
      context: context,
      builder: (dialogContext) => StatefulBuilder(
        builder: (context, setState) {
          final count = int.tryParse(credits.text.trim()) ?? 0;
          return AlertDialog(
            scrollable: true,
            insetPadding: const EdgeInsets.symmetric(
              horizontal: 24,
              vertical: 24,
            ),
            title: const Text('Record cash SMS purchase'),
            content: Column(
              mainAxisSize: MainAxisSize.min,
              children: [
                DropdownButtonFormField<String>(
                  initialValue: tenantId,
                  isExpanded: true,
                  decoration: const InputDecoration(labelText: 'SACCO'),
                  items: subscriptions
                      .map(
                        (item) => DropdownMenuItem(
                          value: item.tenantId,
                          child: Text(item.tenantId),
                        ),
                      )
                      .toList(),
                  onChanged: (value) =>
                      setState(() => tenantId = value ?? tenantId),
                ),
                const SizedBox(height: 12),
                TextField(
                  controller: credits,
                  keyboardType: TextInputType.number,
                  decoration: const InputDecoration(labelText: 'SMS credits'),
                  onChanged: (_) => setState(() {}),
                ),
                const SizedBox(height: 8),
                Align(
                  alignment: Alignment.centerLeft,
                  child: Text(
                    'Cash received: ${money(count * smsRate.unitPrice)}',
                  ),
                ),
                const SizedBox(height: 12),
                TextField(
                  controller: reference,
                  decoration: const InputDecoration(
                    labelText: 'Cash receipt reference',
                  ),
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
                child: const Text('Credit SMS wallet'),
              ),
            ],
          );
        },
      ),
    );
    final count = int.tryParse(credits.text.trim()) ?? 0;
    final receipt = reference.text.trim();
    credits.dispose();
    reference.dispose();
    if (submit != true || count <= 0 || receipt.isEmpty) return;
    try {
      await ref
          .read(platformRepositoryProvider)
          .recordSmsCashPayment(
            tenantId: tenantId,
            smsCount: count,
            reference: receipt,
          );
      if (context.mounted) {
        ScaffoldMessenger.of(
          context,
        ).showSnackBar(SnackBar(content: Text('$count SMS credits added.')));
      }
    } catch (error) {
      if (context.mounted) {
        ScaffoldMessenger.of(
          context,
        ).showSnackBar(SnackBar(content: Text('$error')));
      }
    }
  }

  Future<void> _recordMemberSmsCashPayment(
    BuildContext context,
    WidgetRef ref,
    List<PlatformSubscription> subscriptions,
    BillingRate? smsRate,
  ) async {
    if (subscriptions.isEmpty || smsRate == null || smsRate.unitPrice <= 0) {
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(
          content: Text('Set the SMS rate and register a SACCO first.'),
        ),
      );
      return;
    }
    String tenantId = subscriptions.first.tenantId;
    List<MemberNameItem> members = const [];
    String memberId = '';
    bool loadingMembers = true;
    bool memberLoadRequested = false;
    bool dialogOpen = true;
    int memberLoadGeneration = 0;
    String memberLoadError = '';
    final credits = TextEditingController(text: '100');
    final reference = TextEditingController();
    Future<void> loadMembers(
      BuildContext dialogContext,
      StateSetter setState,
    ) async {
      if (!dialogOpen || !dialogContext.mounted) return;
      final generation = ++memberLoadGeneration;
      final requestedTenantId = tenantId;
      setState(() {
        loadingMembers = true;
        memberLoadRequested = true;
        memberLoadError = '';
      });
      try {
        final loaded = await ref
            .read(platformRepositoryProvider)
            .activeMemberNames(requestedTenantId);
        if (!dialogOpen ||
            !dialogContext.mounted ||
            generation != memberLoadGeneration ||
            requestedTenantId != tenantId) {
          return;
        }
        setState(() {
          members = loaded;
          memberId = loaded.isEmpty ? '' : loaded.first.id;
          loadingMembers = false;
          memberLoadRequested = false;
        });
      } catch (error) {
        if (!dialogOpen ||
            !dialogContext.mounted ||
            generation != memberLoadGeneration ||
            requestedTenantId != tenantId) {
          return;
        }
        setState(() {
          loadingMembers = false;
          memberLoadRequested = false;
          memberLoadError = '$error';
          members = const [];
          memberId = '';
        });
      }
    }

    final submit = await showDialog<bool>(
      context: context,
      builder: (dialogContext) => StatefulBuilder(
        builder: (context, setState) {
          if (loadingMembers &&
              !memberLoadRequested &&
              members.isEmpty &&
              memberLoadError.isEmpty) {
            memberLoadRequested = true;
            WidgetsBinding.instance.addPostFrameCallback((_) {
              loadMembers(context, setState);
            });
          }
          final count = int.tryParse(credits.text.trim()) ?? 0;
          return AlertDialog(
            scrollable: true,
            insetPadding: const EdgeInsets.symmetric(
              horizontal: 24,
              vertical: 24,
            ),
            title: const Text('Record member SMS cash payment'),
            content: Column(
              mainAxisSize: MainAxisSize.min,
              children: [
                DropdownButtonFormField<String>(
                  initialValue: tenantId,
                  isExpanded: true,
                  decoration: const InputDecoration(labelText: 'SACCO'),
                  items: subscriptions
                      .map(
                        (item) => DropdownMenuItem(
                          value: item.tenantId,
                          child: Text(item.tenantId),
                        ),
                      )
                      .toList(),
                  onChanged: (value) {
                    if (value == null || value == tenantId) return;
                    tenantId = value;
                    members = const [];
                    memberId = '';
                    memberLoadError = '';
                    loadingMembers = true;
                    memberLoadRequested = true;
                    loadMembers(context, setState);
                  },
                ),
                const SizedBox(height: 12),
                if (loadingMembers)
                  const LinearProgressIndicator()
                else if (memberLoadError.isNotEmpty)
                  Text(memberLoadError)
                else if (members.isEmpty)
                  const Align(
                    alignment: Alignment.centerLeft,
                    child: Text('This SACCO has no active members.'),
                  )
                else
                  DropdownButtonFormField<String>(
                    key: ValueKey('$tenantId-$memberId'),
                    initialValue: memberId,
                    isExpanded: true,
                    decoration: const InputDecoration(labelText: 'Member'),
                    items: members
                        .map(
                          (member) => DropdownMenuItem(
                            value: member.id,
                            child: Text(member.name),
                          ),
                        )
                        .toList(),
                    onChanged: (value) =>
                        setState(() => memberId = value ?? memberId),
                  ),
                const SizedBox(height: 12),
                TextField(
                  controller: credits,
                  keyboardType: TextInputType.number,
                  decoration: const InputDecoration(labelText: 'SMS credits'),
                  onChanged: (_) => setState(() {}),
                ),
                const SizedBox(height: 8),
                Align(
                  alignment: Alignment.centerLeft,
                  child: Text(
                    'Cash received: ${money(count * smsRate.unitPrice)}',
                  ),
                ),
                const SizedBox(height: 12),
                TextField(
                  controller: reference,
                  decoration: const InputDecoration(
                    labelText: 'Cash receipt reference',
                  ),
                ),
              ],
            ),
            actions: [
              TextButton(
                onPressed: () => Navigator.pop(dialogContext, false),
                child: const Text('Cancel'),
              ),
              FilledButton(
                onPressed: memberId.isEmpty
                    ? null
                    : () => Navigator.pop(dialogContext, true),
                child: const Text('Credit member wallet'),
              ),
            ],
          );
        },
      ),
    );
    dialogOpen = false;
    final count = int.tryParse(credits.text.trim()) ?? 0;
    final receipt = reference.text.trim();
    credits.dispose();
    reference.dispose();
    if (submit != true || memberId.isEmpty || count <= 0 || receipt.isEmpty) {
      return;
    }
    try {
      await ref
          .read(platformRepositoryProvider)
          .recordMemberSmsCashPayment(
            tenantId: tenantId,
            memberId: memberId,
            smsCount: count,
            reference: receipt,
          );
      ref.invalidate(smsInventoryProvider);
      if (context.mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(content: Text('$count SMS credits added to the member.')),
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

  List<SubscriptionPackage> _upgradeOptions(
    PlatformSubscription subscription,
    List<SubscriptionPackage> packages,
  ) {
    final current = packages.where((item) => item.id == subscription.packageId);
    final currentLimit = current.isEmpty ? -1 : current.first.memberLimit;
    return packages
        .where((item) => item.memberLimit > currentLimit)
        .toList(growable: false);
  }

  Future<void> _upgradePackage(
    BuildContext context,
    WidgetRef ref,
    PlatformSubscription subscription,
    List<SubscriptionPackage> packages,
  ) async {
    final options = _upgradeOptions(subscription, packages);
    if (options.isEmpty) return;
    String packageId = options.first.id;
    final submit = await showDialog<bool>(
      context: context,
      builder: (dialogContext) => StatefulBuilder(
        builder: (context, setState) {
          final selected = options.firstWhere((item) => item.id == packageId);
          return AlertDialog(
            title: const Text('Upgrade package'),
            content: Column(
              mainAxisSize: MainAxisSize.min,
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                DropdownButtonFormField<String>(
                  initialValue: packageId,
                  decoration: const InputDecoration(labelText: 'New package'),
                  items: options
                      .map(
                        (item) => DropdownMenuItem(
                          value: item.id,
                          child: Text('${item.name} • ${item.tierLabel}'),
                        ),
                      )
                      .toList(),
                  onChanged: (value) =>
                      setState(() => packageId = value ?? packageId),
                ),
                const SizedBox(height: 12),
                Text('${money(selected.price)} payable in full annually.'),
                const SizedBox(height: 4),
                Text(selected.modules),
                const SizedBox(height: 8),
                const Text(
                  'Existing verified payments are credited. The remaining upgraded-package balance must be paid at once.',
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
                child: const Text('Upgrade'),
              ),
            ],
          );
        },
      ),
    );
    if (submit != true) return;
    try {
      await ref
          .read(platformRepositoryProvider)
          .upgradeSubscription(
            subscriptionId: subscription.id,
            packageId: packageId,
          );
      ref.invalidate(subscriptionsProvider);
      ref.invalidate(fleetProvider);
      ref.invalidate(fleetSummaryProvider);
      if (context.mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          const SnackBar(content: Text('Subscription package upgraded.')),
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

  Future<void> _grantSaccoAccess(
    BuildContext context,
    WidgetRef ref,
    PlatformSubscription subscription, {
    int? presetDays,
  }) async {
    final days = TextEditingController(text: '${presetDays ?? 7}');
    final reason = TextEditingController(
      text: presetDays == 30 ? 'Complimentary one-month access' : '',
    );
    final submit = await showDialog<bool>(
      context: context,
      builder: (dialogContext) => AlertDialog(
        title: Text(
          presetDays == 30
              ? 'Give SACCO one free month'
              : 'Extend SACCO access',
        ),
        content: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            TextField(
              controller: days,
              keyboardType: TextInputType.number,
              decoration: const InputDecoration(
                labelText: 'Access days (1-365)',
              ),
            ),
            const SizedBox(height: 12),
            TextField(
              controller: reason,
              maxLines: 3,
              maxLength: 240,
              decoration: const InputDecoration(
                labelText: 'Reason',
                hintText: 'Required for the audit trail',
              ),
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
            child: const Text('Grant access'),
          ),
        ],
      ),
    );
    final extensionDays = int.tryParse(days.text);
    final extensionReason = reason.text.trim();
    if (submit == true) {
      if (extensionDays == null ||
          extensionDays < 1 ||
          extensionDays > 365 ||
          extensionReason.isEmpty) {
        if (context.mounted) {
          ScaffoldMessenger.of(context).showSnackBar(
            const SnackBar(
              content: Text('Enter 1-365 days and a grant reason.'),
            ),
          );
        }
      } else {
        try {
          await ref
              .read(platformRepositoryProvider)
              .grantSaccoComplimentaryAccess(
                subscriptionId: subscription.id,
                days: extensionDays,
                reason: extensionReason,
              );
          ref.invalidate(subscriptionsProvider);
          ref.invalidate(fleetSummaryProvider);
          if (context.mounted) {
            ScaffoldMessenger.of(context).showSnackBar(
              const SnackBar(
                content: Text('Complimentary SACCO access granted.'),
              ),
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
    }
    days.dispose();
    reason.dispose();
  }

  Future<void> _grantMemberAccess(
    BuildContext context,
    WidgetRef ref,
    List<PlatformSubscription> subscriptions, {
    int? presetDays,
  }) async {
    if (subscriptions.isEmpty) {
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(content: Text('No SACCO subscription account exists.')),
      );
      return;
    }

    final tenantIds = subscriptions
        .map((item) => item.tenantId)
        .toSet()
        .toList();
    String tenantId = tenantIds.first;
    List<MemberNameItem> members;
    try {
      members = await ref
          .read(platformRepositoryProvider)
          .activeMemberNames(tenantId);
    } catch (error) {
      if (context.mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(content: Text('Could not load active members: $error')),
        );
      }
      return;
    }
    String memberId = members.isEmpty ? '' : members.first.id;
    bool loadingMembers = false;
    final days = TextEditingController(text: '${presetDays ?? 7}');
    final reason = TextEditingController(
      text: presetDays == 30 ? 'Complimentary one-month access' : '',
    );

    if (!context.mounted) {
      days.dispose();
      reason.dispose();
      return;
    }
    final submit = await showDialog<bool>(
      context: context,
      builder: (dialogContext) => StatefulBuilder(
        builder: (dialogContext, setState) => AlertDialog(
          title: Text(
            presetDays == 30
                ? 'Give member one free month'
                : 'Extend member access',
          ),
          content: SingleChildScrollView(
            child: Column(
              mainAxisSize: MainAxisSize.min,
              children: [
                DropdownButtonFormField<String>(
                  initialValue: tenantId,
                  isExpanded: true,
                  decoration: const InputDecoration(labelText: 'SACCO'),
                  items: tenantIds
                      .map(
                        (item) =>
                            DropdownMenuItem(value: item, child: Text(item)),
                      )
                      .toList(),
                  onChanged: loadingMembers
                      ? null
                      : (value) async {
                          if (value == null || value == tenantId) return;
                          setState(() {
                            tenantId = value;
                            loadingMembers = true;
                            members = const [];
                            memberId = '';
                          });
                          try {
                            final loaded = await ref
                                .read(platformRepositoryProvider)
                                .activeMemberNames(value);
                            if (dialogContext.mounted) {
                              setState(() {
                                members = loaded;
                                memberId = loaded.isEmpty
                                    ? ''
                                    : loaded.first.id;
                                loadingMembers = false;
                              });
                            }
                          } catch (error) {
                            if (dialogContext.mounted) {
                              setState(() => loadingMembers = false);
                              ScaffoldMessenger.of(
                                dialogContext,
                              ).showSnackBar(SnackBar(content: Text('$error')));
                            }
                          }
                        },
                ),
                const SizedBox(height: 12),
                if (loadingMembers)
                  const LinearProgressIndicator()
                else
                  DropdownButtonFormField<String>(
                    key: ValueKey('$tenantId-$memberId'),
                    initialValue: memberId.isEmpty ? null : memberId,
                    isExpanded: true,
                    decoration: const InputDecoration(labelText: 'Member'),
                    items: members
                        .map(
                          (member) => DropdownMenuItem(
                            value: member.id,
                            child: Text(member.name),
                          ),
                        )
                        .toList(),
                    onChanged: (value) =>
                        setState(() => memberId = value ?? ''),
                  ),
                const SizedBox(height: 12),
                TextField(
                  controller: days,
                  keyboardType: TextInputType.number,
                  decoration: const InputDecoration(
                    labelText: 'Access days (1-365)',
                    helperText: 'Use 30 days for one free month.',
                  ),
                ),
                const SizedBox(height: 12),
                TextField(
                  controller: reason,
                  maxLines: 3,
                  maxLength: 240,
                  decoration: const InputDecoration(
                    labelText: 'Reason',
                    hintText: 'Required for the audit trail',
                  ),
                ),
              ],
            ),
          ),
          actions: [
            TextButton(
              onPressed: () => Navigator.pop(dialogContext, false),
              child: const Text('Cancel'),
            ),
            FilledButton(
              onPressed: memberId.isEmpty || loadingMembers
                  ? null
                  : () => Navigator.pop(dialogContext, true),
              child: const Text('Grant access'),
            ),
          ],
        ),
      ),
    );

    final accessDays = int.tryParse(days.text);
    final grantReason = reason.text.trim();
    if (submit == true) {
      if (memberId.isEmpty ||
          accessDays == null ||
          accessDays < 1 ||
          accessDays > 365 ||
          grantReason.isEmpty) {
        if (context.mounted) {
          ScaffoldMessenger.of(context).showSnackBar(
            const SnackBar(
              content: Text(
                'Select a member and enter 1-365 days with a reason.',
              ),
            ),
          );
        }
      } else {
        try {
          await ref
              .read(platformRepositoryProvider)
              .grantMemberComplimentaryAccess(
                memberId: memberId,
                days: accessDays,
                reason: grantReason,
              );
          if (context.mounted) {
            ScaffoldMessenger.of(context).showSnackBar(
              const SnackBar(
                content: Text('Complimentary member access granted.'),
              ),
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
    }
    days.dispose();
    reason.dispose();
  }
}

class _SmsRevenueCard extends StatelessWidget {
  const _SmsRevenueCard({
    required this.rate,
    required this.canManage,
    required this.onSetRate,
    required this.onRecordSaccoCash,
    required this.onRecordMemberCash,
  });

  final BillingRate? rate;
  final bool canManage;
  final VoidCallback onSetRate;
  final VoidCallback onRecordSaccoCash;
  final VoidCallback onRecordMemberCash;

  @override
  Widget build(BuildContext context) => Card(
    child: Padding(
      padding: const EdgeInsets.all(16),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            children: [
              const Icon(Icons.sms_outlined),
              const SizedBox(width: 10),
              Expanded(
                child: Text(
                  'SMS revenue',
                  style: Theme.of(context).textTheme.titleMedium?.copyWith(
                    fontWeight: FontWeight.w800,
                  ),
                ),
              ),
              Text(
                rate == null
                    ? 'Not configured'
                    : '${money(rate!.unitPrice)} / SMS',
              ),
            ],
          ),
          const SizedBox(height: 8),
          const Text(
            'The proprietor controls the selling rate and can record verified cash purchases for either a SACCO wallet or an individual member wallet.',
          ),
          if (canManage) ...[
            const SizedBox(height: 12),
            Column(
              children: [
                _BillingActionRow(
                  icon: Icons.price_change_outlined,
                  label: 'Set SMS rate',
                  onTap: onSetRate,
                ),
                _BillingActionRow(
                  icon: Icons.payments_outlined,
                  label: 'SACCO cash payment',
                  onTap: onRecordSaccoCash,
                ),
                _BillingActionRow(
                  icon: Icons.person_add_alt_1_outlined,
                  label: 'Member cash payment',
                  onTap: onRecordMemberCash,
                ),
                const ListTile(
                  contentPadding: EdgeInsets.zero,
                  leading: Icon(Icons.language_outlined),
                  title: Text('Online purchases'),
                  subtitle: Text(
                    'SACCO and member Pesapal purchases are available at globalntereka.com/portal.',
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

class _BillingActionRow extends StatelessWidget {
  const _BillingActionRow({
    required this.icon,
    required this.label,
    required this.onTap,
  });

  final IconData icon;
  final String label;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsets.only(bottom: 8),
    child: SizedBox(
      width: double.infinity,
      child: FilledButton.tonalIcon(
        onPressed: onTap,
        icon: Icon(icon, size: 19),
        label: Align(alignment: Alignment.centerLeft, child: Text(label)),
        style: FilledButton.styleFrom(
          minimumSize: const Size.fromHeight(48),
          alignment: Alignment.centerLeft,
          shape: RoundedRectangleBorder(
            borderRadius: BorderRadius.circular(14),
          ),
        ),
      ),
    ),
  );
}

class _SubscriptionCard extends StatelessWidget {
  const _SubscriptionCard({
    required this.subscription,
    required this.canManage,
    required this.onFreeMonth,
    required this.onExtendAccess,
    required this.onUpgrade,
    required this.canUpgrade,
  });
  final PlatformSubscription subscription;
  final bool canManage;
  final VoidCallback onFreeMonth;
  final VoidCallback onExtendAccess;
  final VoidCallback onUpgrade;
  final bool canUpgrade;

  @override
  Widget build(BuildContext context) => Card(
    margin: const EdgeInsets.only(bottom: 10),
    child: Padding(
      padding: const EdgeInsets.all(16),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            children: [
              Expanded(
                child: Text(
                  subscription.tenantId,
                  style: const TextStyle(fontWeight: FontWeight.w800),
                ),
              ),
              StatusPill(subscription.status),
            ],
          ),
          const SizedBox(height: 6),
          Text('${subscription.packageId} • Invoice ${subscription.invoice}'),
          const SizedBox(height: 4),
          Text(
            subscription.billingDescription.isEmpty
                ? subscription.tierLabel
                : subscription.billingDescription,
          ),
          const SizedBox(height: 4),
          Text(
            subscription.status == 'trial'
                ? 'Staff app is in its free-access period'
                : 'Staff-app billing basis: ${subscription.memberCount} registered member(s)',
            style: Theme.of(context).textTheme.bodySmall,
          ),
          if (subscription.expiry != null)
            Text(
              'Access until ${subscription.expiry!.toLocal().toString().split(' ').first}',
              style: Theme.of(context).textTheme.bodySmall,
            ),
          const SizedBox(height: 14),
          LinearProgressIndicator(
            value: subscription.amount <= 0
                ? 0
                : (subscription.paid / subscription.amount)
                      .clamp(0, 1)
                      .toDouble(),
            minHeight: 8,
            borderRadius: BorderRadius.circular(99),
          ),
          const SizedBox(height: 9),
          Row(
            children: [
              Text('Paid ${money(subscription.paid)}'),
              const Spacer(),
              Text(
                'Due ${money(subscription.balance)}',
                style: const TextStyle(fontWeight: FontWeight.w800),
              ),
            ],
          ),
          if (canManage && subscription.balance > 0) ...[
            const Divider(height: 24),
            const Text(
              'Payments are posted automatically after Pesapal verification.',
            ),
          ],
          if (canManage && canUpgrade) ...[
            const Divider(height: 24),
            Align(
              alignment: Alignment.centerRight,
              child: OutlinedButton.icon(
                onPressed: onUpgrade,
                icon: const Icon(Icons.upgrade),
                label: const Text('Upgrade package'),
              ),
            ),
          ],
          if (canManage) ...[
            const Divider(height: 24),
            Wrap(
              alignment: WrapAlignment.end,
              spacing: 8,
              runSpacing: 8,
              children: [
                FilledButton.tonalIcon(
                  onPressed: onFreeMonth,
                  icon: const Icon(Icons.card_giftcard_outlined),
                  label: const Text('Free month'),
                ),
                OutlinedButton.icon(
                  onPressed: onExtendAccess,
                  icon: const Icon(Icons.more_time),
                  label: const Text('Custom extension'),
                ),
              ],
            ),
          ],
        ],
      ),
    ),
  );
}
