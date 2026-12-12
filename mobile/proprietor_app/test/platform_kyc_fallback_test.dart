import 'package:dio/dio.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:tereka_proprietor_app/src/api_client.dart';
import 'package:tereka_proprietor_app/src/models.dart';
import 'package:tereka_proprietor_app/src/platform_repository.dart';
import 'package:tereka_proprietor_app/src/session_store.dart';

void main() {
  test('aggregates SACCO KYC from legacy production endpoints', () async {
    final summaries = await PlatformRepository(
      _LegacyKycApiClient(),
    ).platformKycSaccos();

    final summary = summaries.single;
    expect(summary.tenantId, 'tenant-one');
    expect(summary.name, 'One SACCO');
    expect(summary.officialsAssigned, 4);
    expect(summary.totalMembers, 3);
    expect(summary.verifiedMembers, 1);
    expect(summary.pendingMembers, 1);
    expect(summary.rejectedMembers, 1);
    expect(summary.kycStatus, 'attention_required');
    expect(summary.registrationCertificatePresent, isTrue);
    expect(summary.bylawsPresent, isTrue);
    expect(summary.leadersWithContact, 2);
    expect(summary.bankConfirmationDocumentPresent, isTrue);
    expect(summary.bankAccountInGroupName, isTrue);
    expect(summary.missingGroupEvidence, [
      'Leader active telephone: vice-chairperson',
      'Leader active telephone: secretary',
      'Member identity or contact evidence',
    ]);
  });

  test('loads legacy members when the platform KYC route is absent', () async {
    final page = await PlatformRepository(
      _LegacyKycApiClient(),
    ).platformKycMembers(tenantId: 'tenant-one', search: 'Grace');

    expect(page.total, 3);
    expect(page.items.first.memberId, 'member-1');
    expect(page.items.first.memberStatus, 'active');
    expect(page.items.first.kycStatus, 'verified');
    expect(page.items.first.identityDocumentPresent, isTrue);
    expect(page.items.first.contactPresent, isTrue);
  });

  test(
    'uses legacy KYC when production maps the missing route to 500',
    () async {
      final summaries = await PlatformRepository(
        _LegacyKycApiClient(platformStatusCode: 500),
      ).platformKycSaccos();

      expect(summaries.single.name, 'One SACCO');
    },
  );

  test('does not hide authorization failures behind the legacy fallback', () {
    final repository = PlatformRepository(
      _LegacyKycApiClient(platformStatusCode: 403),
    );

    expect(
      repository.platformKycSaccos(),
      throwsA(
        isA<ApiException>().having(
          (error) => error.statusCode,
          'status code',
          403,
        ),
      ),
    );
  });
}

class _LegacyKycApiClient extends ApiClient {
  _LegacyKycApiClient({this.platformStatusCode = 404})
    : super(SessionStore(), dio: Dio());

  final int platformStatusCode;

  static const _members = [
    {
      'id': 'member-1',
      'membershipNo': 'ONE-0001',
      'fullName': 'Grace Verified',
      'memberType': 'individual',
      'status': 'active',
      'kycStatus': 'verified',
      'nationalId': 'CM******01',
      'phone': '+25670****001',
      'joiningDate': '2026-01-10',
    },
    {
      'id': 'member-2',
      'membershipNo': 'ONE-0002',
      'fullName': 'Peter Pending',
      'memberType': 'individual',
      'status': 'active',
      'kycStatus': 'pending',
      'nationalId': '',
      'email': 'p***@example.com',
      'joiningDate': '2026-02-10',
    },
    {
      'id': 'member-3',
      'membershipNo': 'ONE-0003',
      'fullName': 'Ruth Rejected',
      'memberType': 'individual',
      'status': 'active',
      'kycStatus': 'rejected',
      'nationalId': 'CM******03',
      'phone': '+25670****003',
      'joiningDate': '2026-03-10',
    },
  ];

  @override
  Future<List<Map<String, dynamic>>> getList(
    String path, {
    Map<String, dynamic>? query,
  }) async {
    if (path == '/platform-kyc/saccos') {
      throw ApiException(
        'Request failed ($platformStatusCode).',
        platformStatusCode,
      );
    }
    if (path == '/tenants/tenant-one/officials') {
      return const [
        {
          'office': 'chairperson',
          'memberId': 'member-1',
          'validMember': true,
          'phone': '+256700000001',
        },
        {
          'office': 'vice-chairperson',
          'memberId': 'member-2',
          'validMember': true,
        },
        {
          'office': 'secretary',
          'memberId': 'member-3',
          'validMember': true,
          'email': 'secretary@example.com',
        },
        {
          'office': 'treasurer',
          'memberId': 'member-4',
          'validMember': true,
          'phone': '+256700000004',
        },
      ];
    }
    if (path == '/sacco-payment-accounts') {
      return const [
        {
          'id': 'bank-1',
          'channel': 'bank',
          'accountName': 'One SACCO',
          'accountNumber': '0012345',
          'bankName': 'Example Bank',
          'active': true,
          'verificationStatus': 'confirmed',
          'bankDocumentPresent': true,
          'bankDocumentOriginalName': 'bank-confirmation.jpg',
        },
      ];
    }
    if (path == '/tenant-kyc-documents') {
      return const [
        {
          'id': 'document-registration',
          'tenantId': 'tenant-one',
          'documentType': 'registration_certificate',
          'originalName': 'registration.jpg',
          'contentType': 'image/jpeg',
          'verificationStatus': 'verified',
        },
        {
          'id': 'document-bylaws',
          'tenantId': 'tenant-one',
          'documentType': 'bylaws',
          'originalName': 'bylaws.jpg',
          'contentType': 'image/jpeg',
          'verificationStatus': 'verified',
        },
      ];
    }
    return const [];
  }

  @override
  Future<Map<String, dynamic>> get(
    String path, {
    Map<String, dynamic>? query,
  }) async {
    if (path == '/tenants/tenant-one') {
      return const {
        'id': 'tenant-one',
        'name': 'One SACCO',
        'abbreviation': 'ONE',
        'status': 'active',
        'registrationNo': 'REG-ONE',
        'district': 'Wakiso',
        'country': 'Uganda',
      };
    }
    return const {};
  }

  @override
  Future<PageResult<Map<String, dynamic>>> getPage(
    String path, {
    int page = 0,
    int size = 30,
    Map<String, dynamic>? query,
  }) async {
    if (path.startsWith('/platform-kyc/')) {
      throw ApiException(
        'Request failed ($platformStatusCode).',
        platformStatusCode,
      );
    }
    if (path == '/tenants/fleet') {
      return PageResult(
        const [
          {
            'id': 'tenant-one',
            'saccoCode': 'ONE',
            'name': 'One SACCO',
            'status': 'active',
            'district': 'Wakiso',
            'country': 'Uganda',
            'setupMissing': ['Vice Chairperson assignment'],
          },
        ],
        0,
        1,
        1,
      );
    }
    if (path == '/members') {
      return PageResult(_members, 0, 1, _members.length);
    }
    return PageResult(const [], 0, 0, 0);
  }
}
