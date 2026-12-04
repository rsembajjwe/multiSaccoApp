import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:sacco_member_app/domain/models.dart';
import 'package:sacco_member_app/features/dashboard/dashboard_screen.dart';
import 'package:sacco_member_app/providers.dart';

void main() {
  testWidgets('shows general savings alongside named allocations',
      (tester) async {
    tester.view.physicalSize = const Size(440, 1024);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);

    await tester.pumpWidget(ProviderScope(
      overrides: [
        dashboardProvider.overrideWith((ref) async => const DashboardSummary(
              memberName: 'Example Member',
              savings: 1000000,
              shares: 0,
              welfare: 0,
              loanBalance: 0,
              notificationCount: 0,
              transactions: [],
            )),
        fundBalancesProvider.overrideWith((ref) async => const [
              FundBalance(fundCode: 'savings', balance: 50000, updatedAt: null),
              FundBalance(
                  fundCode: 'dev',
                  productName: 'Development',
                  category: 'savings',
                  balance: 300000,
                  updatedAt: null),
              FundBalance(
                  fundCode: 'school',
                  productName: 'School Fees',
                  category: 'savings',
                  balance: 650000,
                  updatedAt: null),
            ]),
      ],
      child: const MaterialApp(home: DashboardScreen()),
    ));
    await tester.pumpAndSettle();

    expect(find.text('UGX 1,000,000'), findsWidgets);
    expect(find.text('General Savings'), findsOneWidget);
    expect(find.text('UGX 50,000'), findsOneWidget);
    expect(find.text('Development'), findsOneWidget);
    expect(find.text('School Fees'), findsOneWidget);
  });
}
