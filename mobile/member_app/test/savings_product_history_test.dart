import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:sacco_member_app/domain/models.dart';
import 'package:sacco_member_app/features/transactions/transactions_screen.dart';
import 'package:sacco_member_app/providers.dart';

void main() {
  testWidgets('Savings history shows deposits under their configured product',
      (tester) async {
    final rows = [
      StatementLine.fromJson({
        'transactionId': 'dev',
        'type': 'dev_contribution',
        'credit': 50000,
        'amount': 50000,
      }),
      StatementLine.fromJson({
        'transactionId': 'welfare',
        'type': 'special_deposit',
        'credit': 2500,
        'amount': 2500,
      }),
    ];
    await tester.pumpWidget(ProviderScope(
      overrides: [
        statementProvider.overrideWith((ref) async => rows),
        fundBalancesProvider.overrideWith((ref) async => const [
              FundBalance(
                  fundCode: 'dev',
                  productName: 'Development',
                  category: 'savings',
                  balance: 50000,
                  updatedAt: null),
              FundBalance(
                  fundCode: 'special',
                  productName: 'Special welfare',
                  category: 'welfare',
                  balance: 2500,
                  updatedAt: null),
            ]),
      ],
      child: const MaterialApp(
        home: TransactionsScreen(category: 'savings', title: 'Savings history'),
      ),
    ));
    await tester.pumpAndSettle();

    expect(find.textContaining('Development'), findsOneWidget);
    expect(find.text('+UGX 50,000'), findsOneWidget);
    expect(find.textContaining('Special welfare'), findsNothing);
  });

  testWidgets('refreshing an empty statement reloads dashboard totals',
      (tester) async {
    var postedSavings = 0;
    final container = ProviderContainer(overrides: [
      dashboardProvider.overrideWith((ref) async => DashboardSummary(
            memberName: 'Example',
            savings: postedSavings,
            shares: 0,
            welfare: 0,
            loanBalance: 0,
            notificationCount: 0,
            transactions: const [],
          )),
      statementProvider.overrideWith((ref) async => [
            if (postedSavings > 0)
              StatementLine.fromJson({
                'transactionId': 'deposit',
                'type': 'savings_deposit',
                'credit': postedSavings,
                'amount': postedSavings,
              }),
          ]),
      fundBalancesProvider.overrideWith((ref) async => [
            FundBalance(
              fundCode: 'savings',
              balance: postedSavings,
              updatedAt: null,
            ),
          ]),
    ]);
    addTearDown(container.dispose);
    await tester.pumpWidget(UncontrolledProviderScope(
      container: container,
      child: const MaterialApp(home: TransactionsScreen()),
    ));
    await tester.pumpAndSettle();
    expect((await container.read(dashboardProvider.future)).savings, 0);
    expect(find.text('No transactions yet.'), findsOneWidget);

    postedSavings = 50000;
    await tester
        .widget<RefreshIndicator>(find.byType(RefreshIndicator))
        .onRefresh();
    await tester.pumpAndSettle();

    expect((await container.read(dashboardProvider.future)).savings, 50000);
    expect((await container.read(fundBalancesProvider.future)).single.balance,
        50000);
    expect(find.text('+UGX 50,000'), findsOneWidget);
  });
}
