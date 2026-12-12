import 'api_client.dart';
import 'models.dart';

class PlatformRepository {
  const PlatformRepository(this._api);
  final ApiClient _api;

  Future<PlatformRevenueReport> revenueDeposits() async =>
      PlatformRevenueReport.fromJson(
        await _api.get('/platform-reports/revenue-deposits'),
      );

  Future<List<PlatformFundDepositLine>> saccoFundDeposits() async =>
      (await _api.getList(
        '/platform-reports/sacco-fund-deposits',
      )).map(PlatformFundDepositLine.fromJson).toList();

  Future<List<SaccoKycSummary>> platformKycSaccos() async {
    try {
      return (await _api.getList(
        '/platform-kyc/saccos',
      )).map(SaccoKycSummary.fromJson).toList();
    } on ApiException catch (error) {
      if (!_endpointUnavailable(error)) rethrow;
      return _legacyPlatformKycSaccos();
    }
  }

  Future<PageResult<PlatformMemberKycItem>> platformKycMembers({
    required String tenantId,
    String search = '',
    int page = 0,
  }) async {
    PageResult<Map<String, dynamic>> result;
    try {
      result = await _api.getPage(
        '/platform-kyc/saccos/$tenantId/members',
        page: page,
        size: 30,
        query: {'search': search.isEmpty ? null : search},
      );
    } on ApiException catch (error) {
      if (!_endpointUnavailable(error)) rethrow;
      result = await _api.getPage(
        '/members',
        page: page,
        size: 30,
        query: {'tenantId': tenantId, 'search': search.isEmpty ? null : search},
      );
    }
    return PageResult(
      result.items.map(PlatformMemberKycItem.fromJson).toList(),
      result.page,
      result.totalPages,
      result.total,
    );
  }

  Future<List<TenantKycDocumentItem>> tenantKycDocuments(
    String tenantId,
  ) async => (await _api.getList(
    '/tenant-kyc-documents',
    query: {'tenantId': tenantId},
  )).map(TenantKycDocumentItem.fromJson).toList();

  Future<TenantKycDocumentItem> reviewTenantKycDocument({
    required String tenantId,
    required String documentId,
    required String status,
    String reason = '',
  }) async => TenantKycDocumentItem.fromJson(
    await _api.patch(
      '/tenant-kyc-documents/$documentId/verification?tenantId=$tenantId',
      {'status': status, 'reason': reason.trim()},
    ),
  );

  Future<DocumentBytes> tenantKycDocumentContent({
    required String tenantId,
    required String documentId,
  }) => _api.getBytes(
    '/tenant-kyc-documents/$documentId/content?tenantId=$tenantId',
  );

  bool _endpointUnavailable(ApiException error) =>
      const {404, 405, 500}.contains(error.statusCode);

  Future<List<SaccoKycSummary>> _legacyPlatformKycSaccos() async {
    final fleet = await fleetReportRows();
    final summaries = <SaccoKycSummary>[];
    for (final tenant in fleet) {
      summaries.add(await _legacySaccoKycSummary(tenant));
    }
    return summaries;
  }

  Future<SaccoKycSummary> _legacySaccoKycSummary(TenantFleetItem fleet) async {
    final tenant = TenantLifecycleDetail.fromJson(
      await _api.get('/tenants/${fleet.id}'),
    );
    final officials = (await _api.getList(
      '/tenants/${fleet.id}/officials',
    )).map(SaccoOfficialItem.fromJson).toList();
    final bankAccounts =
        (await _api.getList(
          '/sacco-payment-accounts',
          query: {'tenantId': fleet.id},
        )).map(SaccoPaymentAccountItem.fromJson).where((account) {
          return account.active && account.channel == 'bank';
        }).toList();
    final organizationDocuments = await _legacyOrganizationDocuments(fleet.id);
    final members = await _allLegacyKycMembers(fleet.id);
    final assignedOfficials = officials
        .where(
          (official) => official.validMember && official.memberId.isNotEmpty,
        )
        .toList();
    final leadersWithContact = assignedOfficials
        .where((official) => _hasActiveUgandanMobile(official.phone))
        .length;
    final confirmedBankAccounts = bankAccounts.where(
      (account) =>
          account.verificationStatus == 'confirmed' &&
          account.bankDocumentPresent,
    );
    final registrationCertificatePresent = organizationDocuments.any(
      (document) =>
          document.documentType == 'registration_certificate' &&
          document.verificationStatus == 'verified' &&
          !document.expired,
    );
    final bylawsPresent = organizationDocuments.any(
      (document) =>
          document.documentType == 'bylaws' &&
          document.verificationStatus == 'verified' &&
          !document.expired,
    );
    final bankConfirmationDocumentPresent = confirmedBankAccounts.isNotEmpty;
    final bankAccountInGroupName = confirmedBankAccounts.any(
      (account) => _sameKycName(account.accountName, tenant.name),
    );
    final missing = <String>[
      if (!registrationCertificatePresent) 'Verified registration certificate',
      if (!bylawsPresent) 'Verified SACCO bylaws',
      for (final office in const [
        'chairperson',
        'vice-chairperson',
        'secretary',
        'treasurer',
      ])
        if (!assignedOfficials.any((official) => official.office == office))
          'Group leader: $office'
        else if (!assignedOfficials.any(
          (official) =>
              official.office == office &&
              _hasActiveUgandanMobile(official.phone),
        ))
          'Leader active telephone: $office',
      if (!bankConfirmationDocumentPresent)
        'Confirmed bank confirmation document'
      else if (!bankAccountInGroupName)
        'Confirmed bank account in the SACCO name',
      if (members.any((member) => member.missingEvidence.isNotEmpty))
        'Member identity or contact evidence',
    ];
    int count(String status) =>
        members.where((member) => member.kycStatus == status).length;
    final verified = members
        .where(
          (member) =>
              member.kycStatus == 'verified' && member.missingEvidence.isEmpty,
        )
        .length;
    final rejected = count('rejected');
    final expired = count('expired');
    final pending = members.length - verified - rejected - expired;
    final kycStatus = missing.isNotEmpty || rejected > 0 || expired > 0
        ? 'attention_required'
        : members.isEmpty || pending > 0
        ? 'pending_review'
        : 'verified';
    return SaccoKycSummary(
      tenantId: fleet.id,
      saccoCode: fleet.code,
      name: fleet.name,
      lifecycleStatus: fleet.status,
      registrationNo: tenant.registrationNo,
      district: tenant.district,
      country: tenant.country,
      kycStatus: kycStatus,
      officialsAssigned: assignedOfficials.length.clamp(0, 4),
      officialsRequired: 4,
      leadersWithContact: leadersWithContact.clamp(0, 4),
      registrationCertificatePresent: registrationCertificatePresent,
      bylawsPresent: bylawsPresent,
      bankAccountPresent: bankAccounts.isNotEmpty,
      bankConfirmationDocumentPresent: bankConfirmationDocumentPresent,
      bankAccountInGroupName: bankAccountInGroupName,
      totalMembers: members.length,
      verifiedMembers: verified,
      pendingMembers: pending,
      rejectedMembers: rejected,
      expiredMembers: expired,
      missingGroupEvidence: missing,
    );
  }

  Future<List<TenantKycDocumentItem>> _legacyOrganizationDocuments(
    String tenantId,
  ) async {
    try {
      return (await _api.getList(
        '/tenant-kyc-documents',
        query: {'tenantId': tenantId},
      )).map(TenantKycDocumentItem.fromJson).toList();
    } on ApiException catch (error) {
      if (_endpointUnavailable(error)) return const [];
      rethrow;
    }
  }

  bool _sameKycName(String left, String right) =>
      left.toLowerCase().replaceAll(RegExp('[^a-z0-9]'), '') ==
      right.toLowerCase().replaceAll(RegExp('[^a-z0-9]'), '');

  bool _hasActiveUgandanMobile(String value) {
    final compact = value.replaceAll(RegExp(r'[()\s-]'), '');
    return RegExp(r'^(?:\+256|256|0)7\d{8}$').hasMatch(compact);
  }

  Future<List<PlatformMemberKycItem>> _allLegacyKycMembers(
    String tenantId,
  ) async {
    Future<PageResult<Map<String, dynamic>>> load(int page) => _api.getPage(
      '/members',
      page: page,
      size: 100,
      query: {'tenantId': tenantId},
    );
    final first = await load(0);
    final rows = [...first.items];
    for (var page = 1; page < first.totalPages; page++) {
      rows.addAll((await load(page)).items);
    }
    return rows.map(PlatformMemberKycItem.fromJson).toList();
  }

  Future<FleetSummary> summary() async =>
      FleetSummary.fromJson(await _api.get('/tenants/fleet/summary'));

  Future<PageResult<TenantFleetItem>> tenants({
    String search = '',
    String status = '',
    String district = '',
    String health = '',
    String accountManager = '',
    int page = 0,
  }) async {
    final result = await _api.getPage(
      '/tenants/fleet',
      page: page,
      size: 100,
      query: {
        'search': search.isEmpty ? null : search,
        'status': status.isEmpty ? null : status,
        'district': district.isEmpty ? null : district,
        'health': health.isEmpty ? null : health,
        'accountManager': accountManager.isEmpty ? null : accountManager,
      },
    );
    return PageResult(
      result.items.map(TenantFleetItem.fromJson).toList(),
      result.page,
      result.totalPages,
      result.total,
    );
  }

  Future<List<TenantFleetItem>> fleetReportRows({
    String search = '',
    String status = '',
    String district = '',
    String health = '',
    String accountManager = '',
  }) async {
    Future<PageResult<TenantFleetItem>> load(int page) => tenants(
      search: search,
      status: status,
      district: district,
      health: health,
      accountManager: accountManager,
      page: page,
    );
    final first = await load(0);
    final rows = [...first.items];
    for (var page = 1; page < first.totalPages; page++) {
      rows.addAll((await load(page)).items);
    }
    return rows;
  }

  Future<Map<String, dynamic>> createTenant(Map<String, dynamic> body) =>
      _api.post('/tenants', body);

  Future<List<SaccoOfficialItem>> onboardTenantOfficials(
    String tenantId,
    List<Map<String, String>> officials,
  ) async => (await _api.postList('/tenants/$tenantId/officials/onboard', {
    'officials': officials,
  })).map(SaccoOfficialItem.fromJson).toList();

  Future<void> ensureOfficialAssignments(
    String tenantId,
    List<Map<String, String>> expectedOfficials,
  ) async {
    var officials = (await _api.getList(
      '/tenants/$tenantId/officials',
    )).map(SaccoOfficialItem.fromJson).toList();
    final assignedOffices = {
      for (final official in officials)
        if (official.validMember && official.memberId.isNotEmpty)
          official.office,
    };
    if (assignedOffices.length == expectedOfficials.length) return;

    final members = (await _api.getList(
      '/members/names',
      query: {'tenantId': tenantId},
    )).map(MemberNameItem.fromJson).toList();
    for (final expected in expectedOfficials) {
      final office = stringValue(expected['office']).trim().toLowerCase();
      if (office.isEmpty || assignedOffices.contains(office)) continue;
      final expectedName = _normalizedName(expected['fullName']);
      final matchingMembers = members
          .where((member) => _normalizedName(member.name) == expectedName)
          .toList();
      if (matchingMembers.length == 1) {
        await assignOfficial(tenantId, office, matchingMembers.single.id);
      }
    }

    officials = (await _api.getList(
      '/tenants/$tenantId/officials',
    )).map(SaccoOfficialItem.fromJson).toList();
    final missingOffices = expectedOfficials
        .map((official) => stringValue(official['office']).trim().toLowerCase())
        .where(
          (office) => !officials.any(
            (official) =>
                official.office == office &&
                official.validMember &&
                official.memberId.isNotEmpty,
          ),
        )
        .toList();
    if (missingOffices.isNotEmpty) {
      throw OfficialAssignmentException(missingOffices);
    }
  }

  Future<void> createAdministrator({
    required String tenantId,
    required String name,
    required String email,
    required String phone,
    required String deliveryChannel,
  }) async {
    final user = await _api.post('/users', {
      'tenantId': tenantId,
      'fullName': name,
      'email': email,
      'phone': phone,
      'deliveryChannel': deliveryChannel,
    });
    final roles = await _api.getList('/roles');
    final chairpersonRole = roles.cast<Map<String, dynamic>?>().firstWhere(
      (role) =>
          stringValue(role?['tenantId']) == tenantId &&
          stringValue(role?['name']).toLowerCase() == 'chairperson',
      orElse: () => null,
    );
    if (chairpersonRole != null) {
      await _api.put('/users/${stringValue(user['id'])}/roles', {
        'roleIds': [stringValue(chairpersonRole['id'])],
      });
    }
  }

  Future<Map<String, dynamic>> resendOfficialInvitation({
    required String memberId,
    required String office,
    required String deliveryChannel,
  }) => _api.post('/users/official-staff-access/resend', {
    'memberId': memberId,
    'office': office,
    'deliveryChannel': deliveryChannel,
  });

  Future<void> updateTenantStatus(String tenantId, String status) async {
    await _api.patch('/tenants/$tenantId/status', {'status': status});
  }

  Future<SaccoLifecycleData> saccoLifecycle(String tenantId) async {
    final results = await Future.wait<dynamic>([
      _api.get('/tenants/$tenantId'),
      _api.getList('/tenants/$tenantId/officials'),
      _api.getList('/sacco-payment-accounts', query: {'tenantId': tenantId}),
      _api.getList('/members/names', query: {'tenantId': tenantId}),
    ]);
    return SaccoLifecycleData(
      tenant: TenantLifecycleDetail.fromJson(
        results[0] as Map<String, dynamic>,
      ),
      officials: (results[1] as List<Map<String, dynamic>>)
          .map(SaccoOfficialItem.fromJson)
          .toList(),
      paymentAccounts: (results[2] as List<Map<String, dynamic>>)
          .map(SaccoPaymentAccountItem.fromJson)
          .toList(),
      members: (results[3] as List<Map<String, dynamic>>)
          .map(MemberNameItem.fromJson)
          .toList(),
    );
  }

  Future<void> updateTenantDetails(
    String tenantId, {
    required String name,
    required String registrationNo,
    required String district,
    required String country,
  }) async {
    await _api.patch('/tenants/$tenantId/details', {
      'name': name,
      'registrationNo': registrationNo,
      'district': district,
      'country': country,
    });
  }

  Future<void> updateCollectionMode(String tenantId, String mode) async {
    await _api.patch('/tenants/$tenantId/collection-mode', {
      'allowedCollectionMode': mode,
    });
  }

  Future<void> updateCollectionSettings(
    String tenantId, {
    required bool mobileMoneyActive,
    required bool bankActive,
  }) async {
    await _api.patch('/tenants/$tenantId/collection-settings', {
      'mobileMoneyActive': mobileMoneyActive,
      'bankActive': bankActive,
    });
  }

  Future<void> assignOfficial(
    String tenantId,
    String office,
    String memberId,
  ) async {
    await _api.patch('/tenants/$tenantId/officials/$office', {
      'memberId': memberId,
    });
  }

  Future<void> addPaymentAccount(
    String tenantId,
    Map<String, dynamic> body,
  ) async {
    await _api.post('/sacco-payment-accounts?tenantId=$tenantId', body);
  }

  Future<void> updatePaymentAccount(
    String tenantId,
    SaccoPaymentAccountItem account,
    bool active,
  ) async {
    await _api.patch(
      '/sacco-payment-accounts/${account.id}?tenantId=$tenantId',
      account.toJson(activeOverride: active),
    );
  }

  Future<void> reviewBankAccount({
    required String tenantId,
    required String accountId,
    required String status,
    required String reason,
  }) async {
    await _api.patch(
      '/sacco-payment-accounts/$accountId/verification?tenantId=$tenantId',
      {'status': status, 'reason': reason},
    );
  }

  Future<void> deleteTenant(String tenantId, String confirmCode) async {
    await _api.delete('/tenants/$tenantId', {'confirmCode': confirmCode});
  }

  Future<List<PlatformSubscription>> subscriptions() async =>
      (await _api.getList(
        '/subscriptions',
      )).map(PlatformSubscription.fromJson).toList();

  Future<List<SubscriptionPackage>> packages() async => (await _api.getList(
    '/subscription-packages',
  )).map(SubscriptionPackage.fromJson).toList();

  Future<List<SubscriptionPackage>> adminPackages() async =>
      (await _api.getList(
        '/subscription-packages/admin',
      )).map(SubscriptionPackage.fromJson).toList();

  Future<void> updatePackage(SubscriptionPackage package) async {
    await _api.patch('/subscription-packages/${package.id}', {
      'name': package.name,
      'price': package.price,
      'billingPeriod': package.billingPeriod,
      'minMembers': package.minMembers,
      'memberLimit': package.memberLimit,
      'tierLabel': package.tierLabel,
      'userLimit': package.userLimit,
      'branchLimit': package.branchLimit,
      'modules': package.modules,
      'status': package.status,
    });
  }

  Future<List<BillingRate>> billingCatalog() async => (await _api.getList(
    '/platform-billing/catalog',
  )).map(BillingRate.fromJson).toList();

  Future<void> updateBillingRate({
    required String code,
    required num unitPrice,
    required bool active,
  }) async {
    await _api.patch('/platform-billing/catalog/$code', {
      'unitPrice': unitPrice,
      'active': active,
    });
  }

  Future<void> recordSmsCashPayment({
    required String tenantId,
    required int smsCount,
    required String reference,
  }) async {
    await _api.post('/platform-billing/sms-wallets/$tenantId/cash-payments', {
      'smsCount': smsCount,
      'reference': reference,
    });
  }

  Future<List<MemberNameItem>> activeMemberNames(String tenantId) async =>
      (await _api.getList(
        '/members/names',
        query: {'tenantId': tenantId, 'activeOnly': true},
      )).map(MemberNameItem.fromJson).toList();

  Future<void> recordMemberSmsCashPayment({
    required String tenantId,
    required String memberId,
    required int smsCount,
    required String reference,
  }) async {
    await _api.post(
      '/platform-billing/member-sms-wallets/$tenantId/$memberId/cash-payments',
      {'smsCount': smsCount, 'reference': reference},
    );
  }

  Future<List<SmsSaleItem>> smsSales() async => (await _api.getList(
    '/platform-billing/sms-sales',
    query: {'limit': 500},
  )).map(SmsSaleItem.fromJson).toList();

  Future<SmsInventorySummary> smsInventory() async =>
      SmsInventorySummary.fromJson(
        await _api.get('/platform-billing/sms-inventory'),
      );

  Future<ProprietorWalletSettings> proprietorWalletSettings() async =>
      ProprietorWalletSettings.fromJson(
        await _api.get('/platform-billing/proprietor-wallet/settings'),
      );

  Future<ProprietorWalletSettings> updateProprietorWalletSettings({
    required String environment,
    required String merchantName,
    required String consumerKey,
    required String consumerSecret,
    required String ipnId,
    required String ipnUrl,
    required String callbackUrl,
    required bool enabled,
  }) async => ProprietorWalletSettings.fromJson(
    await _api.put('/platform-billing/proprietor-wallet/settings', {
      'environment': environment,
      'merchantName': merchantName,
      'consumerKey': consumerKey.isEmpty ? null : consumerKey,
      'consumerSecret': consumerSecret.isEmpty ? null : consumerSecret,
      'ipnId': ipnId,
      'ipnUrl': ipnUrl,
      'callbackUrl': callbackUrl,
      'enabled': enabled,
    }),
  );

  Future<ProprietorWalletSettings> updateProprietorMerchantKyc({
    required String status,
    required String reference,
    required String note,
  }) async => ProprietorWalletSettings.fromJson(
    await _api.patch(
      '/platform-billing/proprietor-wallet/settings/merchant-kyc',
      {'status': status, 'reference': reference, 'note': note},
    ),
  );

  Future<SmsInventorySummary> updateSmsInventorySettings({
    required num providerUnitCost,
    required num saccoSellingRate,
    required int lowStockThreshold,
  }) async => SmsInventorySummary.fromJson(
    await _api.patch('/platform-billing/sms-inventory/settings', {
      'providerUnitCost': providerUnitCost,
      'saccoSellingRate': saccoSellingRate,
      'lowStockThreshold': lowStockThreshold,
    }),
  );

  Future<List<TenantBillingItem>> billingItems(String tenantId) async =>
      (await _api.getList(
        '/platform-billing/items',
        query: {'tenantId': tenantId},
      )).map(TenantBillingItem.fromJson).toList();

  Future<TenantBillingSummary> billingSummary(String tenantId) async =>
      TenantBillingSummary.fromJson(
        await _api.get(
          '/platform-billing/summary',
          query: {'tenantId': tenantId},
        ),
      );

  Future<void> addBillingItem({
    required String tenantId,
    required String catalogCode,
    required int quantity,
  }) async {
    await _api.post('/platform-billing/items', {
      'tenantId': tenantId,
      'catalogCode': catalogCode,
      'quantity': quantity,
    });
  }

  Future<void> cancelBillingItem(String itemId, String tenantId) async {
    await _api.delete(
      '/platform-billing/items/$itemId?tenantId=$tenantId',
      const {},
    );
  }

  Future<PlatformSmsBroadcastResult> sendPlatformSmsBroadcast({
    required bool allSaccos,
    required List<String> tenantIds,
    required String title,
    required String message,
  }) async => PlatformSmsBroadcastResult.fromJson(
    await _api.post('/notifications/platform/sms-broadcast', {
      'allSaccos': allSaccos,
      'tenantIds': tenantIds,
      'title': title,
      'body': message,
    }),
  );

  Future<List<NotificationProviderStatus>> notificationProviderStatus() async =>
      (await _api.getList(
        '/notifications/provider-status',
      )).map(NotificationProviderStatus.fromJson).toList();

  Future<PageResult<NotificationDeliveryItem>> notificationDeliveries({
    int page = 0,
    int size = 100,
  }) async {
    final result = await _api.getPage(
      '/notifications/deliveries',
      page: page,
      size: size,
      query: const {'sort': 'createdAt', 'direction': 'desc'},
    );
    return PageResult(
      result.items.map(NotificationDeliveryItem.fromJson).toList(),
      result.page,
      result.totalPages,
      result.total,
    );
  }

  Future<void> retryNotificationDelivery(String deliveryId) async {
    await _api.patch('/notifications/deliveries/$deliveryId/retry', const {});
  }

  Future<PaymentOperationsEvidence> paymentOperationsEvidence() async =>
      PaymentOperationsEvidence.fromJson(
        await _api.get('/notifications/provider-evidence'),
      );

  Future<MobileMoneyReconciliationResult>
  runMobileMoneyReconciliation() async =>
      MobileMoneyReconciliationResult.fromJson(
        await _api.post(
          '/notifications/provider-job-runs/mobile-money-reconciliation',
          const {},
        ),
      );

  Future<List<SubscriptionPaymentItem>> subscriptionPayments() async =>
      (await _api.getList(
        '/subscription-payments',
      )).map(SubscriptionPaymentItem.fromJson).toList();

  Future<void> extendTrial({
    required String subscriptionId,
    required int days,
    required String reason,
  }) async {
    await _api.post('/subscriptions/$subscriptionId/trial-extension', {
      'days': days,
      'reason': reason,
    });
  }

  Future<void> grantSaccoComplimentaryAccess({
    required String subscriptionId,
    required int days,
    required String reason,
  }) async {
    await _api.post(
      '/platform-billing/complimentary-access/saccos/$subscriptionId',
      {'days': days, 'reason': reason},
    );
  }

  Future<void> grantMemberComplimentaryAccess({
    required String memberId,
    required int days,
    required String reason,
  }) async {
    await _api.post(
      '/platform-billing/complimentary-access/members/$memberId',
      {'days': days, 'reason': reason},
    );
  }

  Future<void> upgradeSubscription({
    required String subscriptionId,
    required String packageId,
  }) async {
    await _api.post('/subscriptions/$subscriptionId/upgrade', {
      'packageId': packageId,
    });
  }

  Future<List<ApprovalRequest>> approvals() async => (await _api.getPage(
    '/tenants/fleet/jobs/approval-queue',
    size: 100,
  )).items.map(ApprovalRequest.fromJson).toList();

  Future<void> decideApproval(
    String jobId,
    String decision,
    String reason,
  ) async {
    await _api.post('/tenants/fleet/jobs/$jobId/decision', {
      'decision': decision,
      'reason': reason,
    });
  }

  Future<List<FleetBulkJob>> fleetJobs() async => (await _api.getList(
    '/tenants/fleet/jobs',
  )).map(FleetBulkJob.fromJson).toList();

  Future<List<FleetBulkJobResult>> fleetJobResults(String jobId) async =>
      (await _api.getList(
        '/tenants/fleet/jobs/$jobId/results',
      )).map(FleetBulkJobResult.fromJson).toList();

  Future<void> submitFleetJob({
    required List<String> tenantIds,
    required String status,
    required String accountManagerName,
    required String reason,
  }) async {
    await _api.post('/tenants/fleet/jobs', {
      'tenantIds': tenantIds,
      if (status.isNotEmpty) 'status': status,
      if (accountManagerName.isNotEmpty)
        'accountManagerName': accountManagerName,
      'reason': reason,
    });
  }

  Future<List<FleetIncident>> fleetIncidents() async => (await _api.getList(
    '/tenants/fleet/incidents',
  )).map(FleetIncident.fromJson).toList();

  Future<void> updateFleetIncident(
    String incidentKey,
    String status, {
    String resolutionNote = '',
  }) async {
    await _api.patch('/tenants/fleet/incidents/$incidentKey', {
      'status': status,
      if (resolutionNote.isNotEmpty) 'resolutionNote': resolutionNote,
    });
  }

  Future<List<FleetSavedView>> fleetSavedViews() async => (await _api.getList(
    '/tenants/fleet/views',
  )).map(FleetSavedView.fromJson).toList();

  Future<void> saveFleetView({
    required String name,
    required String search,
    required String health,
    required String status,
    required String district,
    required String accountManager,
  }) async {
    await _api.post('/tenants/fleet/views', {
      'name': name,
      'search': search,
      'health': health,
      'status': status,
      'district': district,
      'accountManager': accountManager,
    });
  }

  Future<void> deleteFleetView(String viewId) async {
    await _api.delete('/tenants/fleet/views/$viewId', const {});
  }

  Future<List<FleetForecastScenario>> forecastScenarios() async =>
      (await _api.getList(
        '/tenants/fleet/forecast-scenarios',
      )).map(FleetForecastScenario.fromJson).toList();

  Future<void> saveForecastScenario({
    required String name,
    required int renewalRate,
    required int priceAdjustment,
  }) async {
    await _api.post('/tenants/fleet/forecast-scenarios', {
      'name': name,
      'renewalRate': renewalRate,
      'priceAdjustment': priceAdjustment,
    });
  }

  Future<void> deleteForecastScenario(String scenarioId) async {
    await _api.delete(
      '/tenants/fleet/forecast-scenarios/$scenarioId',
      const {},
    );
  }

  Future<List<SupportTicket>> tickets() async =>
      (await _api.getList('/complaints')).map(SupportTicket.fromJson).toList();

  Future<void> updateTicket(String id, String status, String notes) async {
    await _api.patch('/complaints/$id/status', {
      'status': status,
      'resolutionNotes': notes,
    });
  }

  Future<List<PlatformUser>> users() async => (await _api.getList(
    '/users',
  )).map(PlatformUser.fromJson).where((user) => user.id.isNotEmpty).toList();

  Future<List<PlatformRole>> roles() async => (await _api.getList('/roles'))
      .map(PlatformRole.fromJson)
      .where((role) => role.tenantId == 'tenant_platform')
      .toList();

  Future<void> createUser({
    required String name,
    required String email,
    required String phone,
    required String channel,
    required String roleId,
  }) async {
    final user = await _api.post('/users', {
      'tenantId': 'tenant_platform',
      'fullName': name,
      'email': email,
      'phone': phone,
      'deliveryChannel': channel,
    });
    if (roleId.isNotEmpty) {
      await _api.put('/users/${stringValue(user['id'])}/roles', {
        'roleIds': [roleId],
      });
    }
  }

  Future<void> updateUserStatus(String id, String status) async {
    await _api.patch('/users/$id/status', {'status': status});
  }

  Future<void> updateUserMfa(String id, bool enabled) async {
    await _api.patch('/users/$id/mfa', {'enabled': enabled});
  }

  Future<void> revokeUserSessions(String id) async {
    await _api.post('/users/$id/sessions/revoke', const {});
  }

  Future<void> requestUserPasswordReset(String id) async {
    await _api.post('/users/$id/password-reset', const {});
  }

  Future<PlatformSecurityPolicy> securityPolicy() async =>
      PlatformSecurityPolicy.fromJson(
        await _api.get('/platform-security-policy'),
      );

  Future<PlatformSecurityPolicy> updateSecurityPolicy(
    PlatformSecurityPolicy policy,
  ) async => PlatformSecurityPolicy.fromJson(
    await _api.put('/platform-security-policy', policy.toJson()),
  );

  Future<PageResult<PlatformAuditEvent>> auditEvents({
    String search = '',
  }) async {
    final page = await _api.getPage(
      '/audit-events',
      size: 100,
      query: {
        'search': search.isEmpty ? null : search,
        'sort': 'createdAt',
        'direction': 'desc',
      },
    );
    return PageResult(
      page.items.map(PlatformAuditEvent.fromJson).toList(),
      page.page,
      page.totalPages,
      page.total,
    );
  }
}

String _normalizedName(dynamic value) =>
    stringValue(value).trim().toLowerCase().replaceAll(RegExp(r'\s+'), ' ');

class OfficialAssignmentException implements Exception {
  const OfficialAssignmentException(this.missingOffices);
  final List<String> missingOffices;

  @override
  String toString() =>
      'The SACCO was created, but ${missingOffices.map(_officeLabel).join(', ')} '
      'could not be assigned automatically. Open Manage SACCO and assign the '
      'listed officials to their member records.';
}

String _officeLabel(String office) => switch (office) {
  'chairperson' => 'Chairperson',
  'treasurer' => 'Treasurer',
  'secretary' => 'Secretary',
  _ => office,
};
