import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:sacco_staff_app/data/admin_repository.dart';
import 'package:sacco_staff_app/domain/models.dart';
import 'package:sacco_staff_app/features/settings/withdrawal_fee_screen.dart';
import 'package:sacco_staff_app/providers.dart';

class _FeeRepository implements AdminRepository {
  List<Map<String, num?>>? saved;

  @override
  Future<List<Map<String, dynamic>>> withdrawalFeeSchedule() async => [];

  @override
  Future<void> saveWithdrawalFeeSchedule(List<Map<String, num?>> tiers) async {
    saved = tiers;
  }

  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

void main() {
  Future<_FeeRepository> open(WidgetTester tester) async {
    tester.view.physicalSize = const Size(800, 1100);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);
    final repo = _FeeRepository();
    await tester.pumpWidget(ProviderScope(
      overrides: [
        adminRepositoryProvider.overrideWithValue(repo),
        sessionProvider.overrideWith((ref) async => const StaffSession(
              token: '',
              userId: '',
              userName: '',
              email: '',
              phone: '',
              roleNames: [],
              permissions: [],
              saccoName: '',
              tenantId: '',
            )),
      ],
      child: const MaterialApp(home: WithdrawalFeeScreen()),
    ));
    await tester.pumpAndSettle();
    return repo;
  }

  testWidgets('one fee saves for the full payout range', (tester) async {
    final repo = await open(tester);
    await tester.tap(find.text('Add range'));
    await tester.pumpAndSettle();
    await tester.enterText(find.byType(TextFormField).first, '500');
    await tester.ensureVisible(find.text('Save fees'));
    await tester.tap(find.text('Save fees'));
    await tester.pumpAndSettle();
    expect(repo.saved, [
      {'minimumPayout': 0, 'upperLimit': null, 'fee': 500},
    ]);
  });

  testWidgets('a payout breakpoint creates contiguous ranges', (tester) async {
    final repo = await open(tester);
    await tester.tap(find.text('Add range'));
    await tester.pumpAndSettle();
    await tester.enterText(find.byType(TextFormField).first, '500');
    await tester.ensureVisible(find.text('Save fees'));
    await tester.tap(find.text('Add range'));
    await tester.pumpAndSettle();
    await tester.enterText(find.byType(TextFormField).at(1), '50000');
    await tester.enterText(find.byType(TextFormField).at(2), '1000');
    await tester.pumpAndSettle();
    expect(find.text('UGX 1'), findsOneWidget);
    expect(find.text('UGX 49,999'), findsOneWidget);
    expect(find.text('No upper limit'), findsOneWidget);
    await tester.ensureVisible(find.text('Save fees'));
    await tester.tap(find.text('Save fees'));
    await tester.pumpAndSettle();
    expect(repo.saved, [
      {'minimumPayout': 0, 'upperLimit': 50000, 'fee': 500},
      {'minimumPayout': 50000, 'upperLimit': null, 'fee': 1000},
    ]);
  });
}
