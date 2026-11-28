import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:tereka_proprietor_app/src/screens/login_screen.dart';
import 'package:tereka_proprietor_app/src/models.dart';
import 'package:tereka_proprietor_app/src/screens/more_screen.dart';
import 'package:tereka_proprietor_app/src/widgets.dart';

void main() {
  testWidgets('proprietor can show and hide the login password', (
    tester,
  ) async {
    await tester.pumpWidget(
      const ProviderScope(child: MaterialApp(home: LoginScreen())),
    );

    final passwordField = find.byType(TextField).last;
    expect(tester.widget<TextField>(passwordField).obscureText, isTrue);
    await tester.tap(find.byTooltip('Show password'));
    await tester.pump();
    expect(tester.widget<TextField>(passwordField).obscureText, isFalse);
    expect(find.byTooltip('Hide password'), findsOneWidget);
  });

  testWidgets('SACCO and member KYC is a first-class proprietor action', (
    tester,
  ) async {
    const session = PlatformSession(
      token: 'token',
      userId: 'user_platform_admin',
      name: 'Platform Admin',
      email: 'admin@example.com',
      phone: '+256700000000',
      tenantId: 'tenant_platform',
      roles: ['Platform Admin'],
      permissions: ['tenants:view', 'members:view'],
    );

    await tester.pumpWidget(
      const ProviderScope(
        child: MaterialApp(home: MoreScreen(session: session)),
      ),
    );

    expect(find.text('SACCO & member KYC'), findsOneWidget);
    expect(
      find.text('Know every registered group and its verified members'),
      findsOneWidget,
    );
  });

  testWidgets('metric card fits long figures on a narrow phone', (
    tester,
  ) async {
    tester.view.physicalSize = const Size(320, 640);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);

    await tester.pumpWidget(
      const MaterialApp(
        home: Scaffold(
          body: Center(
            child: SizedBox(
              width: 140,
              height: 132,
              child: MetricCard(
                label: 'Collected subscription value',
                value: 'UGX 12,345,678,901',
                icon: Icons.payments_outlined,
              ),
            ),
          ),
        ),
      ),
    );

    expect(find.text('UGX 12,345,678,901'), findsOneWidget);
    expect(find.byType(FittedBox), findsOneWidget);
    expect(tester.takeException(), isNull);
  });
}
