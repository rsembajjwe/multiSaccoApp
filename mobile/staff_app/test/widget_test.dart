import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:sacco_staff_app/data/push_service.dart';
import 'package:sacco_staff_app/data/app_version_service.dart';
import 'package:sacco_staff_app/domain/models.dart';
import 'package:sacco_staff_app/features/auth/login_screen.dart';
import 'package:sacco_staff_app/features/branches/branches_screen.dart';
import 'package:sacco_staff_app/features/dashboard/dashboard_screen.dart';
import 'package:sacco_staff_app/features/funds/fund_sources_screen.dart';
import 'package:sacco_staff_app/features/loans/loan_detail_screen.dart';
import 'package:sacco_staff_app/features/members/member_detail_screen.dart';
import 'package:sacco_staff_app/features/members/member_kyc_screen.dart';
import 'package:sacco_staff_app/features/reports/regulatory_report_screen.dart';
import 'package:sacco_staff_app/features/reconciliation/reconciliation_screen.dart';
import 'package:sacco_staff_app/features/savings/fund_savings_overview_screen.dart';
import 'package:sacco_staff_app/features/settings/settings_screen.dart';
import 'package:sacco_staff_app/features/treasury/cash_book_screen.dart';
import 'package:sacco_staff_app/features/transactions/member_deposit_sheet.dart';
import 'package:sacco_staff_app/features/users/users_screen.dart';
import 'package:sacco_staff_app/providers.dart';

class _NoopPushTopics implements StaffPushTopics {
  @override
  Future<String?> deviceToken() async => null;

  @override
  String get platform => 'android';

  @override
  Stream<String> get tokenRefresh => const Stream.empty();

  @override
  Future<void> requestPermission() async {}

  @override
  Future<void> subscribeStaff(String saccoCode) async {}

  @override
  Future<void> unsubscribeStaff(String saccoCode) async {}
}

void main() {
  const channel = MethodChannel('plugins.it_nomads.com/flutter_secure_storage');

  setUp(() {
    TestWidgetsFlutterBinding.ensureInitialized();
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(channel, (call) async {
      if (call.method == 'readAll') return <String, String>{};
      return null; // no stored session
    });
  });

  tearDown(() {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(channel, null);
  });

  test('contribution products map to financial transaction types', () {
    const savings = FinancialProduct(
      id: 'product-savings',
      productType: 'savings',
      code: 'SAVINGS',
      ledgerCode: 'savings',
      name: 'Ordinary Savings',
      contributionAmount: 0,
      minimumBalance: 0,
      interestRate: 0,
      status: 'active',
    );
    const schoolFees = FinancialProduct(
      id: 'product-school-fees',
      productType: 'savings',
      code: 'SCHOOL',
      ledgerCode: 'school',
      name: 'School Fees',
      contributionAmount: 0,
      minimumBalance: 0,
      interestRate: 0,
      status: 'active',
    );

    expect(transactionTypeForProduct(savings), 'savings_deposit');
    expect(transactionTypeForProduct(schoolFees), 'school_contribution');
  });

  test('dashboard status separates loans taken from outstanding balance', () {
    final status = SaccoStatus.fromJson({
      'counts': const {},
      'financials': {
        'loanTaken': 1200000,
        'loanPortfolio': 750000,
      },
    });

    expect(status.loanTaken, 1200000);
    expect(status.loanPortfolio, 750000);
  });

  testWidgets('savings overview uses fund types instead of cash or bank',
      (tester) async {
    const status = SaccoStatus(
      members: 4,
      activeMembers: 4,
      pendingPostings: 0,
      openLoans: 0,
      openComplaints: 0,
      totalSavings: 250000,
      totalShares: 75000,
      totalWelfare: 25000,
      cashOnHand: 90000,
      loanTaken: 1200000,
      loanPortfolio: 0,
      memberFunds: [
        FundBalanceSummary(
          code: 'school_fees',
          name: 'School Fees Fund',
          basis: 'savings',
          system: false,
          balance: 180000,
        ),
        FundBalanceSummary(
          code: 'emergency',
          name: 'Emergency Fund',
          basis: 'welfare',
          system: false,
          balance: 70000,
        ),
      ],
      smsBalance: 0,
      smsRate: 0,
    );
    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          saccoStatusProvider.overrideWith((ref) async => status),
        ],
        child: const MaterialApp(
          home: FundSavingsOverviewScreen(canManage: false),
        ),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.text('Savings by fund type'), findsNWidgets(2));
    expect(find.text('School Fees Fund'), findsOneWidget);
    expect(find.text('Emergency Fund'), findsOneWidget);
    expect(find.text('Cash on hand'), findsNothing);
    expect(find.text('Balance at bank'), findsNothing);
  });

  testWidgets('secretary sees a direct SMS dashboard entry', (tester) async {
    const session = StaffSession(
      token: 'token',
      userId: 'secretary',
      userName: 'Secretary',
      email: 'secretary@example.com',
      phone: '+256700000003',
      roleNames: ['Secretary'],
      permissions: ['notifications:view', 'notifications:sms-manage'],
      saccoName: 'Test SACCO',
      tenantId: 'tenant-test',
    );

    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          sessionProvider.overrideWith((ref) async => session),
          myNotificationsProvider
              .overrideWith((ref) async => const <AppNotification>[]),
        ],
        child: const MaterialApp(home: DashboardScreen()),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.text('SMS'), findsOneWidget);
    expect(find.text('Send bulk messages and manage scheduled SMS'),
        findsOneWidget);
  });

  testWidgets('treasurer reconciliation validates statement imports',
      (tester) async {
    final report = ReconciliationReport.fromJson({
      'summary': {
        'statementLines': 1,
        'ledgerLines': 0,
        'matched': 0,
        'unmatchedStatementLines': 1,
        'unmatchedLedgerLines': 0,
        'matchedAmount': 0,
        'unmatchedStatementAmount': 50000,
        'unmatchedLedgerAmount': 0,
      },
      'matches': [],
      'unmatchedStatementLines': [
        {
          'id': 'line-1',
          'tenantId': 'tenant-hoima',
          'accountCode': '1000',
          'channel': 'bank',
          'amount': 50000,
          'externalReference': 'BANK-001',
          'description': 'Member deposit',
          'statementDate': '2026-11-25',
          'suggestedCollectionAccountId': 'account-1',
          'suggestedCollectionAccount': 'HOIM Bank - 001',
          'collectionAccountId': '',
          'collectionAccount': '',
        },
      ],
      'unmatchedLedgerLines': [],
    });
    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          reconciliationProvider.overrideWith((ref) async => report),
        ],
        child: const MaterialApp(
          home: ReconciliationScreen(canManage: true),
        ),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.byKey(const Key('import-statement-line')), findsOneWidget);
    await tester.tap(find.byKey(const Key('import-statement-line')));
    await tester.pumpAndSettle();
    await tester.tap(find.byKey(const Key('save-statement-line')));
    await tester.pump();

    expect(find.text('Enter the statement reference.'), findsOneWidget);
    expect(find.byKey(const Key('statement-form-error')), findsOneWidget);
  });

  testWidgets('read-only reconciliation hides posting controls',
      (tester) async {
    final report = ReconciliationReport.fromJson({
      'summary': {
        'statementLines': 0,
        'ledgerLines': 0,
        'matched': 0,
        'unmatchedStatementLines': 0,
        'unmatchedLedgerLines': 0,
        'matchedAmount': 0,
        'unmatchedStatementAmount': 0,
        'unmatchedLedgerAmount': 0,
      },
    });
    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          reconciliationProvider.overrideWith((ref) async => report),
        ],
        child: const MaterialApp(home: ReconciliationScreen()),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.byKey(const Key('import-statement-line')), findsNothing);
    expect(find.text('Import line'), findsNothing);
  });

  testWidgets('financial contribution capture explains and validates posting',
      (tester) async {
    const products = [
      FinancialProduct(
        id: 'product-savings',
        productType: 'savings',
        code: 'SAVINGS',
        ledgerCode: 'savings',
        name: 'Savings',
        contributionAmount: 0,
        minimumBalance: 0,
        interestRate: 0,
        status: 'active',
      ),
      FinancialProduct(
        id: 'product-welfare',
        productType: 'welfare',
        code: 'WELFARE',
        ledgerCode: 'welfare',
        name: 'Welfare',
        contributionAmount: 0,
        minimumBalance: 0,
        interestRate: 0,
        status: 'active',
      ),
    ];
    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          financialProductsProvider.overrideWith((ref) async => products),
          memberFundBalancesProvider.overrideWith((ref) async => const []),
        ],
        child: const MaterialApp(
          home: Scaffold(
              body: MemberDepositSheet(title: 'Financial contribution')),
        ),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.text('Financial contribution'), findsOneWidget);
    expect(find.textContaining('Treasurer only'), findsOneWidget);
    expect(find.textContaining('Mobile money is temporarily disabled'),
        findsOneWidget);
    expect(find.byKey(const Key('contribution-fund')), findsOneWidget);

    await tester.ensureVisible(find.byKey(const Key('post-contribution')));
    await tester.tap(find.byKey(const Key('post-contribution')));
    await tester.pump();

    expect(find.text('Enter amount.'), findsOneWidget);
    expect(find.byKey(const Key('contribution-form-error')), findsOneWidget);

    await tester.enterText(
        find.byKey(const Key('contribution-amount')), '50000');
    tester.testTextInput.hide();
    await tester.pumpAndSettle();
    await tester.ensureVisible(find.byKey(const Key('post-contribution')));
    await tester.tap(find.byKey(const Key('post-contribution')));
    await tester.pump();

    expect(find.text('Choose the member making the contribution.'),
        findsOneWidget);
  });

  testWidgets('staff login screen renders its fields', (tester) async {
    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          pushServiceProvider.overrideWithValue(_NoopPushTopics()),
          appVersionPolicyProvider.overrideWith((ref) async => null),
        ],
        child: const MaterialApp(home: LoginScreen()),
      ),
    );
    await tester.pump();
    expect(find.text('SACCO Administrator'), findsOneWidget);
    expect(find.text('Sign in'), findsOneWidget);
    expect(find.byType(TextField), findsNWidgets(3));
    final passwordField = tester.widget<TextField>(find.byType(TextField).last);
    expect(passwordField.textInputAction, TextInputAction.done);
    expect(passwordField.enableSuggestions, isFalse);
    expect(passwordField.autocorrect, isFalse);
  });

  testWidgets('staff can show and hide the login password', (tester) async {
    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          pushServiceProvider.overrideWithValue(_NoopPushTopics()),
          appVersionPolicyProvider.overrideWith((ref) async => null),
        ],
        child: const MaterialApp(home: LoginScreen()),
      ),
    );
    await tester.pump();

    final passwordField = find.byType(TextField).last;
    expect(tester.widget<TextField>(passwordField).obscureText, isTrue);
    await tester.tap(find.byTooltip('Show password'));
    await tester.pump();
    expect(tester.widget<TextField>(passwordField).obscureText, isFalse);
    expect(find.byTooltip('Hide password'), findsOneWidget);
  });

  testWidgets('unsupported staff build blocks login', (tester) async {
    const policy = AppVersionPolicy(
      currentVersionCode: 24,
      minimumVersionCode: 25,
      latestVersionCode: 26,
      upgradeRequired: true,
      updateAvailable: true,
      updateUrl: 'https://example.test/staff.apk',
      message: 'Install the approved update.',
    );
    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          pushServiceProvider.overrideWithValue(_NoopPushTopics()),
          appVersionPolicyProvider.overrideWith((ref) async => policy),
        ],
        child: const MaterialApp(home: LoginScreen()),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.text('Staff app update required'), findsOneWidget);
    expect(find.text('Install the approved update.'), findsOneWidget);
    expect(find.text('Sign in'), findsNothing);
    expect(find.byType(TextField), findsNothing);
  });

  testWidgets('member profile shows complete loan and guarantee exposure',
      (tester) async {
    const member = Member(
      id: 'member-1',
      branchId: 'branch-1',
      nationalId: 'CM123',
      membershipNo: 'M-001',
      fullName: 'Prossy Member',
      memberType: 'individual',
      phone: '+256700000001',
      whatsapp: '',
      email: 'prossy@example.com',
      address: '',
      status: 'active',
      kycStatus: 'verified',
      joiningDate: '2026-01-01',
      savings: 300000,
      shares: 50000,
      welfare: 10000,
      loanBalance: 125000,
      loanStatus: 'active',
      guaranteedLoanBalance: 50000,
      guaranteeCapacity: 250000,
    );
    const exposure = MemberLoanExposure(
      memberId: 'member-1',
      fullName: 'Prossy Member',
      membershipNo: 'M-001',
      status: 'active',
      savings: 300000,
      shares: 50000,
      welfare: 10000,
      openLoanCount: 1,
      openLoanBalance: 125000,
      guaranteedLoanBalance: 50000,
      guaranteeCeiling: 300000,
      committedGuarantees: 50000,
      guaranteeCapacity: 250000,
      guaranteeLabels: ['Guaranteed for George — UGX 50,000'],
      openLoan: null,
    );
    const session = StaffSession(
      token: 'token',
      userId: 'treasurer',
      userName: 'Treasurer',
      email: 'treasurer@example.com',
      phone: '+256700000002',
      roleNames: ['Treasurer'],
      permissions: ['members:view', 'members:create', 'loans:view'],
      saccoName: 'Test SACCO',
      tenantId: 'tenant-test',
    );

    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          sessionProvider.overrideWith((ref) async => session),
          memberProvider.overrideWith((ref, id) async => member),
          memberLoanExposureProvider.overrideWith((ref, id) async => exposure),
          memberLoansProvider.overrideWith((ref, id) async => const <Loan>[]),
          memberFundBalancesProvider
              .overrideWith((ref) async => const <MemberFundBalance>[]),
          fundTypesProvider.overrideWith((ref) async => const <FundType>[]),
        ],
        child: const MaterialApp(
          home: MemberDetailScreen(memberId: 'member-1'),
        ),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.text('Financial standing'), findsOneWidget);
    expect(
        find.text('Active for loan and guarantee workflows'), findsOneWidget);
    expect(find.text('Total loan exposure'), findsOneWidget);
    expect(find.text('UGX 175,000'), findsOneWidget);
    expect(find.text('Guarantee commitments'), findsOneWidget);
    expect(find.textContaining('Guaranteed for George'), findsOneWidget);

    await tester.scrollUntilVisible(find.text('Edit member'), 300);
    await tester.tap(find.text('Edit member'));
    await tester.pumpAndSettle();

    expect(find.text('National ID number (NIN)'), findsOneWidget);
    final nationalIdField =
        find.widgetWithText(TextField, 'National ID number (NIN)');
    expect(tester.widget<TextField>(nationalIdField).controller?.text, 'CM123');

    await tester.enterText(nationalIdField, 'BAD');
    await tester.scrollUntilVisible(
      find.widgetWithText(FilledButton, 'Save'),
      120,
      scrollable: find.byType(Scrollable).last,
    );
    await tester.tap(find.widgetWithText(FilledButton, 'Save'));
    await tester.pump();

    expect(
      find.text(
          'Enter a valid NIN or identity number using 6-40 letters, numbers, or hyphens.'),
      findsOneWidget,
    );
  });

  testWidgets('settings groups detailed controls into focused pages',
      (tester) async {
    const session = StaffSession(
      token: 'token',
      userId: 'chair',
      userName: 'Chairperson',
      email: 'chair@example.com',
      phone: '+256700000001',
      roleNames: ['Chairperson'],
      permissions: [
        'fund-types:manage',
        'loans:terms',
        'subscriptions:view',
      ],
      saccoName: 'Test SACCO',
      tenantId: '',
    );
    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          sessionProvider.overrideWith((ref) async => session),
        ],
        child: const MaterialApp(home: SettingsScreen()),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.text('SACCO setup'), findsOneWidget);
    expect(find.text('App preferences'), findsOneWidget);
    expect(find.text('My access'), findsOneWidget);
    expect(find.text('Fund types'), findsNothing);
    expect(find.text('Biometric app lock'), findsNothing);

    await tester.tap(find.text('SACCO setup'));
    await tester.pumpAndSettle();

    expect(find.text('Loan interest rate'), findsOneWidget);
    await tester.scrollUntilVisible(find.text('Funds & products'), 250);
    await tester.pumpAndSettle();
    expect(find.text('Funds & products'), findsOneWidget);
    await tester.scrollUntilVisible(find.text('Subscriptions'), 250);
    await tester.pumpAndSettle();
    expect(find.text('Subscriptions'), findsOneWidget);
    await tester.scrollUntilVisible(find.text('SACCO logo'), 300);
    await tester.pumpAndSettle();
    expect(find.text('SACCO logo'), findsOneWidget);
  });

  testWidgets('manual KYC evidence requires every verification check',
      (tester) async {
    const session = StaffSession(
      token: 'token',
      userId: 'chair',
      userName: 'Chairperson',
      email: 'chair@example.com',
      phone: '+256700000001',
      roleNames: ['Chairperson'],
      permissions: ['members:view', 'members:approve'],
      saccoName: 'Test SACCO',
      tenantId: 'tenant-test',
    );
    const member = Member(
      id: 'member-1',
      branchId: 'branch-1',
      nationalId: 'CM1234567890',
      membershipNo: 'M-001',
      fullName: 'Manual KYC Member',
      memberType: 'individual',
      phone: '+256700000002',
      whatsapp: '',
      email: '',
      address: 'Kampala',
      status: 'pending_approval',
      kycStatus: 'pending_verification',
      joiningDate: '2026-11-23',
      savings: 0,
      shares: 0,
      welfare: 0,
    );
    const document = MemberDocument(
      id: 'document-1',
      documentType: 'national_id',
      verificationStatus: 'pending_verification',
      verificationReason: '',
      verifiedByUserId: '',
      verifiedAt: '',
      verificationMethod: '',
      presenceMethod: '',
      consentConfirmed: false,
      originalDocumentSeen: false,
      identityDetailsMatch: false,
      photoMatch: false,
      retentionStatus: 'active',
      createdAt: '2026-11-23T10:00:00Z',
    );

    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          sessionProvider.overrideWith((ref) async => session),
          memberProvider.overrideWith((ref, id) async => member),
          memberNextOfKinProvider
              .overrideWith((ref, id) async => const <NextOfKin>[]),
          memberBeneficiariesProvider
              .overrideWith((ref, id) async => const <Beneficiary>[]),
          memberDocumentsProvider
              .overrideWith((ref, id) async => const [document]),
        ],
        child: const MaterialApp(
          home: MemberKycScreen(
              memberId: 'member-1', memberName: 'Manual KYC Member'),
        ),
      ),
    );
    await tester.pumpAndSettle();

    final evidenceMenu = find.byType(PopupMenuButton<String>);
    await tester.scrollUntilVisible(evidenceMenu, 250);
    await tester.drag(find.byType(ListView), const Offset(0, -180));
    await tester.pumpAndSettle();
    await tester.tap(evidenceMenu);
    await tester.pumpAndSettle();
    await tester.tap(find.text('Verify evidence').last);
    await tester.pumpAndSettle();

    expect(find.text('Manual identity verification'), findsOneWidget);
    expect(find.textContaining('Do not capture a PIN'), findsOneWidget);
    FilledButton confirmButton = tester.widget<FilledButton>(
        find.widgetWithText(FilledButton, 'Verify evidence'));
    expect(confirmButton.onPressed, isNull);

    for (final label in [
      'Member consent confirmed',
      'Original document inspected',
      'Name and identity details match',
      'Document photo matches the member',
    ]) {
      await tester.tap(find.text(label));
      await tester.pump();
    }

    confirmButton = tester.widget<FilledButton>(
        find.widgetWithText(FilledButton, 'Verify evidence'));
    expect(confirmButton.onPressed, isNotNull);
  });

  testWidgets('member KYC can be approved without uploading a document',
      (tester) async {
    const session = StaffSession(
      token: 'token',
      userId: 'chair',
      userName: 'Chairperson',
      email: 'chair@example.com',
      phone: '+256700000001',
      roleNames: ['Chairperson'],
      permissions: ['members:view', 'members:approve'],
      saccoName: 'Test SACCO',
      tenantId: 'tenant-test',
    );
    const member = Member(
      id: 'member-no-file',
      branchId: 'branch-1',
      nationalId: 'CM1234567891',
      membershipNo: 'M-002',
      fullName: 'No Upload Member',
      memberType: 'individual',
      phone: '+256700000003',
      whatsapp: '',
      email: '',
      address: 'Kampala',
      status: 'pending_approval',
      kycStatus: 'pending_verification',
      joiningDate: '2026-11-23',
      savings: 0,
      shares: 0,
      welfare: 0,
    );

    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          sessionProvider.overrideWith((ref) async => session),
          memberProvider.overrideWith((ref, id) async => member),
          memberNextOfKinProvider
              .overrideWith((ref, id) async => const <NextOfKin>[]),
          memberBeneficiariesProvider
              .overrideWith((ref, id) async => const <Beneficiary>[]),
          memberDocumentsProvider
              .overrideWith((ref, id) async => const <MemberDocument>[]),
        ],
        child: const MaterialApp(
          home: MemberKycScreen(
              memberId: 'member-no-file', memberName: 'No Upload Member'),
        ),
      ),
    );
    await tester.pumpAndSettle();

    await tester.tap(find.widgetWithText(FilledButton, 'Verify'));
    await tester.pumpAndSettle();

    expect(find.textContaining('Document upload is optional'), findsOneWidget);
    FilledButton approveButton = tester
        .widget<FilledButton>(find.widgetWithText(FilledButton, 'Approve KYC'));
    expect(approveButton.onPressed, isNull);

    for (final label in [
      'Member consent confirmed',
      'Original identity document inspected',
      'Name and identity details match',
      'Document photo matches the member',
      'Independent final review completed',
    ]) {
      await tester.scrollUntilVisible(find.text(label), 120,
          scrollable: find.byType(Scrollable).last);
      await tester.tap(find.text(label));
      await tester.pump();
    }

    approveButton = tester
        .widget<FilledButton>(find.widgetWithText(FilledButton, 'Approve KYC'));
    expect(approveButton.onPressed, isNotNull);
  });

  testWidgets('member onboarding captures contacts and limits allocations',
      (tester) async {
    const session = StaffSession(
      token: 'token',
      userId: 'secretary',
      userName: 'Secretary',
      email: 'secretary@example.com',
      phone: '+256700000001',
      roleNames: ['Secretary'],
      permissions: ['members:view', 'members:create'],
      saccoName: 'Test SACCO',
      tenantId: 'tenant-test',
    );
    const member = Member(
      id: 'member-contacts',
      branchId: 'branch-1',
      nationalId: 'CM1234567892',
      membershipNo: 'M-003',
      fullName: 'Contact Member',
      memberType: 'individual',
      phone: '+256700000004',
      whatsapp: '',
      email: '',
      address: 'Kampala',
      status: 'pending_approval',
      kycStatus: 'pending_verification',
      joiningDate: '2026-11-24',
      savings: 0,
      shares: 0,
      welfare: 0,
    );
    const beneficiary = Beneficiary(
      fullName: 'Existing Beneficiary',
      relationship: 'child',
      phone: '',
      allocationPercent: 80,
    );

    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          sessionProvider.overrideWith((ref) async => session),
          memberProvider.overrideWith((ref, id) async => member),
          memberNextOfKinProvider
              .overrideWith((ref, id) async => const <NextOfKin>[]),
          memberBeneficiariesProvider
              .overrideWith((ref, id) async => const [beneficiary]),
          memberDocumentsProvider
              .overrideWith((ref, id) async => const <MemberDocument>[]),
        ],
        child: const MaterialApp(
          home: MemberKycScreen(
            memberId: 'member-contacts',
            memberName: 'Contact Member',
          ),
        ),
      ),
    );
    await tester.pumpAndSettle();

    await tester.scrollUntilVisible(
      find.byKey(const Key('add-next-of-kin')),
      180,
    );
    await tester.tap(find.byKey(const Key('add-next-of-kin')));
    await tester.pumpAndSettle();
    await tester.tap(find.byKey(const Key('save-next-of-kin')));
    await tester.pump();
    expect(find.text('Telephone number is required.'), findsOneWidget);
    expect(find.text('This field is required.'), findsNWidgets(2));

    await tester.tapAt(const Offset(8, 8));
    await tester.pumpAndSettle();
    await tester.scrollUntilVisible(
      find.byKey(const Key('add-beneficiary')),
      180,
    );
    await tester.tap(find.byKey(const Key('add-beneficiary')));
    await tester.pumpAndSettle();
    expect(find.text('20% remains available.'), findsOneWidget);
    await tester.enterText(
      find.byKey(const Key('beneficiary-name')),
      'New Beneficiary',
    );
    await tester.enterText(
      find.byKey(const Key('beneficiary-relationship')),
      'Child',
    );
    await tester.enterText(
      find.byKey(const Key('beneficiary-allocation')),
      '25',
    );
    await tester.tap(find.byKey(const Key('save-beneficiary')));
    await tester.pump();
    expect(find.text('Only 20% remains.'), findsOneWidget);
  });

  testWidgets('fund sources are fixed and cannot be edited', (tester) async {
    const fundType = FundType(
      id: 'fundtype_savings',
      code: 'savings',
      name: 'Savings',
      basis: 'savings',
      description: '',
      system: true,
      active: true,
      displayOrder: 1,
    );
    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          fundTypesProvider.overrideWith((ref) async => [fundType]),
        ],
        child: const MaterialApp(
          home: FundSourcesScreen(canManage: true),
        ),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.text('Savings'), findsOneWidget);
    expect(find.text('SAVINGS · Fixed source'), findsOneWidget);
    expect(find.textContaining('School Fees, Development'), findsOneWidget);
    expect(find.byType(FloatingActionButton), findsNothing);
  });

  testWidgets('chairperson sees pending loan warning and decision action',
      (tester) async {
    const session = StaffSession(
      token: 'token',
      userId: 'chair',
      userName: 'Chairperson',
      email: 'chair@example.com',
      phone: '+256700000001',
      roleNames: ['Chairperson'],
      permissions: ['loans:view', 'loans:approve'],
      saccoName: 'Test SACCO',
      tenantId: 'tenant_test',
    );
    const loan = Loan(
      id: 'loan_pending',
      memberId: 'member_1',
      product: 'Development Loan',
      amount: 500000,
      balance: 0,
      interestRate: 10,
      interestAmount: 50000,
      chargeFee: 0,
      totalPayable: 550000,
      monthlyInstallment: 45833,
      status: 'submitted',
      stage: 'Submitted',
      repayments: 0,
      repaymentTotal: 0,
      scheduledInstallments: 12,
      paidInstallments: 0,
      arrearsInstallments: 0,
      arrearsAmount: 0,
      nextDueDate: '',
      repaymentMonths: 12,
      disbursedAt: '',
      createdAt: '2026-11-11T10:00:00Z',
      purpose: 'Business expansion',
    );
    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          sessionProvider.overrideWith((ref) async => session),
          loanRepaymentsProvider.overrideWith((ref, id) async => []),
          loanExtensionsProvider.overrideWith((ref, id) async => []),
          loanRecoveriesProvider.overrideWith((ref, id) async => []),
        ],
        child: const MaterialApp(home: LoanDetailScreen(loan: loan)),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.text('This loan is awaiting your approval decision.'),
        findsOneWidget);
    expect(find.text('Outstanding balance'), findsOneWidget);
    expect(find.text('Approve or reject loan'), findsOneWidget);

    await tester.tap(find.text('Approve or reject loan'));
    await tester.pumpAndSettle();

    expect(find.text('Loan approval decision'), findsOneWidget);
    expect(find.text('Approve'), findsOneWidget);
    expect(find.text('Reject'), findsOneWidget);
  });

  testWidgets('users screen only builds tabs allowed by permissions',
      (tester) async {
    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          rolesProvider.overrideWith((ref) async => const <AppRole>[]),
        ],
        child: const MaterialApp(
          home: UsersScreen(
            canViewUsers: false,
            canManageUsers: false,
            canViewRoles: true,
            canCreateRoles: false,
          ),
        ),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.text('Roles'), findsNothing);
    expect(find.text('No roles defined.'), findsOneWidget);
    expect(find.text('Staff'), findsNothing);
  });

  testWidgets('user manager can start staff account creation', (tester) async {
    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          usersProvider.overrideWith((ref) async => const <AppUser>[]),
        ],
        child: const MaterialApp(
          home: UsersScreen(
            canViewUsers: true,
            canManageUsers: true,
            canViewRoles: false,
            canCreateRoles: false,
          ),
        ),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.text('Add staff account'), findsOneWidget);
    await tester.tap(find.text('Add staff account'));
    await tester.pumpAndSettle();

    expect(
        find.widgetWithText(AlertDialog, 'Add staff account'), findsOneWidget);
    expect(find.text('Email'), findsWidgets);
    expect(find.text('SMS'), findsOneWidget);
    expect(find.text('Temporary password'), findsNothing);
  });

  testWidgets('role manager can select permissions for a custom role',
      (tester) async {
    const permission = AppPermission(
      id: 'members:view',
      module: 'members',
      action: 'view',
      description: 'View SACCO members.',
    );
    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          rolesProvider.overrideWith((ref) async => const <AppRole>[]),
          permissionsCatalogProvider
              .overrideWith((ref) async => const [permission]),
        ],
        child: const MaterialApp(
          home: UsersScreen(
            canViewUsers: false,
            canManageUsers: false,
            canViewRoles: true,
            canCreateRoles: true,
          ),
        ),
      ),
    );
    await tester.pumpAndSettle();

    await tester.tap(find.text('Create custom role'));
    await tester.pumpAndSettle();

    expect(find.text('Role name'), findsOneWidget);
    expect(find.text('members'), findsOneWidget);
    expect(find.text('Create role'), findsOneWidget);
  });

  testWidgets('role manager can edit a custom role', (tester) async {
    const permission = AppPermission(
      id: 'members:view',
      module: 'members',
      action: 'view',
      description: 'View members',
    );
    const role = AppRole(
      id: 'role_reviewer',
      name: 'Member Reviewer',
      protectedRole: false,
      permissionIds: ['members:view'],
    );
    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          rolesProvider.overrideWith((ref) async => const [role]),
          permissionsCatalogProvider
              .overrideWith((ref) async => const [permission]),
        ],
        child: const MaterialApp(
          home: UsersScreen(
            canViewUsers: false,
            canManageUsers: false,
            canViewRoles: true,
            canCreateRoles: true,
          ),
        ),
      ),
    );
    await tester.pumpAndSettle();

    await tester.tap(find.text('Member Reviewer'));
    await tester.pumpAndSettle();

    expect(find.text('Edit custom role'), findsOneWidget);
    expect(find.text('Save changes'), findsOneWidget);
    expect(find.byType(Checkbox), findsWidgets);
  });

  testWidgets('branch manager can open branch creation form', (tester) async {
    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          branchesProvider.overrideWith((ref) async => const <Branch>[]),
          usersProvider.overrideWith((ref) async => const <AppUser>[]),
        ],
        child: const MaterialApp(home: BranchesScreen(canManage: true)),
      ),
    );
    await tester.pumpAndSettle();

    await tester.tap(find.text('Add branch'));
    await tester.pumpAndSettle();

    expect(find.text('Branch code'), findsOneWidget);
    expect(find.text('Branch name'), findsOneWidget);
    expect(find.text('Create branch'), findsOneWidget);
  });

  testWidgets('branch manager can edit and deactivate a branch',
      (tester) async {
    const branch = Branch(
      id: 'branch_kla',
      code: 'KLA',
      name: 'Kampala Branch',
      address: 'Kampala',
      managerUserId: '',
      status: 'active',
    );
    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          branchesProvider.overrideWith((ref) async => const [branch]),
          usersProvider.overrideWith((ref) async => const <AppUser>[]),
        ],
        child: const MaterialApp(home: BranchesScreen(canManage: true)),
      ),
    );
    await tester.pumpAndSettle();

    await tester.tap(find.text('Kampala Branch'));
    await tester.pumpAndSettle();

    expect(find.text('Edit branch'), findsOneWidget);
    expect(find.text('Status'), findsOneWidget);
    expect(find.text('Save changes'), findsOneWidget);
  });

  testWidgets('treasurer can open cash loan repayment capture', (tester) async {
    const cashBook = CashBook(
      cashOnHand: 0,
      totalIn: 0,
      totalOut: 0,
      entries: [],
    );
    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          cashBookProvider.overrideWith((ref) async => cashBook),
        ],
        child: const MaterialApp(
          home: CashBookScreen(canManage: true),
        ),
      ),
    );
    await tester.pumpAndSettle();

    await tester.tap(find.text('Record'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Loan repayment'));
    await tester.pumpAndSettle();

    expect(find.text('Tap to search & select a member'), findsOneWidget);
    expect(find.text('Receipt reference (optional)'), findsOneWidget);
    expect(find.text('Post repayment'), findsOneWidget);

    await tester.tap(find.text('Post repayment'));
    await tester.pump();

    expect(
      find.text('Complete the highlighted repayment fields before posting.'),
      findsOneWidget,
    );
  });

  testWidgets('cash movement keeps validation feedback inside the form',
      (tester) async {
    const cashBook = CashBook(
      cashOnHand: 0,
      totalIn: 0,
      totalOut: 0,
      entries: [],
    );
    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          cashBookProvider.overrideWith((ref) async => cashBook),
        ],
        child: const MaterialApp(
          home: CashBookScreen(canManage: true),
        ),
      ),
    );
    await tester.pumpAndSettle();

    await tester.tap(find.text('Record'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Cash movement'));
    await tester.pumpAndSettle();
    await tester.ensureVisible(find.text('Record entry'));
    await tester.tap(find.text('Record entry'));
    await tester.pump();

    expect(
      find.text('Complete the highlighted cash fields before posting.'),
      findsOneWidget,
    );
  });

  testWidgets('regulatory report shows compliance snapshot and file exports',
      (tester) async {
    final report = RegulatoryReport.fromJson({
      'generatedAt': '2026-11-11T10:00:00Z',
      'period': '2026-11',
      'consolidated': {
        'tenantName': 'Test SACCO',
        'memberCount': 10,
        'activeMembers': 9,
        'savings': 1000000,
        'shares': 500000,
        'welfare': 100000,
        'loanPortfolio': 750000,
        'activeLoans': 3,
        'loansAtRisk': 250000,
        'parPercent': 33,
        'expenseTotal': 50000,
        'assetCost': 200000,
        'assetNetBookValue': 180000,
        'journalEntries': 20,
        'unbalancedJournalEntries': 0,
        'reconciliationExceptions': 2,
        'openComplaints': 1,
        'openResolutions': 1,
        'complianceStatus': 'review',
        'dataProtectionEvidence': {
          'privacyRequests': 2,
          'openPrivacyRequests': 1,
          'completedPrivacyRequests': 1,
          'kycDocuments': 10,
          'kycDocumentsReviewDue': 2,
          'kycDocumentsDisposed': 1,
          'kycStorageActions': 1,
          'evidenceStatus': 'review',
        },
      },
    });
    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          regulatoryReportProvider.overrideWith((ref) async => report),
        ],
        child: const MaterialApp(home: RegulatoryReportScreen()),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.text('Regulatory snapshot'), findsOneWidget);
    expect(find.text('2026-11'), findsOneWidget);
    expect(find.text('Export A4 PDF'), findsOneWidget);
    expect(find.text('Export Excel (.xlsx)'), findsOneWidget);
    expect(find.text('Review'), findsWidgets);
    await tester.scrollUntilVisible(
      find.text('33%'),
      300,
      scrollable: find.byType(Scrollable).first,
    );
    expect(find.text('33%'), findsOneWidget);
  });
}
