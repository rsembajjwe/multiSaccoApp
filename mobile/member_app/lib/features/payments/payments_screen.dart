import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:intl/intl.dart';

import '../../domain/models.dart';
import '../../providers.dart';
import '../../core/widgets/error_retry.dart';
import '../../core/widgets/skeleton.dart';
import 'payment_status_sheet.dart';

final _money = NumberFormat.currency(symbol: 'UGX ', decimalDigits: 0);

class PaymentsScreen extends ConsumerWidget {
  const PaymentsScreen({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final history = ref.watch(paymentHistoryProvider);
    final options = ref.watch(saccoPaymentOptionsProvider);
    return Scaffold(
      appBar: AppBar(title: const Text('Payments')),
      body: history.when(
        loading: () => const ListSkeleton(),
        error: (e, _) => ErrorRetry(
          message: 'Could not load payments.',
          detail: '$e',
          onRetry: () => ref.invalidate(paymentHistoryProvider),
        ),
        data: (items) => RefreshIndicator(
          onRefresh: () async {
            ref.invalidate(saccoPaymentOptionsProvider);
            ref.invalidate(paymentHistoryProvider);
          },
          child: ListView.separated(
            padding: const EdgeInsets.all(16),
            itemCount: items.length + 1,
            separatorBuilder: (_, __) => const SizedBox(height: 8),
            itemBuilder: (context, i) => i == 0
                ? Card(
                    child: options.when(
                      loading: () => const LinearProgressIndicator(),
                      error: (_, __) => ListTile(
                        title: const Text('Could not load payment options'),
                        trailing: const Icon(Icons.refresh),
                        onTap: () =>
                            ref.invalidate(saccoPaymentOptionsProvider),
                      ),
                      skipLoadingOnRefresh: false,
                      data: (available) => Padding(
                        padding: const EdgeInsets.all(16),
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.stretch,
                          spacing: 8,
                          children: [
                            Text(available.networks.isEmpty
                                ? 'Mobile money is unavailable for this account.'
                                : 'Contribute to a fund or repay a loan.'),
                            FilledButton.icon(
                              icon: const Icon(Icons.phone_android),
                              label: const Text('Make payment'),
                              onPressed: available.networks.isEmpty
                                  ? null
                                  : () => openPaymentSheet(context, available),
                            ),
                          ],
                        ),
                      ),
                    ),
                  )
                : _PaymentTile(
                    items[i - 1],
                    onRefresh: () async {
                      try {
                        await ref
                            .read(paymentRepositoryProvider)
                            .statusOf(items[i - 1].id);
                        ref.invalidate(paymentHistoryProvider);
                        if (context.mounted) {
                          ScaffoldMessenger.of(context).showSnackBar(
                            const SnackBar(content: Text('Status checked.')),
                          );
                        }
                      } catch (error) {
                        if (context.mounted) {
                          ScaffoldMessenger.of(context).showSnackBar(
                            SnackBar(
                              content: Text('Could not check status: $error'),
                            ),
                          );
                        }
                      }
                    },
                  ),
          ),
        ),
      ),
    );
  }
}

class _PaymentTile extends StatelessWidget {
  const _PaymentTile(this.p, {required this.onRefresh});

  final MobileMoneyPayment p;
  final Future<void> Function() onRefresh;

  @override
  Widget build(BuildContext context) {
    final when = p.createdAt == null
        ? ''
        : DateFormat.yMMMd().add_jm().format(p.createdAt!.toLocal());
    final colors = Theme.of(context).colorScheme;
    return Card(
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Row(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Expanded(
                  child: Text(
                    _money.format(p.amount),
                    style: Theme.of(context).textTheme.titleLarge?.copyWith(
                          fontWeight: FontWeight.w700,
                        ),
                  ),
                ),
                const SizedBox(width: 12),
                Flexible(
                  child: Container(
                    padding: const EdgeInsets.symmetric(
                      horizontal: 10,
                      vertical: 6,
                    ),
                    decoration: BoxDecoration(
                      color: colors.secondaryContainer,
                      borderRadius: BorderRadius.circular(6),
                    ),
                    child: Text(
                      paymentStatusLabel(
                        p.status,
                        provider: p.provider,
                        createdAt: p.createdAt,
                      ),
                      maxLines: 2,
                      overflow: TextOverflow.ellipsis,
                      textAlign: TextAlign.center,
                      style: Theme.of(context).textTheme.labelMedium?.copyWith(
                            color: colors.onSecondaryContainer,
                            fontWeight: FontWeight.w600,
                          ),
                    ),
                  ),
                ),
              ],
            ),
            const SizedBox(height: 10),
            Text(
              paymentPurposeLabel(p.purpose),
              style: Theme.of(context).textTheme.bodyLarge,
            ),
            const SizedBox(height: 6),
            Wrap(
              spacing: 12,
              runSpacing: 6,
              children: [
                if (p.provider != null && p.provider!.isNotEmpty)
                  _PaymentDetail(
                    icon: Icons.smartphone_outlined,
                    label: _providerLabel(p.provider!),
                  ),
                if (when.isNotEmpty)
                  _PaymentDetail(
                    icon: Icons.schedule_outlined,
                    label: when,
                  ),
              ],
            ),
            if (paymentNeedsStatusCheck(
              p.status,
              createdAt: p.createdAt,
            )) ...[
              const SizedBox(height: 8),
              Align(
                alignment: Alignment.centerRight,
                child: TextButton.icon(
                  onPressed: onRefresh,
                  icon: const Icon(Icons.refresh, size: 18),
                  label: const Text('Check status'),
                ),
              ),
            ],
          ],
        ),
      ),
    );
  }
}

class _PaymentDetail extends StatelessWidget {
  const _PaymentDetail({required this.icon, required this.label});

  final IconData icon;
  final String label;

  @override
  Widget build(BuildContext context) => Row(
        mainAxisSize: MainAxisSize.min,
        children: [
          Icon(icon, size: 16),
          const SizedBox(width: 4),
          Text(label, style: Theme.of(context).textTheme.bodyMedium),
        ],
      );
}

String paymentPurposeLabel(String purpose) {
  for (final option in PaymentPurpose.values) {
    if (option.value == purpose) return option.label;
  }
  return _sentenceCase(purpose);
}

String paymentStatusLabel(
  String status, {
  String? provider,
  DateTime? createdAt,
  DateTime? now,
}) {
  final providerName = _providerLabel(provider ?? 'provider');
  switch (status.toLowerCase()) {
    case 'pending_provider_callback':
    case 'pending_provider_confirmation':
      if (paymentConfirmationIsDelayed(
        status,
        createdAt: createdAt,
        now: now,
      )) {
        return '$providerName confirmation delayed';
      }
      if (_paymentAge(createdAt, now: now) >= const Duration(minutes: 2)) {
        return 'Still waiting for $providerName';
      }
      return 'Waiting for $providerName';
    case 'posted':
    case 'completed':
    case 'successful':
      return 'Completed';
    case 'paid_pending_callback':
      return '$providerName confirmed - credit pending';
    default:
      return _sentenceCase(status);
  }
}

bool paymentConfirmationIsDelayed(
  String status, {
  DateTime? createdAt,
  DateTime? now,
}) {
  final normalized = status.toLowerCase();
  final pending = normalized == 'pending_provider_callback' ||
      normalized == 'pending_provider_confirmation';
  return pending &&
      _paymentAge(createdAt, now: now) >= const Duration(minutes: 10);
}

bool paymentNeedsStatusCheck(
  String status, {
  DateTime? createdAt,
  DateTime? now,
}) {
  if (status.toLowerCase() == 'paid_pending_callback') return true;
  return paymentConfirmationIsDelayed(
    status,
    createdAt: createdAt,
    now: now,
  );
}

Duration _paymentAge(DateTime? createdAt, {DateTime? now}) {
  if (createdAt == null) return Duration.zero;
  final elapsed = (now ?? DateTime.now()).difference(createdAt);
  return elapsed.isNegative ? Duration.zero : elapsed;
}

String _sentenceCase(String value) {
  final words = value.trim().replaceAll('_', ' ');
  if (words.isEmpty) return 'Unknown';
  return '${words[0].toUpperCase()}${words.substring(1).toLowerCase()}';
}

String _providerLabel(String provider) {
  final normalized = provider.toLowerCase();
  if (normalized.contains('airtel')) return 'Airtel';
  if (normalized.contains('mtn') || normalized.contains('momo')) return 'MTN';
  return provider;
}

Future<void> openPaymentSheet(
  BuildContext context,
  SaccoPaymentOptions options,
) async {
  final payment = await showModalBottomSheet<MobileMoneyPayment>(
    context: context,
    isScrollControlled: true,
    useSafeArea: true,
    builder: (ctx) => Padding(
      padding: EdgeInsets.only(bottom: MediaQuery.viewInsetsOf(ctx).bottom),
      child: SafeArea(child: _PayForm(options)),
    ),
  );
  if (payment != null && context.mounted) {
    await showPaymentStatus(
      context,
      payment.id,
      payment.amount,
      provider: payment.provider,
    );
  }
}

class _PayForm extends ConsumerStatefulWidget {
  const _PayForm(this.options);
  final SaccoPaymentOptions options;

  @override
  ConsumerState<_PayForm> createState() => _PayFormState();
}

class _PayFormState extends ConsumerState<_PayForm> {
  MobileMoneyNetwork? _network;
  String? _source;
  String? _fund;
  String? _loanId;
  final _amount = TextEditingController();
  final _phone = TextEditingController();
  bool _repayment = false;
  bool _busy = false;
  String? _error;

  static const _sources = {
    'savings': 'Savings',
    'shares': 'Shares',
    'welfare': 'Welfare',
  };

  @override
  void dispose() {
    _amount.dispose();
    _phone.dispose();
    super.dispose();
  }

  Future<void> _submit(Loan? loan) async {
    final amount = num.tryParse(_amount.text.trim());
    if (_network == null ||
        _phone.text.trim().isEmpty ||
        (_repayment ? loan == null : _fund == null)) {
      setState(() => _error =
          'Choose a network and a fund or loan, and enter the mobile money number.');
      return;
    }
    if (amount == null ||
        !amount.isFinite ||
        amount <= 0 ||
        (loan != null && amount > loan.balance)) {
      setState(() => _error = loan == null
          ? 'Enter a valid amount.'
          : 'Enter an amount up to the outstanding loan balance.');
      return;
    }
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      final payment = await ref.read(paymentRepositoryProvider).request(
            purpose: _repayment ? PaymentPurpose.loanRepayment.value : _fund!,
            amount: amount,
            network: _network!,
            payerPhone: _phone.text.trim(),
            loanId: loan?.id,
          );
      if (!mounted) return;
      ref.invalidate(paymentHistoryProvider);
      Navigator.of(context).pop(payment);
    } catch (error) {
      if (mounted) setState(() => _error = error.toString());
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final funds = widget.options.funds;
    final availability = ref.watch(saccoPaymentOptionsProvider);
    final paymentAvailable = !availability.isLoading &&
        !availability.hasError &&
        (availability.asData?.value.networks.contains(_network) ?? false);
    final loans = _repayment ? ref.watch(loansProvider) : null;
    final payableLoans = loans?.asData?.value
            .where((loan) => loan.status == 'active' && loan.balance > 0)
            .toList() ??
        const <Loan>[];
    final selectedLoan =
        payableLoans.where((loan) => loan.id == _loanId).firstOrNull;
    final enteredAmount = num.tryParse(_amount.text.trim());
    final exceedsBalance = _repayment &&
        selectedLoan != null &&
        enteredAmount != null &&
        enteredAmount > selectedLoan.balance;
    final phoneField = TextField(
      controller: _phone,
      enabled: !_busy,
      keyboardType: TextInputType.phone,
      autofillHints: const [AutofillHints.telephoneNumber],
      decoration: const InputDecoration(labelText: 'Mobile money number'),
    );

    return PopScope(
      canPop: !_busy,
      child: SingleChildScrollView(
        padding: const EdgeInsets.all(20),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          spacing: 12,
          children: [
            Text('Mobile money payment',
                style: Theme.of(context).textTheme.titleLarge),
            DropdownButtonFormField<bool>(
              initialValue: _repayment,
              decoration: const InputDecoration(labelText: 'Payment for'),
              items: const [
                DropdownMenuItem(
                    value: false, child: Text('Fund contribution')),
                DropdownMenuItem(value: true, child: Text('Loan repayment')),
              ],
              onChanged: _busy
                  ? null
                  : (value) => setState(() {
                        _repayment = value ?? false;
                        _loanId = null;
                        _amount.clear();
                        _error = null;
                      }),
            ),
            DropdownButtonFormField<MobileMoneyNetwork>(
              initialValue: _network,
              decoration:
                  const InputDecoration(labelText: 'Mobile money network'),
              items: [
                for (final network in widget.options.networks)
                  DropdownMenuItem(value: network, child: Text(network.label)),
              ],
              onChanged:
                  _busy ? null : (value) => setState(() => _network = value),
            ),
            if (_repayment) ...[
              if (loans!.isLoading)
                const LinearProgressIndicator()
              else if (loans.hasError)
                TextButton(
                  onPressed: () => ref.invalidate(loansProvider),
                  child: const Text('Could not load loans. Retry'),
                )
              else if (payableLoans.isEmpty)
                const Text(
                    'You have no active loans with an outstanding balance.')
              else
                DropdownButtonFormField<String>(
                  key: ValueKey(selectedLoan?.id),
                  initialValue: selectedLoan?.id,
                  isExpanded: true,
                  decoration: const InputDecoration(labelText: 'Loan to repay'),
                  items: [
                    for (final loan in payableLoans)
                      DropdownMenuItem(
                          value: loan.id,
                          child: Text(
                            '${loan.product} · ${_money.format(loan.balance)}',
                            overflow: TextOverflow.ellipsis,
                          )),
                  ],
                  onChanged: _busy
                      ? null
                      : (id) => setState(() {
                            _loanId = id;
                            final loan = payableLoans
                                .firstWhere((item) => item.id == id);
                            _amount.text = loan.balance.toString();
                          }),
                ),
              if (selectedLoan != null)
                Text(
                    'Outstanding balance ${_money.format(selectedLoan.balance)}'),
              phoneField,
            ] else ...[
              phoneField,
              if (funds.isEmpty)
                const Text('No funds are configured for contributions.')
              else ...[
                DropdownButtonFormField<String>(
                  initialValue: _source,
                  decoration: const InputDecoration(labelText: 'Fund source'),
                  items: [
                    for (final source in _sources.entries)
                      if (funds.any((fund) => fund.category == source.key))
                        DropdownMenuItem(
                            value: source.key, child: Text(source.value)),
                  ],
                  onChanged: _busy
                      ? null
                      : (value) => setState(() {
                            _source = value;
                            _fund = null;
                          }),
                ),
                DropdownButtonFormField<String>(
                  key: ValueKey(_source),
                  initialValue: _fund,
                  isExpanded: true,
                  decoration: const InputDecoration(labelText: 'Fund type'),
                  items: [
                    for (final fund
                        in funds.where((fund) => fund.category == _source))
                      DropdownMenuItem(
                          value: fund.purpose, child: Text(fund.name)),
                  ],
                  onChanged: _busy || _source == null
                      ? null
                      : (value) => setState(() => _fund = value),
                ),
              ],
            ],
            TextField(
              controller: _amount,
              enabled: !_busy,
              keyboardType:
                  const TextInputType.numberWithOptions(decimal: true),
              onChanged: (_) => setState(() => _error = null),
              decoration: InputDecoration(
                labelText: 'Amount (UGX)',
                errorText: exceedsBalance
                    ? 'Maximum repayment: ${_money.format(selectedLoan.balance)}.'
                    : null,
              ),
            ),
            if (_error != null)
              Text(_error!,
                  style: TextStyle(color: Theme.of(context).colorScheme.error)),
            FilledButton(
              onPressed: _busy ||
                      !paymentAvailable ||
                      exceedsBalance ||
                      (_repayment ? selectedLoan == null : funds.isEmpty)
                  ? null
                  : () => _submit(selectedLoan),
              child: _busy
                  ? const SizedBox(
                      height: 20,
                      width: 20,
                      child: CircularProgressIndicator(strokeWidth: 2))
                  : const Text('Make payment'),
            ),
          ],
        ),
      ),
    );
  }
}
