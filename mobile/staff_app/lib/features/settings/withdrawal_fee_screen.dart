import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:intl/intl.dart';

import '../../providers.dart';

class WithdrawalFeeScreen extends ConsumerStatefulWidget {
  const WithdrawalFeeScreen({super.key});

  @override
  ConsumerState<WithdrawalFeeScreen> createState() =>
      _WithdrawalFeeScreenState();
}

class _WithdrawalFeeScreenState extends ConsumerState<WithdrawalFeeScreen> {
  final _form = GlobalKey<FormState>();
  final _ranges = <_RangeFields>[];
  bool _loading = true;
  bool _saving = false;
  Object? _error;
  String? _saveError;

  @override
  void initState() {
    super.initState();
    _load();
  }

  @override
  void dispose() {
    for (final range in _ranges) {
      range.dispose();
    }
    super.dispose();
  }

  Future<void> _load() async {
    setState(() {
      _loading = true;
      _error = null;
    });
    try {
      final rows =
          await ref.read(adminRepositoryProvider).withdrawalFeeSchedule();
      if (!mounted) return;
      setState(() => _ranges.addAll(rows.map(_RangeFields.new)));
    } catch (error) {
      if (mounted) setState(() => _error = error);
    } finally {
      if (mounted) setState(() => _loading = false);
    }
  }

  Future<void> _save() async {
    if (!_form.currentState!.validate()) return;
    setState(() {
      _saving = true;
      _saveError = null;
    });
    try {
      await ref.read(adminRepositoryProvider).saveWithdrawalFeeSchedule([
        for (final (index, range) in _ranges.indexed)
          {
            'minimumPayout': index == 0 ? 0 : range.parse(range.minimum),
            'upperLimit': index + 1 == _ranges.length
                ? null
                : _ranges[index + 1].parse(_ranges[index + 1].minimum),
            'fee': range.parse(range.fee),
          },
      ]);
      if (!mounted) return;
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(content: Text('Withdrawal fees saved.')),
      );
      Navigator.of(context).pop();
    } catch (error) {
      if (mounted) setState(() => _saveError = '$error');
    } finally {
      if (mounted) setState(() => _saving = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final session = ref.watch(sessionProvider).asData?.value;
    final currency = session?.currency ?? 'UGX';
    final digits = (session?.currencyDigits ?? 0).clamp(0, 2);
    final step = switch (digits) { 0 => 1, 1 => 0.1, _ => 0.01 };
    final number = NumberFormat.decimalPattern()
      ..maximumFractionDigits = digits;
    String money(num value) => '$currency ${number.format(value)}';
    String rangeEnd(int index) {
      if (index + 1 == _ranges.length) return 'No upper limit';
      final next = _ranges[index + 1];
      final nextStart = next.parse(next.minimum);
      return nextStart != null && nextStart.isFinite && nextStart >= step
          ? money(nextStart - step)
          : 'Enter the next range start';
    }

    return Scaffold(
      appBar: AppBar(title: const Text('Withdrawal fees')),
      body: _loading
          ? const Center(child: CircularProgressIndicator())
          : _error != null
              ? Center(
                  child: Column(
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      Text('$_error'),
                      TextButton(onPressed: _load, child: const Text('Retry')),
                    ],
                  ),
                )
              : Form(
                  key: _form,
                  child: ListView(
                    padding: const EdgeInsets.all(16),
                    children: [
                      const Text(
                        'Set a fee for each payout range. The end of a range is calculated from the next range’s start. The last range has no upper limit.',
                      ),
                      const SizedBox(height: 12),
                      if (_ranges.isEmpty) const Text('No withdrawal fees.'),
                      for (final (index, range) in _ranges.indexed)
                        Card(
                          key: ObjectKey(range),
                          child: Padding(
                            padding: const EdgeInsets.all(12),
                            child: Column(
                              children: [
                                Align(
                                  alignment: Alignment.centerLeft,
                                  child: Text('Range ${index + 1}',
                                      style: Theme.of(context)
                                          .textTheme
                                          .titleSmall),
                                ),
                                if (index == 0)
                                  _rangeBoundary('From payout', money(step))
                                else
                                  _field(
                                    range.minimum,
                                    'From payout ($currency)',
                                    refreshRange: true,
                                    minimum: index == 1
                                        ? step
                                        : _ranges[index - 1]
                                            .parse(_ranges[index - 1].minimum),
                                  ),
                                _rangeBoundary('To payout', rangeEnd(index)),
                                _field(range.fee, 'Withdrawal fee'),
                                TextButton(
                                  onPressed: _saving
                                      ? null
                                      : () {
                                          setState(() => _ranges.remove(range));
                                          WidgetsBinding.instance
                                              .addPostFrameCallback(
                                                  (_) => range.dispose());
                                        },
                                  child: const Text('Remove range'),
                                ),
                              ],
                            ),
                          ),
                        ),
                      OutlinedButton.icon(
                        onPressed: _saving || _ranges.length >= 50
                            ? null
                            : () => setState(() => _ranges.add(_RangeFields({
                                  'minimumPayout': _ranges.isEmpty ? 0 : null,
                                }))),
                        icon: const Icon(Icons.add),
                        label: const Text('Add range'),
                      ),
                      if (_saveError != null)
                        Text(_saveError!,
                            style: TextStyle(
                                color: Theme.of(context).colorScheme.error)),
                      FilledButton(
                        onPressed: _saving ? null : _save,
                        child: Text(_saving ? 'Saving…' : 'Save fees'),
                      ),
                    ],
                  ),
                ),
    );
  }

  Widget _rangeBoundary(String label, String value) => InputDecorator(
        decoration: InputDecoration(labelText: label),
        child: Text(value),
      );

  Widget _field(TextEditingController controller, String label,
      {num? minimum, bool refreshRange = false}) {
    return TextFormField(
      controller: controller,
      enabled: !_saving,
      onChanged: refreshRange ? (_) => setState(() {}) : null,
      keyboardType: const TextInputType.numberWithOptions(decimal: true),
      decoration: InputDecoration(labelText: label),
      validator: (text) {
        final value = num.tryParse((text ?? '').trim().replaceAll(',', ''));
        if (value == null || !value.isFinite || value < 0) {
          return 'Enter a nonnegative amount.';
        }
        if (minimum != null && value <= minimum) {
          return 'Enter a payout greater than the preceding range start.';
        }
        return null;
      },
    );
  }
}

class _RangeFields {
  _RangeFields(Map<String, dynamic> json)
      : minimum = TextEditingController(text: '${json['minimumPayout'] ?? ''}'),
        fee = TextEditingController(text: '${json['fee'] ?? ''}');

  final TextEditingController minimum;
  final TextEditingController fee;

  num? parse(TextEditingController field) =>
      num.tryParse(field.text.trim().replaceAll(',', ''));

  void dispose() {
    minimum.dispose();
    fee.dispose();
  }
}
