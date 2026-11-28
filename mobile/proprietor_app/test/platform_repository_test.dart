import 'package:dio/dio.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:tereka_proprietor_app/src/api_client.dart';
import 'package:tereka_proprietor_app/src/platform_repository.dart';
import 'package:tereka_proprietor_app/src/session_store.dart';

void main() {
  test('recovers missing official assignments from matching members', () async {
    final api = _OfficialApiClient(
      members: const [
        {'id': 'member-chair', 'name': 'Jane Chair'},
        {'id': 'member-vice-chair', 'name': 'James Vice Chair'},
        {'id': 'member-treasurer', 'name': 'John Treasurer'},
        {'id': 'member-secretary', 'name': 'Joan Secretary'},
      ],
    );
    final repository = PlatformRepository(api);

    await repository.ensureOfficialAssignments('tenant-new', _officials);

    expect(api.assignments, {
      'chairperson': 'member-chair',
      'vice-chairperson': 'member-vice-chair',
      'treasurer': 'member-treasurer',
      'secretary': 'member-secretary',
    });
  });

  test('reports offices that cannot be matched to member records', () async {
    final repository = PlatformRepository(
      _OfficialApiClient(members: const []),
    );

    await expectLater(
      repository.ensureOfficialAssignments('tenant-new', _officials),
      throwsA(
        isA<OfficialAssignmentException>().having(
          (error) => error.missingOffices,
          'missing offices',
          containsAll([
            'chairperson',
            'vice-chairperson',
            'treasurer',
            'secretary',
          ]),
        ),
      ),
    );
  });

  test('resends an official invitation through the selected channel', () async {
    final api = _OfficialApiClient(members: const []);
    final repository = PlatformRepository(api);

    await repository.resendOfficialInvitation(
      memberId: 'member-treasurer',
      office: 'treasurer',
      deliveryChannel: 'sms',
    );

    expect(api.lastPostPath, '/users/official-staff-access/resend');
    expect(api.lastPostBody, {
      'memberId': 'member-treasurer',
      'office': 'treasurer',
      'deliveryChannel': 'sms',
    });
  });

  test('onboards all officials for an existing staffless SACCO', () async {
    final api = _OfficialApiClient(members: const []);
    final repository = PlatformRepository(api);

    final officials = await repository.onboardTenantOfficials(
      'tenant-empty',
      const [
        {
          'office': 'chairperson',
          'fullName': 'Jane Chair',
          'email': 'jane@example.com',
          'phone': '+256700000001',
          'deliveryChannel': 'email',
        },
      ],
    );

    expect(api.lastPostPath, '/tenants/tenant-empty/officials/onboard');
    expect(api.lastPostBody?['officials'], isA<List<dynamic>>());
    expect(officials.single.office, 'chairperson');
    expect(officials.single.staffAccessGranted, isTrue);
  });

  test('updates SMS supply cost, selling rate and warning together', () async {
    final api = _OfficialApiClient(members: const []);
    final repository = PlatformRepository(api);

    final summary = await repository.updateSmsInventorySettings(
      providerUnitCost: 35,
      saccoSellingRate: 45,
      lowStockThreshold: 100,
    );

    expect(api.lastPatchPath, '/platform-billing/sms-inventory/settings');
    expect(api.lastPatchBody, {
      'providerUnitCost': 35,
      'saccoSellingRate': 45,
      'lowStockThreshold': 100,
    });
    expect(summary.providerAvailableCredits, 684);
  });

  test('loads active members and records their cash SMS payment', () async {
    final api = _OfficialApiClient(
      members: const [
        {'id': 'member-1', 'name': 'Prossy Member'},
      ],
    );
    final repository = PlatformRepository(api);

    final members = await repository.activeMemberNames('tenant-green');
    await repository.recordMemberSmsCashPayment(
      tenantId: 'tenant-green',
      memberId: members.single.id,
      smsCount: 20,
      reference: 'CASH-1001',
    );

    expect(api.lastGetListPath, '/members/names');
    expect(api.lastGetListQuery, {
      'tenantId': 'tenant-green',
      'activeOnly': true,
    });
    expect(
      api.lastPostPath,
      '/platform-billing/member-sms-wallets/tenant-green/member-1/cash-payments',
    );
    expect(api.lastPostBody, {'smsCount': 20, 'reference': 'CASH-1001'});
  });

  test('loads and saves Pesapal proprietor wallet settings', () async {
    final api = _OfficialApiClient(members: const []);
    final repository = PlatformRepository(api);

    await repository.proprietorWalletSettings();
    await repository.updateProprietorWalletSettings(
      environment: 'sandbox',
      merchantName: 'Tereka Online',
      consumerKey: 'key',
      consumerSecret: 'secret',
      ipnId: 'e32182ca-0983-4fa0-91bc-c3bb813ba750',
      ipnUrl: 'https://api.example.com/pesapal/ipn',
      callbackUrl: 'https://api.example.com/pesapal/callback',
      enabled: false,
    );

    expect(api.lastGetPath, '/platform-billing/proprietor-wallet/settings');
    expect(api.lastPutPath, '/platform-billing/proprietor-wallet/settings');
    expect(api.lastPutBody, {
      'environment': 'sandbox',
      'merchantName': 'Tereka Online',
      'consumerKey': 'key',
      'consumerSecret': 'secret',
      'ipnId': 'e32182ca-0983-4fa0-91bc-c3bb813ba750',
      'ipnUrl': 'https://api.example.com/pesapal/ipn',
      'callbackUrl': 'https://api.example.com/pesapal/callback',
      'enabled': false,
    });
  });

  test('records Pesapal merchant KYC evidence separately', () async {
    final api = _OfficialApiClient(members: const []);
    final repository = PlatformRepository(api);

    final settings = await repository.updateProprietorMerchantKyc(
      status: 'approved',
      reference: 'PESAPAL-KYC-4281',
      note: 'Approved in merchant portal.',
    );

    expect(
      api.lastPatchPath,
      '/platform-billing/proprietor-wallet/settings/merchant-kyc',
    );
    expect(api.lastPatchBody, {
      'status': 'approved',
      'reference': 'PESAPAL-KYC-4281',
      'note': 'Approved in merchant portal.',
    });
    expect(settings.merchantKycApproved, isTrue);
  });

  test('grants complimentary access to a SACCO and member', () async {
    final api = _OfficialApiClient(members: const []);
    final repository = PlatformRepository(api);

    await repository.grantSaccoComplimentaryAccess(
      subscriptionId: 'subscription-1',
      days: 30,
      reason: 'Customer care month',
    );

    expect(
      api.lastPostPath,
      '/platform-billing/complimentary-access/saccos/subscription-1',
    );
    expect(api.lastPostBody, {'days': 30, 'reason': 'Customer care month'});

    await repository.grantMemberComplimentaryAccess(
      memberId: 'member-1',
      days: 14,
      reason: 'Service recovery',
    );

    expect(
      api.lastPostPath,
      '/platform-billing/complimentary-access/members/member-1',
    );
    expect(api.lastPostBody, {'days': 14, 'reason': 'Service recovery'});
  });

  test('loads platform SACCO KYC summaries', () async {
    final api = _OfficialApiClient(members: const []);
    final summaries = await PlatformRepository(api).platformKycSaccos();

    expect(api.lastGetListPath, '/platform-kyc/saccos');
    expect(summaries.single.name, 'One SACCO');
    expect(summaries.single.verifiedMembers, 3);
    expect(summaries.single.officialsAssigned, 4);
  });
}

const _officials = [
  {'office': 'chairperson', 'fullName': ' Jane   Chair '},
  {'office': 'vice-chairperson', 'fullName': 'James Vice Chair'},
  {'office': 'treasurer', 'fullName': 'John Treasurer'},
  {'office': 'secretary', 'fullName': 'Joan Secretary'},
];

class _OfficialApiClient extends ApiClient {
  _OfficialApiClient({required this.members})
    : super(SessionStore(), dio: Dio());

  final List<Map<String, dynamic>> members;
  final Map<String, String> assignments = {};
  String? lastPostPath;
  Map<String, dynamic>? lastPostBody;
  String? lastPatchPath;
  Map<String, dynamic>? lastPatchBody;
  String? lastGetListPath;
  Map<String, dynamic>? lastGetListQuery;
  String? lastGetPath;
  String? lastPutPath;
  Map<String, dynamic>? lastPutBody;

  @override
  Future<Map<String, dynamic>> get(
    String path, {
    Map<String, dynamic>? query,
  }) async {
    lastGetPath = path;
    return _walletSettings;
  }

  @override
  Future<List<Map<String, dynamic>>> getList(
    String path, {
    Map<String, dynamic>? query,
  }) async {
    lastGetListPath = path;
    lastGetListQuery = query;
    if (path == '/members/names') return members;
    if (path == '/platform-kyc/saccos') {
      return const [
        {
          'tenantId': 'tenant_one',
          'saccoCode': 'ONE',
          'name': 'One SACCO',
          'lifecycleStatus': 'active',
          'registrationNo': 'REG-1',
          'district': 'Wakiso',
          'country': 'Uganda',
          'kycStatus': 'pending_review',
          'officialsAssigned': 4,
          'officialsRequired': 4,
          'totalMembers': 5,
          'verifiedMembers': 3,
          'pendingMembers': 2,
          'rejectedMembers': 0,
          'expiredMembers': 0,
          'missingGroupEvidence': [],
        },
      ];
    }
    if (path.endsWith('/officials')) {
      return ['chairperson', 'vice-chairperson', 'treasurer', 'secretary']
          .map(
            (office) => {
              'office': office,
              'memberId': assignments[office] ?? '',
              'membershipNo': assignments[office] == null ? '' : 'NEW-0001',
              'fullName': members
                  .where((member) => member['id'] == assignments[office])
                  .map((member) => member['name'])
                  .firstOrNull,
              'validMember': assignments[office] != null,
            },
          )
          .toList();
    }
    return const [];
  }

  @override
  Future<Map<String, dynamic>> patch(
    String path,
    Map<String, dynamic> body,
  ) async {
    lastPatchPath = path;
    lastPatchBody = body;
    if (path == '/platform-billing/sms-inventory/settings') {
      return {
        'provider': 'afrosms',
        'providerStatus': 'ready',
        'providerBalance': 23955,
        'providerUnitCost': body['providerUnitCost'],
        'saccoSellingRate': body['saccoSellingRate'],
        'providerAvailableCredits': 684,
        'saccoCreditsOutstanding': 0,
        'memberCreditsOutstanding': 0,
        'totalCreditsOutstanding': 0,
        'reserveCredits': 684,
        'lowStockThreshold': body['lowStockThreshold'],
        'grossMarginPerSms': 10,
        'grossMarginPercent': 28.57,
        'totalCreditsSold': 0,
        'totalSalesRevenue': 0,
        'suggestedTopUpAmount': 0,
        'alertLevel': 'ok',
        'alertCode': 'SMS_INVENTORY_HEALTHY',
        'alertMessage': 'SMS inventory is healthy.',
      };
    }
    if (path == '/platform-billing/proprietor-wallet/settings/merchant-kyc') {
      return {
        ..._walletSettings,
        'merchantKycStatus': body['status'],
        'merchantKycReference': body['reference'],
        'merchantKycNote': body['note'],
        'merchantKycReviewedAt': '2026-11-21T08:00:00Z',
        'merchantKycApproved': body['status'] == 'approved',
      };
    }
    assignments[path.split('/').last] = '${body['memberId']}';
    return const {};
  }

  @override
  Future<Map<String, dynamic>> post(
    String path,
    Map<String, dynamic> body,
  ) async {
    lastPostPath = path;
    lastPostBody = body;
    return const {'deliveryStatus': 'sent'};
  }

  @override
  Future<List<Map<String, dynamic>>> postList(
    String path,
    Map<String, dynamic> body,
  ) async {
    lastPostPath = path;
    lastPostBody = body;
    return const [
      {
        'office': 'chairperson',
        'memberId': 'member-chair',
        'membershipNo': 'EMPTY-0001',
        'fullName': 'Jane Chair',
        'email': 'jane@example.com',
        'phone': '+256700000001',
        'staffAccessGranted': true,
        'validMember': true,
      },
    ];
  }

  @override
  Future<Map<String, dynamic>> put(
    String path,
    Map<String, dynamic> body,
  ) async {
    lastPutPath = path;
    lastPutBody = body;
    return {..._walletSettings, ...body};
  }
}

const _walletSettings = <String, dynamic>{
  'provider': 'pesapal',
  'collectionPolicy': 'PESAPAL_ONLY',
  'environment': 'sandbox',
  'baseUrl': 'https://cybqa.pesapal.com/pesapalv3',
  'currency': 'UGX',
  'merchantName': '',
  'consumerKeyConfigured': false,
  'consumerSecretConfigured': false,
  'ipnId': '',
  'ipnUrl': '',
  'callbackUrl': '',
  'merchantKycStatus': 'not_submitted',
  'merchantKycReference': '',
  'merchantKycNote': '',
  'merchantKycReviewedAt': '',
  'merchantKycApproved': false,
  'enabled': false,
  'ready': false,
  'missingSettings': ['merchant name', 'consumer key'],
};
