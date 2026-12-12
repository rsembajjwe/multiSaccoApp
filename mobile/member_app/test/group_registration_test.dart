import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:sacco_member_app/data/member_repository.dart';
import 'package:sacco_member_app/features/auth/group_registration_screen.dart';
import 'package:sacco_member_app/providers.dart';

void main() {
  testWidgets('accepts official names and sends normalized contact numbers', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(450, 1500));
    addTearDown(() => tester.binding.setSurfaceSize(null));
    final repository = _RegistrationRepository();
    await tester.pumpWidget(
      ProviderScope(
        overrides: [memberRepositoryProvider.overrideWithValue(repository)],
        child: const MaterialApp(home: GroupRegistrationScreen()),
      ),
    );
    expect(find.text('Active telephone'), findsNWidgets(4));
    expect(find.text('Email address (optional)'), findsNWidgets(4));

    final values = [
      'Example SACCO',
      'Example address',
      'Chairperson Name',
      '(0772) 123-456',
      'chair@example.org',
      'Vice Chairperson Name',
      '0780 123 456',
      '',
      'Secretary Name',
      '+256 701-234-567',
      'secretary@example.org',
      'Treasurer Name',
      '0750 123 456',
      'treasurer@example.org',
    ];
    for (var index = 0; index < values.length; index++) {
      await tester.enterText(
        find.byType(TextFormField).at(index),
        values[index],
      );
    }
    await tester.tap(find.text('Submit registration'));
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 400));

    expect(find.text('Registration submitted'), findsOneWidget);
    expect(repository.phones, [
      '+256772123456',
      '+256780123456',
      '+256701234567',
      '+256750123456',
    ]);
    expect(find.textContaining('Your organization is active'), findsOneWidget);
    expect(find.textContaining('proprietor account'), findsOneWidget);
  });
}

class _RegistrationRepository implements MemberRepository {
  List<String?>? phones;

  @override
  Future<bool> isGroupNameAvailable(String name) async => true;

  @override
  Future<({String reference, String organizationCode, String status})>
  registerGroup({
    required String groupName,
    required String address,
    required Map<String, String> chairman,
    required Map<String, String> secretary,
    required Map<String, String> treasurer,
    required Map<String, String> viceChairPerson,
  }) async {
    phones = [
      chairman['phone'],
      viceChairPerson['phone'],
      secretary['phone'],
      treasurer['phone'],
    ];
    return (
      reference: 'test-registration',
      organizationCode: 'TEST',
      status: 'active',
    );
  }

  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}
