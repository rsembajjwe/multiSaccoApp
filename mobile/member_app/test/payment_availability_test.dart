import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:sacco_member_app/domain/models.dart';
import 'package:sacco_member_app/features/payments/payments_screen.dart';
import 'package:sacco_member_app/providers.dart';

void main() {
  testWidgets('Make payment is disabled when the SACCO has no payment networks',
      (tester) async {
    await _showPayments(tester, const []);

    final button = find.widgetWithText(FilledButton, 'Make payment');
    expect(tester.widget<FilledButton>(button).onPressed, isNull);
    expect(find.text('Mobile money is unavailable for this account.'),
        findsOneWidget);
  });

  testWidgets('Make payment opens the form when payment networks are available',
      (tester) async {
    await _showPayments(tester, MobileMoneyNetwork.values);

    final button = find.widgetWithText(FilledButton, 'Make payment');
    expect(tester.widget<FilledButton>(button).onPressed, isNotNull);
    await tester.tap(button);
    await tester.pumpAndSettle();
    expect(find.text('Mobile money payment'), findsOneWidget);
  });

  testWidgets('loan repayment cannot exceed the selected balance',
      (tester) async {
    tester.view.physicalSize = const Size(550, 1000);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);
    await _showPayments(tester, MobileMoneyNetwork.values, loans: const [
      Loan(
          id: 'loan-1',
          product: 'Development Loan',
          principal: 100000,
          balance: 60000,
          status: 'active'),
    ]);

    final button = find.widgetWithText(FilledButton, 'Make payment');
    await tester.tap(button);
    await tester.pumpAndSettle();
    await tester.tap(find.text('Fund contribution'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Loan repayment').last);
    await tester.pumpAndSettle();
    await tester.tap(find.text('Mobile money network'));
    await tester.pumpAndSettle();
    await tester.tap(find.text(MobileMoneyNetwork.values.first.label).last);
    await tester.pumpAndSettle();
    await tester.tap(find.text('Loan to repay'));
    await tester.pumpAndSettle();
    await tester.tap(find.textContaining('Development Loan').last);
    await tester.pumpAndSettle();

    final amount = find.byWidgetPredicate((widget) =>
        widget is TextField && widget.decoration?.labelText == 'Amount (UGX)');
    await tester.enterText(amount, '75000');
    await tester.pumpAndSettle();
    expect(find.text('Maximum repayment: UGX 60,000.'), findsOneWidget);
    expect(tester.widget<FilledButton>(button.last).onPressed, isNull);

    await tester.enterText(amount, '60000');
    await tester.pumpAndSettle();
    expect(find.text('Maximum repayment: UGX 60,000.'), findsNothing);
    expect(tester.widget<FilledButton>(button.last).onPressed, isNotNull);
  });
}

Future<void> _showPayments(
  WidgetTester tester,
  List<MobileMoneyNetwork> networks, {
  List<Loan> loans = const [],
}) async {
  await tester.pumpWidget(ProviderScope(
    overrides: [
      paymentHistoryProvider.overrideWith((ref) async => []),
      loansProvider.overrideWith((ref) async => loans),
      saccoPaymentOptionsProvider.overrideWith(
        (ref) async => SaccoPaymentOptions(networks, const []),
      ),
    ],
    child: const MaterialApp(home: PaymentsScreen()),
  ));
  await tester.pumpAndSettle();
}
