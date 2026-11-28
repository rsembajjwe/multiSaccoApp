import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/format.dart';
import '../../core/widgets/confirm_action.dart';
import '../../core/widgets/member_picker.dart';
import '../../domain/models.dart';
import '../../providers.dart';
import 'cash_receipt_dialog.dart';

/// Record a member paying money into a product under a fixed fund source.
/// Cash posts immediately and credits the member's product allocation balance.
///
/// Cash-book posting is performed atomically by the backend with the financial
/// transaction. Mobile money never
/// writes a cash entry — it is not cash in hand.
class MemberDepositSheet extends ConsumerStatefulWidget {
  const MemberDepositSheet({
    super.key,
    this.title = 'Member deposit',
  });

  final String title;

  @override
  ConsumerState<MemberDepositSheet> createState() => _MemberDepositSheetState();
}

/// Maps a product ledger code to the backend transaction type.
String transactionTypeForProduct(FinancialProduct product) {
  switch (product.ledgerCode.toLowerCase()) {
    case 'savings':
      return 'savings_deposit';
    case 'shares':
      return 'share_purchase';
    case 'welfare':
      return 'welfare_contribution';
    default:
      return '${product.ledgerCode.toLowerCase()}_contribution';
  }
}

class _MemberDepositSheetState extends ConsumerState<MemberDepositSheet> {
  final _formKey = GlobalKey<FormState>();
  final _amount = TextEditingController();
  final _narration = TextEditingController();
  Member? _member;
  FinancialProduct? _product;
  bool _busy = false;
  String? _formError;

  @override
  void dispose() {
    _amount.dispose();
    _narration.dispose();
    super.dispose();
  }

  Future<void> _save() async {
    setState(() => _formError = null);
    if (!_formKey.currentState!.validate()) {
      setState(() => _formError =
          'Complete the highlighted contribution fields before posting.');
      return;
    }
    if (_product == null) {
      setState(() => _formError = 'Choose a contribution product.');
      return;
    }
    if (_member == null) {
      setState(() => _formError = 'Choose the member making the contribution.');
      return;
    }
    final product = _product!;
    final amount = num.parse(_amount.text.trim().replaceAll(',', ''));
    final memberName = _member?.fullName ?? 'the selected member';
    final confirmed = await confirmAction(
      context,
      title: 'Post cash ${product.name.toLowerCase()}?',
      message: 'Post ${Fmt.money(amount)} to $memberName\'s ${product.name} '
          '(cash) and add it to cash on hand.',
      confirmLabel: 'Post deposit',
      icon: Icons.savings_outlined,
    );
    if (!confirmed || !mounted) return;
    setState(() => _busy = true);
    try {
      final transaction =
          await ref.read(adminRepositoryProvider).createMemberContribution(
                memberId: _member!.id,
                type: transactionTypeForProduct(product),
                amount: amount,
                narration: _narration.text,
              );
      ref.invalidate(cashBookProvider);
      ref.invalidate(transactionsProvider(''));
      ref.invalidate(memberProvider(_member!.id));
      ref.invalidate(memberFundBalancesProvider);
      ref.invalidate(saccoStatusProvider);
      ref.invalidate(reconciliationProvider);
      if (!mounted) return;
      await showCashReceipt(
        context,
        title: 'Deposit receipt',
        memberName: memberName,
        item: product.name,
        amount: amount,
        reference: transaction.reference,
        status: transaction.status,
      );
      if (mounted) Navigator.of(context).pop();
    } catch (e) {
      if (mounted) {
        setState(() => _formError =
            'The contribution was not posted. Review the details and retry. $e');
      }
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final productsAsync = ref.watch(financialProductsProvider);
    final fundBalances = ref.watch(memberFundBalancesProvider).asData?.value ??
        const <MemberFundBalance>[];
    num? selectedBalance;
    if (_member != null && _product != null) {
      for (final balance in fundBalances) {
        if (balance.memberId == _member!.id &&
            balance.fundCode.toLowerCase() ==
                _product!.ledgerCode.toLowerCase()) {
          selectedBalance = balance.balance;
          break;
        }
      }
    }
    return Padding(
      padding: EdgeInsets.fromLTRB(
        20,
        0,
        20,
        20 + MediaQuery.of(context).viewInsets.bottom,
      ),
      child: Form(
        key: _formKey,
        child: SingleChildScrollView(
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Text(
                widget.title,
                style: Theme.of(context)
                    .textTheme
                    .titleMedium
                    ?.copyWith(fontWeight: FontWeight.w800),
              ),
              const SizedBox(height: 8),
              Container(
                width: double.infinity,
                padding: const EdgeInsets.all(12),
                decoration: BoxDecoration(
                  color: Theme.of(context)
                      .colorScheme
                      .primaryContainer
                      .withValues(alpha: 0.55),
                  borderRadius: BorderRadius.circular(10),
                ),
                child: const Text(
                  'Treasurer only · Cash only · Posts immediately and creates a receipt',
                ),
              ),
              const SizedBox(height: 12),
              productsAsync.when(
                loading: () => const Padding(
                  padding: EdgeInsets.symmetric(vertical: 8),
                  child: LinearProgressIndicator(),
                ),
                error: (e, _) => Text('Could not load products: $e',
                    style: const TextStyle(color: Color(0xFFB91C1C))),
                data: (products) {
                  final active = products
                      .where((product) => product.status == 'active')
                      .toList();
                  if (active.isEmpty) {
                    return const Text('No active products configured.');
                  }
                  _product ??= active.firstWhere(
                    (product) => product.ledgerCode == 'savings',
                    orElse: () => active.first,
                  );
                  return DropdownButtonFormField<String>(
                    key: const Key('contribution-fund'),
                    initialValue: _product!.id,
                    decoration:
                        const InputDecoration(labelText: 'Fund product'),
                    items: [
                      for (final product in active)
                        DropdownMenuItem(
                          value: product.id,
                          child: Text(
                            '${Fmt.label(product.productType)} · ${product.name}',
                          ),
                        ),
                    ],
                    onChanged: _busy
                        ? null
                        : (v) => setState(() {
                              _product = active
                                  .firstWhere((product) => product.id == v);
                              _formError = null;
                            }),
                  );
                },
              ),
              const SizedBox(height: 12),
              SegmentedButton<String>(
                segments: const [
                  ButtonSegment(
                    value: 'cash',
                    icon: Icon(Icons.payments_outlined),
                    label: Text('Cash'),
                  ),
                ],
                selected: const {'cash'},
                onSelectionChanged: null,
              ),
              const Padding(
                padding: EdgeInsets.only(top: 6),
                child: Text(
                    'Mobile money is temporarily disabled while provider configuration is completed.'),
              ),
              const SizedBox(height: 12),
              InkWell(
                key: const Key('contribution-member'),
                onTap: _busy
                    ? null
                    : () async {
                        final picked = await showMemberPicker(context,
                            unavailableReason: postingUnavailableReason);
                        if (picked != null && mounted) {
                          setState(() {
                            _member = picked;
                            _formError = null;
                          });
                        }
                      },
                borderRadius: BorderRadius.circular(8),
                child: InputDecorator(
                  decoration: const InputDecoration(
                    labelText: 'Member',
                    suffixIcon: Icon(Icons.search),
                  ),
                  child: Text(
                    _member == null
                        ? 'Tap to search & select a member'
                        : '${_member!.fullName} - ${_member!.membershipNo}',
                    overflow: TextOverflow.ellipsis,
                    style: _member == null
                        ? TextStyle(color: Theme.of(context).hintColor)
                        : null,
                  ),
                ),
              ),
              if (_member != null && _product != null) ...[
                const SizedBox(height: 8),
                Text(
                  'Current ${_product!.name} balance: ${Fmt.money(selectedBalance ?? 0)}',
                  key: const Key('contribution-current-balance'),
                  style: Theme.of(context).textTheme.bodySmall,
                ),
              ],
              const SizedBox(height: 10),
              TextFormField(
                key: const Key('contribution-amount'),
                controller: _amount,
                onChanged: (_) {
                  if (_formError != null) setState(() => _formError = null);
                },
                keyboardType:
                    const TextInputType.numberWithOptions(decimal: true),
                decoration: InputDecoration(
                    labelText: 'Amount', prefixText: '${Fmt.currency} '),
                validator: (v) {
                  final parsed =
                      num.tryParse((v ?? '').trim().replaceAll(',', ''));
                  return parsed == null || parsed <= 0 ? 'Enter amount.' : null;
                },
              ),
              const SizedBox(height: 10),
              TextFormField(
                key: const Key('contribution-narration'),
                controller: _narration,
                minLines: 2,
                maxLines: 3,
                decoration: const InputDecoration(labelText: 'Narration'),
              ),
              const SizedBox(height: 16),
              if (_formError != null) ...[
                Container(
                  width: double.infinity,
                  padding: const EdgeInsets.all(12),
                  decoration: BoxDecoration(
                    color: Theme.of(context).colorScheme.errorContainer,
                    borderRadius: BorderRadius.circular(10),
                  ),
                  child: Text(
                    _formError!,
                    key: const Key('contribution-form-error'),
                    style: TextStyle(
                      color: Theme.of(context).colorScheme.onErrorContainer,
                    ),
                  ),
                ),
                const SizedBox(height: 12),
              ],
              SizedBox(
                width: double.infinity,
                child: FilledButton.icon(
                  key: const Key('post-contribution'),
                  icon: _busy
                      ? const SizedBox(
                          height: 18,
                          width: 18,
                          child: CircularProgressIndicator(strokeWidth: 2),
                        )
                      : const Icon(Icons.save_outlined),
                  label: const Text('Post contribution'),
                  onPressed: _busy ? null : _save,
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}
