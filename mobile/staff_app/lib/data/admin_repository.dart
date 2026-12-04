import 'dart:typed_data';

import '../core/format.dart';
import '../domain/models.dart';
import 'api_client.dart';

class SmsBroadcastResult {
  const SmsBroadcastResult({
    required this.scheduled,
    required this.smsBalance,
    required this.creditsUsed,
    required this.scheduleId,
    required this.scheduleCount,
    required this.emailRecipients,
  });

  final bool scheduled;
  final int smsBalance;
  final int creditsUsed;
  final String scheduleId;
  final int scheduleCount;
  final int emailRecipients;
}

/// Read/write access to the admin data surfaces: members, loans, repayments
/// and the SACCO's own platform subscription.
class AdminRepository {
  AdminRepository(this._api);
  final ApiClient _api;

  Future<List<Member>> members({String? search}) async {
    final rows = await _api.getList('/members',
        query: (search != null && search.trim().isNotEmpty)
            ? {'search': search.trim()}
            : null);
    return rows.map(Member.fromJson).toList();
  }

  /// Lightweight id -> name map for all members in the tenant (no PII/balances).
  Future<Map<String, String>> memberNames() async {
    final rows = await _api.getList('/members/names');
    final map = <String, String>{};
    for (final r in rows) {
      final id = '${r['id'] ?? ''}';
      if (id.isNotEmpty) map[id] = '${r['name'] ?? ''}';
    }
    return map;
  }

  Future<List<NextOfKin>> memberNextOfKin(String id) async =>
      (await _api.getList('/members/$id/next-of-kin'))
          .map(NextOfKin.fromJson)
          .toList();

  Future<List<GroupOfficial>> groupOfficials(String id) async =>
      (await _api.getList('/members/$id/group-officials'))
          .map(GroupOfficial.fromJson)
          .toList();

  Future<List<Beneficiary>> memberBeneficiaries(String id) async =>
      (await _api.getList('/members/$id/beneficiaries'))
          .map(Beneficiary.fromJson)
          .toList();

  Future<DocumentBytes> memberDocumentContent(
          String memberId, String documentId) =>
      _api.getBytes('/members/$memberId/documents/$documentId/content');

  Future<List<MemberDocument>> memberDocuments(String id) async =>
      (await _api.getList('/members/$id/documents'))
          .map(MemberDocument.fromJson)
          .toList();

  Future<PageResult<Member>> membersPage(
      {String? search, required int page, int size = 20}) async {
    final r = await _api.getPage('/members',
        page: page,
        size: size,
        query: (search != null && search.trim().isNotEmpty)
            ? {'search': search.trim()}
            : null);
    return r.mapItems(Member.fromJson);
  }

  Future<PageResult<Member>> loanMemberCandidatesPage({
    String? search,
    required int page,
    int size = 20,
    bool guarantorOnly = false,
    String? excludeMemberId,
  }) async {
    final query = <String, dynamic>{
      'guarantorOnly': guarantorOnly,
      if (excludeMemberId != null && excludeMemberId.trim().isNotEmpty)
        'excludeMemberId': excludeMemberId.trim(),
      if (search != null && search.trim().isNotEmpty) 'search': search.trim(),
    };
    final result = await _api.getPage(
      '/loans/member-candidates',
      page: page,
      size: size,
      query: query,
    );
    return result.mapItems(Member.fromJson);
  }

  Future<PageResult<Loan>> loansPage(
      {String? search, required int page, int size = 20}) async {
    final r = await _api.getPage('/loans',
        page: page,
        size: size,
        query: (search != null && search.trim().isNotEmpty)
            ? {'search': search.trim()}
            : null);
    return r.mapItems(Loan.fromJson);
  }

  /// Update a member's editable details (staff PATCH is a full update, so we
  /// resend the member's current fields with the contact overrides).
  Future<Member> createMember({
    required String branchId,
    required String fullName,
    required String phone,
    String memberType = 'individual',
    String email = '',
    String address = '',
    String nationalId = '',
  }) async {
    final data = await _api.post('/members', {
      'branchId': branchId,
      'fullName': fullName.trim(),
      'memberType': memberType,
      'phone': phone.trim(),
      if (email.trim().isNotEmpty) 'email': email.trim(),
      if (address.trim().isNotEmpty) 'address': address.trim(),
      if (nationalId.trim().isNotEmpty) 'nationalId': nationalId.trim(),
    });
    return Member.fromJson(data);
  }

  Future<NextOfKin> createNextOfKin({
    required String memberId,
    required String fullName,
    required String relationship,
    required String phone,
    String address = '',
    bool primaryContact = false,
  }) async {
    final data = await _api.post('/members/$memberId/next-of-kin', {
      'fullName': fullName.trim(),
      'relationship': relationship.trim(),
      'phone': phone.trim(),
      if (address.trim().isNotEmpty) 'address': address.trim(),
      'primaryContact': primaryContact,
    });
    return NextOfKin.fromJson(data);
  }

  Future<Beneficiary> createBeneficiary({
    required String memberId,
    required String fullName,
    required String relationship,
    String phone = '',
    required num allocationPercent,
  }) async {
    final data = await _api.post('/members/$memberId/beneficiaries', {
      'fullName': fullName.trim(),
      'relationship': relationship.trim(),
      if (phone.trim().isNotEmpty) 'phone': phone.trim(),
      'allocationPercent': allocationPercent,
    });
    return Beneficiary.fromJson(data);
  }

  Future<Member> updateMember(Member m,
      {String? fullName,
      String? phone,
      String? email,
      String? nationalId}) async {
    final body = <String, dynamic>{
      'branchId': m.branchId,
      'fullName': (fullName ?? m.fullName).trim(),
      'memberType': m.memberType.isEmpty ? 'individual' : m.memberType,
      'phone': (phone ?? m.phone).trim(),
      'email': (email ?? m.email).trim(),
      'address': m.address.trim(),
      'nationalId': (nationalId ?? m.nationalId).trim(),
      'status': m.status,
    };
    if (m.joiningDate.isNotEmpty) body['joiningDate'] = m.joiningDate;
    final data = await _api.patch('/members/${m.id}', body);
    return Member.fromJson(data);
  }

  /// Change a member's status (members:approve). Returns the updated member.
  Future<Member> updateMemberStatus(String id, String status) async {
    final data = await _api.patch('/members/$id/status', {'status': status});
    return Member.fromJson(data);
  }

  Future<Member> reviewMemberKyc(String id, String status,
      {String reason = '',
      bool independentReviewConfirmed = false,
      String verificationMethod = '',
      String presenceMethod = '',
      bool consentConfirmed = false,
      bool originalDocumentSeen = false,
      bool identityDetailsMatch = false,
      bool photoMatch = false}) async {
    final data = await _api.patch('/members/$id/kyc-status', {
      'status': status,
      'reason': reason.trim(),
      'independentReviewConfirmed': independentReviewConfirmed,
      'verificationMethod': verificationMethod,
      'presenceMethod': presenceMethod,
      'consentConfirmed': consentConfirmed,
      'originalDocumentSeen': originalDocumentSeen,
      'identityDetailsMatch': identityDetailsMatch,
      'photoMatch': photoMatch,
    });
    return Member.fromJson(data);
  }

  Future<MemberDocument> reviewMemberDocument(
      String memberId, String documentId, String status,
      {String reason = '',
      String verificationMethod = '',
      String presenceMethod = '',
      bool consentConfirmed = false,
      bool originalDocumentSeen = false,
      bool identityDetailsMatch = false,
      bool photoMatch = false}) async {
    final data = await _api
        .patch('/members/$memberId/documents/$documentId/verification', {
      'status': status,
      'reason': reason.trim(),
      'verificationMethod': verificationMethod,
      'presenceMethod': presenceMethod,
      'consentConfirmed': consentConfirmed,
      'originalDocumentSeen': originalDocumentSeen,
      'identityDetailsMatch': identityDetailsMatch,
      'photoMatch': photoMatch,
    });
    return MemberDocument.fromJson(data);
  }

  Future<Member> member(String id) async =>
      Member.fromJson(await _api.get('/members/$id'));

  /// Aggregate loan-portfolio figures for Reports (no full loan list).
  Future<LoanPortfolioSummary> loanPortfolioSummary() async {
    final data = await _api.get('/loans/portfolio-summary');
    return LoanPortfolioSummary.fromJson(data);
  }

  Future<List<Loan>> loans({String? search}) async {
    final rows = await _api.getList('/loans',
        query: (search != null && search.trim().isNotEmpty)
            ? {'search': search.trim()}
            : null);
    return rows.map(Loan.fromJson).toList();
  }

  Future<num> loanDefaultCharge() async {
    final data = await _api.get('/loans/default-charge');
    return data['amount'] as num;
  }

  Future<void> setLoanDefaultCharge(num amount) async {
    await _api.put('/loans/default-charge', {'amount': amount});
  }

  Future<Loan> createLoan({
    required String memberId,
    required String product,
    required num amount,
    num? interestRate,
    num? chargeFee,
    required int repaymentMonths,
    required String purpose,
    required String signedFormReference,
    required List<String> guarantorMemberIds,
    required DateTime signedDisbursementOn,
    required String paperSignerOffice,
    required String paidChannel,
  }) async {
    final data = await _api.post('/loans', {
      'memberId': memberId,
      'product': product,
      'amount': amount,
      if (interestRate != null) 'interestRate': interestRate,
      if (chargeFee != null) 'chargeFee': chargeFee,
      'repaymentMonths': repaymentMonths,
      'purpose': purpose.trim(),
      'applicationSource': 'staff_recorded_paid_form',
      'signedDisbursementOn': signedDisbursementOn.toIso8601String().split('T').first,
      'paperSignerOffice': paperSignerOffice,
      'paidChannel': paidChannel,
      'treasurerConfirmedEligibility': true,
      'signedFormReference': signedFormReference.trim(),
      'guarantorMemberIds': guarantorMemberIds,
    });
    return Loan.fromJson(data);
  }

  Future<Loan> decideLoan({
    required String loanId,
    required String status,
    required String reason,
    String paperApprovalReference = '',
    String paperApprovalApprovers = '',
    bool paperApprovedByChairperson = false,
    bool paperApprovedByViceChairperson = false,
    bool paperApprovedBySecretary = false,
    bool paperApprovedByTreasurer = false,
    bool paperApprovedByCommittee = false,
  }) async {
    final data = await _api.patch('/loans/$loanId/status', {
      'status': status,
      'reason': reason.trim(),
      if (paperApprovalReference.trim().isNotEmpty)
        'paperApprovalReference': paperApprovalReference.trim(),
      if (paperApprovalApprovers.trim().isNotEmpty)
        'paperApprovalApprovers': paperApprovalApprovers.trim(),
      'paperApprovedByChairperson': paperApprovedByChairperson,
      'paperApprovedByViceChairperson': paperApprovedByViceChairperson,
      'paperApprovedBySecretary': paperApprovedBySecretary,
      'paperApprovedByTreasurer': paperApprovedByTreasurer,
      'paperApprovedByCommittee': paperApprovedByCommittee,
    });
    return Loan.fromJson(data);
  }

  Future<LoanGuarantor> createLoanGuarantor({
    required String loanId,
    required String memberId,
  }) async {
    final data = await _api.post('/loans/$loanId/guarantors', {
      'memberId': memberId,
    });
    return LoanGuarantor.fromJson(data);
  }

  Future<List<LoanGuarantor>> guarantorRequests() async {
    final rows = await _api.getList('/loans/guarantor-requests');
    return rows.map(LoanGuarantor.fromJson).toList();
  }

  /// A single member's loan standing for the loan form (borrower or guarantor).
  Future<MemberLoanExposure> memberLoanExposure(String memberId) async {
    final data = await _api.get('/loans/member-exposure/$memberId');
    return MemberLoanExposure.fromJson(data);
  }

  /// A single member's loans (server search matches the member id).
  Future<List<Loan>> memberLoans(String memberId) async {
    final rows = await _api.getList('/loans', query: {'search': memberId});
    return rows
        .map(Loan.fromJson)
        .where((l) => l.memberId == memberId)
        .toList();
  }

  Future<List<LoanScheduleRow>> loanSchedule(String loanId) async {
    final rows = await _api.getList('/loans/$loanId/schedule');
    return rows.map(LoanScheduleRow.fromJson).toList();
  }

  Future<List<LoanExtension>> loanExtensions(String loanId) async {
    final rows = await _api.getList('/loans/$loanId/extensions');
    return rows.map(LoanExtension.fromJson).toList();
  }

  Future<Loan> extendLoan({
    required String loanId,
    required int additionalMonths,
    required num chargeFee,
    required String reason,
  }) async {
    final data = await _api.post('/loans/$loanId/extensions', {
      'additionalMonths': additionalMonths,
      'chargeFee': chargeFee,
      'reason': reason.trim(),
      'requestedByMember': true,
    });
    return Loan.fromJson(data);
  }

  Future<Loan> topUpLoan({
    required String loanId,
    required num amount,
    required int repaymentMonths,
    num? interestRate,
    num? chargeFee,
    required String reason,
  }) async {
    final data = await _api.post('/loans/$loanId/top-ups', {
      'amount': amount,
      'repaymentMonths': repaymentMonths,
      if (interestRate != null) 'interestRate': interestRate,
      if (chargeFee != null) 'chargeFee': chargeFee,
      'reason': reason.trim(),
    });
    return Loan.fromJson(data);
  }

  Future<Loan> disburseLoan({required String loanId}) async =>
      Loan.fromJson(await _api.post('/loans/$loanId/disburse', {
        'channel': 'cash',
        'idempotencyKey': 'staff-cash-$loanId',
      }));

  Future<void> assessLoanPenalty({
    required String loanId,
    required String reference,
    required String reason,
  }) async {
    await _api.post('/loans/$loanId/servicing/penalties', {
      'reference': reference.trim(),
      'reason': reason.trim(),
    });
  }

  Future<void> writeOffLoan({
    required String loanId,
    required String resolutionReference,
    required String reason,
  }) async {
    await _api.post('/loans/$loanId/servicing/write-offs', {
      'resolutionReference': resolutionReference.trim(),
      'reason': reason.trim(),
    });
  }

  Future<List<LoanRepayment>> repayments(String loanId) async {
    final rows = await _api.getList('/loans/$loanId/repayments');
    return rows.map(LoanRepayment.fromJson).toList();
  }

  Future<LoanRepayment> createLoanRepayment({
    required String loanId,
    required num amount,
    String channel = 'cash',
    String? reference,
    String? narration,
  }) async {
    final data = await _api.post('/loans/$loanId/repayments', {
      'amount': amount,
      'channel': channel,
      if (reference != null && reference.trim().isNotEmpty)
        'reference': reference.trim(),
      if (narration != null && narration.trim().isNotEmpty)
        'narration': narration.trim(),
    });
    return LoanRepayment.fromJson(data);
  }

  Future<List<LoanRecoveryCase>> loanRecoveries(String loanId) async {
    final rows = await _api.getList('/loans/$loanId/recoveries');
    return rows.map(LoanRecoveryCase.fromJson).toList();
  }

  Future<List<LoanAppraisal>> loanAppraisals(String loanId) async {
    final rows = await _api.getList('/loans/$loanId/appraisals');
    return rows.map(LoanAppraisal.fromJson).toList();
  }

  Future<LoanAppraisal> createLoanAppraisal({
    required String loanId,
    required String recommendation,
    required num recommendedAmount,
    required int recommendedTermMonths,
    required String notes,
  }) async =>
      LoanAppraisal.fromJson(await _api.post('/loans/$loanId/appraisals', {
        'recommendation': recommendation,
        'recommendedAmount': recommendedAmount,
        'recommendedTermMonths': recommendedTermMonths,
        'notes': notes.trim(),
      }));

  Future<LoanRecoveryCase> openLoanRecovery({
    required String loanId,
    required String reason,
    required String recoveryMethod,
    String? noticeReference,
    String? noticeServedAt,
    bool sendNotice = false,
  }) async {
    final data = await _api.post('/loans/$loanId/recoveries', {
      'reason': reason.trim(),
      'recoveryMethod': recoveryMethod,
      'sendNotice': sendNotice,
      if (noticeReference != null) 'noticeReference': noticeReference.trim(),
      if (noticeServedAt != null) 'noticeServedAt': noticeServedAt,
    });
    return LoanRecoveryCase.fromJson(data);
  }

  /// Reverse a posted financial transaction (transactions:approve).
  Future<void> reverseTransaction(String id, String reason) async {
    await _api.post('/financial-transactions/$id/reversal', {'reason': reason});
  }

  Future<List<FinancialTxn>> transactions({String? search}) async {
    final rows = await _api.getList('/financial-transactions',
        query: (search != null && search.trim().isNotEmpty)
            ? {'search': search.trim()}
            : null);
    return rows.map(FinancialTxn.fromJson).toList();
  }

  Future<PageResult<FinancialTxn>> transactionsPage({
    String? search,
    String? category,
    required int page,
    int size = 25,
  }) async {
    final query = <String, dynamic>{};
    if (search != null && search.trim().isNotEmpty) {
      query['search'] = search.trim();
    }
    if (category != null && category.trim().isNotEmpty) {
      query['category'] = category.trim();
    }
    final r = await _api.getPage('/financial-transactions',
        page: page, size: size, query: query.isEmpty ? null : query);
    return r.mapItems(FinancialTxn.fromJson);
  }

  Future<FinancialTxn> createCashSavingsDeposit({
    required String memberId,
    required num amount,
    String? narration,
  }) async {
    final data = await _api.post('/financial-transactions', {
      'memberId': memberId,
      'type': 'savings_deposit',
      'channel': 'cash',
      'amount': amount,
      if (narration != null && narration.trim().isNotEmpty)
        'narration': narration.trim(),
    });
    return FinancialTxn.fromJson(data);
  }

  /// Post a cash member contribution to a chosen fund/product. [type] is the
  /// transaction type the backend maps to a fund (savings_deposit,
  /// share_purchase, welfare_contribution, or <code>_contribution for a custom
  /// fund). Cash posts immediately and credits the member's fund balance.
  Future<FinancialTxn> createMemberContribution({
    required String memberId,
    required String type,
    required num amount,
    String? narration,
  }) async {
    final data = await _api.post('/financial-transactions', {
      'memberId': memberId,
      'type': type,
      'channel': 'cash',
      'amount': amount,
      if (narration != null && narration.trim().isNotEmpty)
        'narration': narration.trim(),
    });
    return FinancialTxn.fromJson(data);
  }

  Future<FinancialTxn> createWithdrawal({
    required String memberId,
    required num amount,
    required String channel,
    required String authorizationReference,
    required num expectedFee,
    String? narration,
  }) async {
    final data = await _api.post('/financial-transactions', {
      'memberId': memberId,
      'type': 'withdrawal',
      'expectedFee': expectedFee,
      'channel': channel,
      'amount': amount,
      'authorizationReference': authorizationReference,
      if (narration != null && narration.trim().isNotEmpty)
        'narration': narration.trim(),
    });
    return FinancialTxn.fromJson(data);
  }

  Future<List<Map<String, dynamic>>> withdrawalPreview() =>
      _api.getList('/financial-transactions/withdrawals/preview');

  Future<void> submitBulkWithdrawals({
    required String authorizationReference,
    required String channel,
    required Map<String, num> expectedAmounts,
    required Map<String, num> expectedFees,
  }) async {
    await _api.post('/financial-transactions/withdrawals/bulk', {
      'authorizationReference': authorizationReference,
      'channel': channel,
      'expectedAmounts': expectedAmounts,
      'expectedFees': expectedFees,
    });
  }

  Future<List<Map<String, dynamic>>> withdrawalFeeSchedule() =>
      _api.getList('/financial-transactions/withdrawals/fees');

  Future<void> saveWithdrawalFeeSchedule(List<Map<String, num?>> tiers) async {
    await _api.put('/financial-transactions/withdrawals/fees', {'tiers': tiers});
  }

  Future<num> withdrawalFee(num payout) async {
    final quote = await _api.get('/financial-transactions/withdrawals/quote',
        query: {'amount': payout});
    return quote['fee'] as num;
  }

  /// Post or reject a pending_approval financial transaction (checker step).
  Future<void> decideTransaction(String id, String status,
      {String? reason}) async {
    await _api.patch('/financial-transactions/$id/status', {
      'status': status,
      if (reason != null && reason.trim().isNotEmpty) 'reason': reason.trim(),
    });
  }

  Future<List<MemberFundBalance>> memberFundBalances() async {
    final rows = await _api.getList('/members/fund-balances');
    return rows.map(MemberFundBalance.fromJson).toList();
  }

  Future<SaccoProfile> saccoProfile(String tenantId) async {
    final data = await _api.get('/tenants/$tenantId/profile');
    return SaccoProfile.fromJson(data);
  }

  Future<({bool kycRequired, bool ninRequired, bool canManage})>
      memberKycPolicy() async {
    final data = await _api.get('/member-kyc-policy');
    return (
      kycRequired: data['kycRequired'] == true,
      ninRequired: data['ninRequired'] == true,
      canManage: data['canManage'] == true,
    );
  }

  Future<void> updateMemberKycPolicy({
    required bool kycRequired,
    required bool ninRequired,
  }) async {
    await _api.patch('/member-kyc-policy', {
      'kycRequired': kycRequired,
      'ninRequired': ninRequired,
    });
  }

  Future<SaccoProfile> updateSaccoProfile(
    String tenantId, {
    num? loanInterestRate,
    int? loanMaxDsrPercent,
    num? loanApprovalSingleMax,
    num? loanApprovalDualMax,
    String? loanInterestMethod,
    num? loanPenaltyRate,
    String? logoDataUrl,
    String? savingsCyclePeriod,
    int? savingsCycleStartMonth,
    int? savingsCycleStartDay,
    int? savingsWithdrawalWindowDays,
  }) async {
    final data = await _api.patch('/tenants/$tenantId/profile', {
      if (loanInterestRate != null) 'loanInterestRate': loanInterestRate,
      if (loanMaxDsrPercent != null) 'loanMaxDsrPercent': loanMaxDsrPercent,
      if (loanApprovalSingleMax != null)
        'loanApprovalSingleMax': loanApprovalSingleMax,
      if (loanApprovalDualMax != null)
        'loanApprovalDualMax': loanApprovalDualMax,
      if (loanInterestMethod != null) 'loanInterestMethod': loanInterestMethod,
      if (loanPenaltyRate != null) 'loanPenaltyRate': loanPenaltyRate,
      if (logoDataUrl != null) 'logoDataUrl': logoDataUrl,
      if (savingsCyclePeriod != null) 'savingsCyclePeriod': savingsCyclePeriod,
      if (savingsCycleStartMonth != null)
        'savingsCycleStartMonth': savingsCycleStartMonth,
      if (savingsCycleStartDay != null)
        'savingsCycleStartDay': savingsCycleStartDay,
      if (savingsWithdrawalWindowDays != null)
        'savingsWithdrawalWindowDays': savingsWithdrawalWindowDays,
    });
    return SaccoProfile.fromJson(data);
  }

  Future<List<FundType>> fundTypes() async {
    final rows = await _api.getList('/fund-types');
    return rows.map(FundType.fromJson).toList();
  }

  Future<FundType> createFundType({
    required String name,
    String? code,
    required String basis,
    String? description,
  }) async {
    final data = await _api.post('/fund-types', {
      'name': name.trim(),
      if (code != null && code.trim().isNotEmpty) 'code': code.trim(),
      'basis': basis.trim().toLowerCase(),
      if (description != null && description.trim().isNotEmpty)
        'description': description.trim(),
      'active': true,
    });
    return FundType.fromJson(data);
  }

  Future<FundType> updateFundType(
    String id, {
    required String code,
    required String name,
    required String basis,
    required String description,
    required bool active,
    required int displayOrder,
  }) async {
    final data = await _api.patch('/fund-types/$id', {
      'code': code.trim(),
      'name': name.trim(),
      'basis': basis.trim().toLowerCase(),
      'description': description.trim(),
      'active': active,
      'displayOrder': displayOrder,
    });
    return FundType.fromJson(data);
  }

  Future<List<SaccoOfficial>> saccoOfficials(String tenantId) async {
    final rows = await _api.getList('/tenants/$tenantId/officials');
    return rows.map(SaccoOfficial.fromJson).toList();
  }

  /// SACCO sources-of-funds register (capital). Requires finance-source:view.
  Future<List<FundingSource>> fundingSources() async {
    final rows = await _api.getList('/funding-sources');
    return rows.map(FundingSource.fromJson).toList();
  }

  Future<FundingSource> createFundingSource({
    required String sourceType,
    required num amount,
    String? provider,
    String? currencyCode,
    String? reference,
    DateTime? dateReceived,
    String? notes,
  }) async {
    final data = await _api.post('/funding-sources', {
      'sourceType': sourceType.trim(),
      'amount': amount,
      if (provider != null && provider.trim().isNotEmpty)
        'provider': provider.trim(),
      'currencyCode': (currencyCode == null || currencyCode.trim().isEmpty)
          ? 'UGX'
          : currencyCode.trim().toUpperCase(),
      if (reference != null && reference.trim().isNotEmpty)
        'reference': reference.trim(),
      if (dateReceived != null)
        'dateReceived': dateReceived.toIso8601String().split('T').first,
      if (notes != null && notes.trim().isNotEmpty) 'notes': notes.trim(),
      'status': 'active',
    });
    return FundingSource.fromJson(data);
  }

  /// Treasurer cash book: running cash-on-hand and the entries behind it.
  Future<CashBook> cashBook() async {
    final data = await _api.get('/treasury/cash-entries');
    return CashBook.fromJson(data);
  }

  /// Record a cash-book entry. Bank withdrawal brings cash in; the other
  /// purposes pay cash out. Direction is decided server-side from the purpose.
  Future<TreasuryCashEntry> createCashEntry({
    required String purpose,
    required num amount,
    String? reference,
    String? description,
    String? memberId,
    DateTime? entryDate,
  }) async {
    final data = await _api.post('/treasury/cash-entries', {
      'purpose': purpose,
      'amount': amount,
      if (reference != null && reference.trim().isNotEmpty)
        'reference': reference.trim(),
      if (description != null && description.trim().isNotEmpty)
        'description': description.trim(),
      if (memberId != null && memberId.trim().isNotEmpty)
        'memberId': memberId.trim(),
      if (entryDate != null)
        'entryDate': entryDate.toIso8601String().split('T').first,
    });
    return TreasuryCashEntry.fromJson(data);
  }

  /// Expense (operating-cost) accounts from the chart of accounts.
  Future<List<ChartAccount>> expenseAccounts() async {
    final rows = await _api.getList('/chart-of-accounts');
    return rows.map(ChartAccount.fromJson).where((a) => a.isExpense).toList();
  }

  Future<List<Expense>> expenses() async {
    final rows = await _api.getList('/expenses');
    return rows.map(Expense.fromJson).toList();
  }

  Future<Expense> createExpense({
    required String accountCode,
    required num amount,
    required String channel,
    String? reference,
    String? description,
    DateTime? expenseDate,
    String? supplierId,
  }) async {
    final data = await _api.post('/expenses', {
      'accountCode': accountCode,
      'amount': amount,
      'channel': channel,
      if (supplierId != null && supplierId.trim().isNotEmpty)
        'supplierId': supplierId.trim(),
      if (reference != null && reference.trim().isNotEmpty)
        'reference': reference.trim(),
      if (description != null && description.trim().isNotEmpty)
        'description': description.trim(),
      if (expenseDate != null)
        'expenseDate': expenseDate.toIso8601String().split('T').first,
    });
    return Expense.fromJson(data);
  }

  Future<List<Supplier>> suppliers() async {
    final rows = await _api.getList('/suppliers');
    return rows.map(Supplier.fromJson).toList();
  }

  Future<Supplier> createSupplier({
    required String name,
    String? phone,
    String? email,
    String? taxId,
  }) async {
    final data = await _api.post('/suppliers', {
      'name': name.trim(),
      if (phone != null && phone.trim().isNotEmpty) 'phone': phone.trim(),
      if (email != null && email.trim().isNotEmpty) 'email': email.trim(),
      if (taxId != null && taxId.trim().isNotEmpty) 'taxId': taxId.trim(),
    });
    return Supplier.fromJson(data);
  }

  Future<List<Subscription>> subscriptions() async {
    final rows = await _api.getList('/subscriptions');
    return rows.map(Subscription.fromJson).toList();
  }

  Future<List<MemberSubscription>> memberSubscriptions() async {
    final rows = await _api.getList('/member-subscriptions');
    return rows.map(MemberSubscription.fromJson).toList();
  }

  /// One page of member subscriptions, filtered server-side by [status]
  /// ('paid', 'unpaid', or null/'all'). Scales past loading every member.
  Future<PageResult<MemberSubscription>> memberSubscriptionsPage({
    String? status,
    required int page,
    int size = 20,
  }) async {
    final r = await _api.getPage('/member-subscriptions',
        page: page,
        size: size,
        query: (status != null && status != 'all') ? {'status': status} : null);
    return r.mapItems(MemberSubscription.fromJson);
  }

  /// Paid/unpaid/total member-subscription counts for the summary cards.
  Future<MemberSubscriptionSummary> memberSubscriptionSummary() async {
    final data = await _api.get('/member-subscriptions/summary');
    return MemberSubscriptionSummary.fromJson(data);
  }

  /// Number of members who would receive an all-members SMS broadcast (those
  /// with a phone number). Lets the SMS composer estimate cost without loading
  /// every member.
  Future<int> smsRecipientCount() async {
    final data = await _api.get('/members/sms-recipient-count');
    final c = data['count'];
    if (c is int) return c;
    if (c is num) return c.toInt();
    return int.tryParse('$c') ?? 0;
  }

  Future<SmsBroadcastResult> sendSmsBroadcast({
    required String message,
    String title = 'SACCO message',
    List<String> memberIds = const [],
    String mode = 'custom',
    List<DateTime> scheduledTimes = const [],
    bool sendEmail = false,
  }) async {
    final data = await _api.post('/notifications/messages/sms', {
      'title': title.trim().isEmpty ? 'SACCO message' : title.trim(),
      'body': message.trim(),
      if (memberIds.isNotEmpty) 'memberIds': memberIds,
      'mode': mode,
      'sendEmail': sendEmail,
      if (scheduledTimes.isNotEmpty)
        'scheduledAtList': scheduledTimes
            .map((value) => value.toUtc().toIso8601String())
            .toList(),
    });
    final schedules = data['schedules'];
    final firstSchedule = schedules is List && schedules.isNotEmpty
        ? schedules.first as Map<String, dynamic>
        : const <String, dynamic>{};
    final scheduleCount = _intValue(data['scheduleCount']);
    return SmsBroadcastResult(
      scheduled: scheduleCount > 0 || data['scheduledAt'] != null,
      smsBalance: _intValue(data['smsBalance']),
      creditsUsed: _intValue(data['smsCreditsUsed']),
      scheduleId: '${data['id'] ?? firstSchedule['id'] ?? ''}',
      scheduleCount: scheduleCount,
      emailRecipients: _intValue(data['emailRecipients']),
    );
  }

  Future<List<SmsSchedule>> smsSchedules() async {
    final rows = await _api.getList('/notifications/sms-schedules');
    return rows.map(SmsSchedule.fromJson).toList();
  }

  Future<void> cancelSmsSchedule(String id) async {
    await _api.patch('/notifications/sms-schedules/$id/cancel', const {});
  }

  static int _intValue(dynamic value) {
    if (value is int) return value;
    if (value is num) return value.toInt();
    return int.tryParse('$value') ?? 0;
  }

  Future<List<SubscriptionPackage>> packages() async {
    final rows = await _api.getList('/subscription-packages');
    return rows.map(SubscriptionPackage.fromJson).toList();
  }

  Future<List<AppNotification>> notificationsFeed({String? search}) async {
    final rows = await _api.getList('/notifications/messages',
        query: (search != null && search.trim().isNotEmpty)
            ? {'search': search.trim()}
            : null);
    return rows.map(AppNotification.fromJson).toList();
  }

  /// The current staff member's personal notification inbox.
  Future<List<AppNotification>> myNotifications() async {
    final rows = await _api.getList('/notifications/inbox');
    return rows.map(AppNotification.fromJson).toList();
  }

  Future<void> markNotificationRead(String id) async {
    await _api.patch('/notifications/inbox/$id/read', const {});
  }

  Future<void> markAllNotificationsRead() async {
    await _api.post('/notifications/inbox/read-all', const {});
  }

  Future<List<MobileMoneyPaymentRequest>> mobileMoneyPaymentRequests() async {
    final rows =
        await _api.getList('/integrations/mobile-money/payment-requests');
    return rows.map(MobileMoneyPaymentRequest.fromJson).toList();
  }

  Future<List<MobileMoneyCallback>> mobileMoneyCallbacks() async {
    final rows = await _api.getList('/integrations/mobile-money/callbacks');
    return rows.map(MobileMoneyCallback.fromJson).toList();
  }

  /// Live MTN/Airtel account (float) balances for configured providers.
  Future<List<MobileMoneyBalance>> mobileMoneyBalances() async {
    final rows = await _api.getList('/integrations/mobile-money/balances');
    return rows.map(MobileMoneyBalance.fromJson).toList();
  }

  Future<MobileMoneyPaymentRequest> refreshMobileMoneyProviderStatus(
      String requestId) async {
    final data = await _api.get(
        '/integrations/mobile-money/payment-requests/$requestId/provider-status');
    return MobileMoneyPaymentRequest.fromJson(data);
  }

  Future<MobileMoneyPaymentRequest> updateMobileMoneyPaymentRequestStatus(
    String requestId,
    String status, {
    String? reason,
  }) async {
    final data = await _api.patch(
      '/integrations/mobile-money/payment-requests/$requestId/status',
      {
        'status': status,
        if (reason != null && reason.trim().isNotEmpty) 'reason': reason.trim(),
      },
    );
    return MobileMoneyPaymentRequest.fromJson(data);
  }

  Future<ReconciliationReport> reconciliation() async {
    final data = await _api.get('/reconciliation');
    return ReconciliationReport.fromJson(data);
  }

  Future<ReconciliationStatementLine> createStatementLine({
    required String channel,
    required num amount,
    required String externalReference,
    required DateTime statementDate,
    String description = '',
  }) async =>
      ReconciliationStatementLine.fromJson(
        await _api.post('/statement-lines', {
          'channel': channel,
          'amount': amount,
          'externalReference': externalReference.trim(),
          'description': description.trim(),
          'statementDate': statementDate.toIso8601String().split('T').first,
        }),
      );

  Future<int> importStatementLines(List<Map<String, dynamic>> lines) async {
    final response =
        await _api.post('/statement-lines/batch', {'lines': lines});
    final imported = response['imported'];
    return imported is List ? imported.length : 0;
  }

  Future<ReconciliationStatementLine> assignStatementLineCollectionAccount(
    String statementLineId,
    String? collectionAccountId,
  ) async =>
      ReconciliationStatementLine.fromJson(
        await _api.patch(
          '/statement-lines/$statementLineId/collection-account',
          {'collectionAccountId': collectionAccountId},
        ),
      );

  Future<RegulatoryReport> regulatoryReport() async {
    final data = await _api.get('/regulatory-report');
    return RegulatoryReport.fromJson(data);
  }

  Future<List<ChatThread>> chatThreads() async {
    final rows = await _api.getList('/chat/threads');
    return rows.map(ChatThread.fromJson).toList();
  }

  Future<List<ChatMessage>> chatMessages(String threadId) async {
    final rows = await _api.getList('/chat/threads/$threadId/messages');
    return rows.map(ChatMessage.fromJson).toList();
  }

  Future<void> sendChatMessage(String threadId, String body) async {
    await _api.post('/chat/threads/$threadId/messages', {'body': body});
  }

  Future<void> markThreadRead(String threadId) async {
    try {
      await _api.post('/chat/threads/$threadId/read', const {});
    } catch (_) {}
  }

  Future<List<Complaint>> complaints() async {
    final rows = await _api.getList('/complaints');
    return rows.map(Complaint.fromJson).toList();
  }

  Future<PageResult<Complaint>> complaintsPage(
      {String? status, required int page, int size = 25}) async {
    final r = await _api.getPage('/complaints',
        page: page,
        size: size,
        query:
            (status != null && status.isNotEmpty) ? {'status': status} : null);
    return r.mapItems(Complaint.fromJson);
  }

  /// Update a complaint's status, optionally adding resolution notes.
  Future<void> updateComplaint(String id, String status,
      {String? notes}) async {
    await _api.patch('/complaints/$id/status', {
      'status': status,
      if (notes != null && notes.isNotEmpty) 'resolutionNotes': notes,
    });
  }

  Future<Complaint> complaintWorkflow(String id,
      {required String action, String? message}) async {
    final data = await _api.post('/complaints/$id/workflow', {
      'action': action,
      if (message != null && message.trim().isNotEmpty)
        'message': message.trim(),
    });
    return Complaint.fromJson(data);
  }

  Future<List<WelfareClaim>> welfareClaims() async {
    final rows = await _api.getList('/welfare-claims');
    return rows.map(WelfareClaim.fromJson).toList();
  }

  /// Submit a new welfare claim for a member (welfare:manage).
  Future<WelfareClaim> submitWelfareClaim({
    required String memberId,
    required String claimType,
    required num amount,
    String? reference,
    String? description,
  }) async {
    final data = await _api.post('/welfare-claims', {
      'memberId': memberId,
      'claimType': claimType,
      'amount': amount,
      if (reference != null && reference.trim().isNotEmpty)
        'reference': reference.trim(),
      if (description != null && description.trim().isNotEmpty)
        'description': description.trim(),
    });
    return WelfareClaim.fromJson(data);
  }

  /// Approve or reject a submitted welfare claim (welfare:approve).
  Future<void> decideWelfareClaim({
    required String id,
    required String status,
    String? reason,
  }) async {
    await _api.patch('/welfare-claims/$id/status', {
      'status': status,
      if (reason != null && reason.trim().isNotEmpty) 'reason': reason.trim(),
    });
  }

  /// Pay an approved welfare claim (accounting:post / treasurer).
  Future<WelfareClaim> payWelfareClaim({
    required String id,
    required String channel,
  }) async {
    final data = await _api.post('/welfare-claims/$id/payment', {
      'channel': channel,
    });
    return WelfareClaim.fromJson(data);
  }

  Future<PageResult<WelfareClaim>> welfareClaimsPage(
      {String? status, required int page, int size = 25}) async {
    final r = await _api.getPage('/welfare-claims',
        page: page,
        size: size,
        query:
            (status != null && status.isNotEmpty) ? {'status': status} : null);
    return r.mapItems(WelfareClaim.fromJson);
  }

  Future<List<SavingsTransfer>> savingsTransfers() async {
    final rows = await _api.getList('/savings-transfers');
    return rows.map(SavingsTransfer.fromJson).toList();
  }

  Future<SavingsTransfer> createFundTransfer({
    required String memberId,
    required String sourceFundCode,
    required String destinationFundCode,
    required num amount,
    required String reason,
    String? authorizationReference,
  }) async {
    final data = await _api.post('/savings-transfers', {
      'sourceMemberId': memberId,
      'sourceFundCode': sourceFundCode,
      'amount': amount,
      'destinationType': 'own_fund',
      'destinationFundCode': destinationFundCode,
      'reason': reason.trim(),
      if (authorizationReference != null &&
          authorizationReference.trim().isNotEmpty)
        'authorizationReference': authorizationReference.trim(),
    });
    return SavingsTransfer.fromJson(data);
  }

  Future<void> decideSavingsTransfer(String id, String status,
      {String? reason}) async {
    await _api.patch('/savings-transfers/$id/decision', {
      'status': status,
      if (reason != null && reason.isNotEmpty) 'reason': reason,
    });
  }

  Future<List<GovernanceMeeting>> governanceMeetings() async {
    final rows = await _api.getList('/governance-meetings');
    return rows.map(GovernanceMeeting.fromJson).toList();
  }

  /// Create a governance meeting (secretary/governance:manage).
  Future<GovernanceMeeting> createGovernanceMeeting({
    required String title,
    required String meetingType,
    DateTime? scheduledAt,
    required String status,
    String? minutes,
    required String chairMemberId,
  }) async {
    final data = await _api.post('/governance-meetings', {
      'title': title.trim(),
      'meetingType': meetingType,
      if (scheduledAt != null)
        'scheduledAt': scheduledAt.toUtc().toIso8601String(),
      'status': status,
      'minutes': minutes ?? '',
      'chairMemberId': chairMemberId,
    });
    return GovernanceMeeting.fromJson(data);
  }

  /// Update a governance meeting (title, type, date, status, minutes).
  Future<GovernanceMeeting> updateGovernanceMeeting(
    String id, {
    required String title,
    required String meetingType,
    DateTime? scheduledAt,
    required String status,
    String? minutes,
    required String chairMemberId,
  }) async {
    final data = await _api.patch('/governance-meetings/$id', {
      'title': title.trim(),
      'meetingType': meetingType,
      if (scheduledAt != null)
        'scheduledAt': scheduledAt.toUtc().toIso8601String(),
      'status': status,
      'minutes': minutes ?? '',
      'chairMemberId': chairMemberId,
    });
    return GovernanceMeeting.fromJson(data);
  }

  Future<GovernanceResolution> createGovernanceResolution({
    required String meetingId,
    required String title,
    required String decision,
    required String ownerName,
    required String ownerTitle,
    DateTime? dueDate,
    required String status,
  }) async {
    final data =
        await _api.post('/governance-meetings/$meetingId/resolutions', {
      'title': title.trim(),
      'decision': decision.trim(),
      'ownerName': ownerName.trim(),
      'ownerTitle': ownerTitle.trim(),
      if (dueDate != null)
        'dueDate': dueDate.toIso8601String().split('T').first,
      'status': status,
    });
    return GovernanceResolution.fromJson(data);
  }

  Future<GovernanceResolution> updateGovernanceResolution({
    required String meetingId,
    required String resolutionId,
    required String title,
    required String decision,
    required String ownerName,
    required String ownerTitle,
    DateTime? dueDate,
    required String status,
  }) async {
    final data = await _api.patch(
      '/governance-meetings/$meetingId/resolutions/$resolutionId',
      {
        'title': title.trim(),
        'decision': decision.trim(),
        'ownerName': ownerName.trim(),
        'ownerTitle': ownerTitle.trim(),
        if (dueDate != null)
          'dueDate': dueDate.toIso8601String().split('T').first,
        'status': status,
      },
    );
    return GovernanceResolution.fromJson(data);
  }

  Future<List<AuditEvent>> auditEvents({String? search}) async {
    final rows = await _api.getList('/audit-events',
        query: (search != null && search.trim().isNotEmpty)
            ? {'search': search.trim()}
            : null);
    return rows.map(AuditEvent.fromJson).toList();
  }

  Future<List<FinancialProduct>> financialProducts() async {
    final rows = await _api.getList('/financial-products');
    return rows.map(FinancialProduct.fromJson).toList();
  }

  /// Create a product under a fixed Savings, Shares or Welfare source.
  Future<FinancialProduct> createFinancialProduct({
    required String productType,
    required String code,
    required String name,
    required num contributionAmount,
    required num minimumBalance,
    num? interestRate,
  }) async {
    final data = await _api.post('/financial-products', {
      'productType': productType,
      'code': code.trim(),
      'name': name.trim(),
      'contributionAmount': contributionAmount,
      'minimumBalance': minimumBalance,
      if (interestRate != null) 'interestRate': interestRate,
    });
    return FinancialProduct.fromJson(data);
  }

  Future<void> confirmFinancialProductSetup() async {
    await _api.post('/financial-products/confirm-setup', const {});
  }

  /// Update an existing product's name, amounts, interest and status.
  Future<FinancialProduct> updateFinancialProduct(
    String id, {
    String? name,
    num? contributionAmount,
    num? minimumBalance,
    num? interestRate,
    String? status,
  }) async {
    final data = await _api.patch('/financial-products/$id', {
      if (name != null && name.trim().isNotEmpty) 'name': name.trim(),
      if (contributionAmount != null) 'contributionAmount': contributionAmount,
      if (minimumBalance != null) 'minimumBalance': minimumBalance,
      if (interestRate != null) 'interestRate': interestRate,
      if (status != null && status.trim().isNotEmpty) 'status': status.trim(),
    });
    return FinancialProduct.fromJson(data);
  }

  Future<List<Branch>> branches() async {
    final rows = await _api.getList('/branches');
    return rows.map(Branch.fromJson).toList();
  }

  Future<List<AppUser>> users() async {
    final rows = await _api.getList('/users');
    return rows.map(AppUser.fromJson).toList();
  }

  Future<AppUser> createUser({
    required String fullName,
    required String email,
    required String phone,
    required String deliveryChannel,
  }) async {
    final data = await _api.post('/users', {
      'fullName': fullName.trim(),
      'email': email.trim(),
      'phone': phone.trim(),
      'deliveryChannel': deliveryChannel,
    });
    return AppUser.fromJson(data);
  }

  Future<void> replaceUserRoles(String userId, List<String> roleIds) async {
    await _api.put('/users/$userId/roles', {'roleIds': roleIds});
  }

  Future<AppUser> updateUserStatus(String userId, String status) async {
    final data = await _api.patch('/users/$userId/status', {'status': status});
    return AppUser.fromJson(data);
  }

  Future<AppUser> updateUserMfa(String userId, bool enabled) async {
    final data = await _api.patch('/users/$userId/mfa', {'enabled': enabled});
    return AppUser.fromJson(data);
  }

  Future<int> revokeUserSessions(String userId) async {
    final data = await _api.post('/users/$userId/sessions/revoke', const {});
    return (data['revokedSessions'] as num?)?.toInt() ?? 0;
  }

  Future<String> requestUserPasswordReset(String userId) async {
    final data = await _api.post('/users/$userId/password-reset', const {});
    return '${data['resetToken'] ?? ''}';
  }

  Future<List<AppRole>> roles() async {
    final rows = await _api.getList('/roles');
    return rows.map(AppRole.fromJson).toList();
  }

  Future<List<AppPermission>> permissions() async {
    final rows = await _api.getList('/permissions');
    return rows.map(AppPermission.fromJson).toList();
  }

  Future<AppRole> createRole({
    required String name,
    required List<String> permissionIds,
  }) async {
    final data = await _api.post('/roles', {
      'name': name.trim(),
      'permissionIds': permissionIds,
    });
    return AppRole.fromJson(data);
  }

  Future<AppRole> updateRole({
    required String roleId,
    required String name,
    required List<String> permissionIds,
  }) async {
    final data = await _api.patch('/roles/$roleId', {
      'name': name.trim(),
      'permissionIds': permissionIds,
    });
    return AppRole.fromJson(data);
  }

  Future<Branch> createBranch({
    required String code,
    required String name,
    required String address,
    String? managerUserId,
  }) async {
    final data = await _api.post('/branches', {
      'code': code.trim(),
      'name': name.trim(),
      'address': address.trim(),
      if (managerUserId != null && managerUserId.isNotEmpty)
        'managerUserId': managerUserId,
      'status': 'active',
    });
    return Branch.fromJson(data);
  }

  Future<Branch> updateBranch({
    required String branchId,
    required String code,
    required String name,
    required String address,
    String? managerUserId,
    required String status,
  }) async {
    final data = await _api.patch('/branches/$branchId', {
      'code': code.trim(),
      'name': name.trim(),
      'address': address.trim(),
      'managerUserId': managerUserId,
      'status': status,
    });
    return Branch.fromJson(data);
  }

  /// The role ids assigned to a user (names resolved via [roles] in the UI).
  Future<List<String>> userRoleIds(String userId) async {
    final data = await _api.get('/users/$userId/roles');
    final ids = data['roleIds'];
    return ids is List ? ids.map((e) => '$e').toList() : const [];
  }

  /// A member statement over [from]..[to] (defaults to the start of the
  /// current year through today), used to drill into a fund's transactions.
  Future<MemberStatement> memberStatement(
    String memberId, {
    DateTime? from,
    DateTime? to,
  }) async {
    final query = <String, dynamic>{};
    if (from != null) query['from'] = _isoDate(from);
    if (to != null) query['to'] = _isoDate(to);
    final data =
        await _api.get(_withQuery('/members/$memberId/statement', query));
    return MemberStatement.fromJson(data);
  }

  /// A member's loan ledger: each loan's disbursement plus its repayment
  /// deposits, newest first.
  Future<List<LoanLedgerEntry>> memberLoanLedger(String memberId) async {
    final loans = await memberLoans(memberId);
    final entries = <LoanLedgerEntry>[];
    for (final loan in loans) {
      if (loan.disbursedAt.isNotEmpty) {
        entries.add(LoanLedgerEntry(
          date: loan.disbursedAt,
          kind: 'disbursement',
          product: loan.product,
          amount: loan.amount,
          reference: 'Loan disbursed',
          status: loan.status,
        ));
      }
      final repays = await repayments(loan.id);
      for (final r in repays) {
        entries.add(LoanLedgerEntry(
          date: r.receivedAt,
          kind: 'repayment',
          product: loan.product,
          amount: r.amount,
          reference: r.reference.isEmpty ? Fmt.label(r.channel) : r.reference,
          status: r.status,
        ));
      }
    }
    entries.sort((a, b) => b.date.compareTo(a.date));
    return entries;
  }

  String _isoDate(DateTime d) =>
      '${d.year.toString().padLeft(4, '0')}-${d.month.toString().padLeft(2, '0')}-${d.day.toString().padLeft(2, '0')}';

  String _withQuery(String path, Map<String, dynamic> query) {
    if (query.isEmpty) return path;
    final qs = query.entries
        .map((e) => '${e.key}=${Uri.encodeQueryComponent('${e.value}')}')
        .join('&');
    return '$path?$qs';
  }

  /// Interest booked per year, derived from the loan book. Interest is
  /// attributed to the year a loan was disbursed (falling back to created).
  Future<List<InterestYear>> interestByYear() async {
    final all = await loans();
    final byYear = <int, List<num>>{}; // year -> [interest, principal, count]
    for (final l in all) {
      if (l.status == 'rejected' || l.status == 'cancelled') continue;
      final y = _yearOf(l);
      if (y == null) continue;
      final acc = byYear.putIfAbsent(y, () => [0, 0, 0]);
      acc[0] += l.interestAmount;
      acc[1] += l.amount;
      acc[2] += 1;
    }
    final years = byYear.keys.toList()..sort((a, b) => b.compareTo(a));
    return years
        .map((y) => InterestYear(
              year: y,
              interest: byYear[y]![0],
              principal: byYear[y]![1],
              loanCount: byYear[y]![2].toInt(),
            ))
        .toList();
  }

  int? _yearOf(Loan l) {
    final d =
        DateTime.tryParse(l.disbursedAt) ?? DateTime.tryParse(l.createdAt);
    return d?.toLocal().year;
  }

  Future<List<BankAccountSubmission>> bankAccountSubmissions() async =>
      (await _api.getList('/sacco-payment-accounts'))
          .where((row) => '${row['channel']}' == 'bank')
          .map(BankAccountSubmission.fromJson)
          .toList();

  Future<BankAccountSubmission> createBankAccountSubmission({
    required String accountName,
    required String accountNumber,
    required String bankName,
    required String branch,
  }) async =>
      BankAccountSubmission.fromJson(
        await _api.post('/sacco-payment-accounts', {
          'channel': 'bank',
          'accountName': accountName.trim(),
          'accountNumber': accountNumber.trim(),
          'bankName': bankName.trim(),
          'branch': branch.trim(),
          'active': true,
        }),
      );

  Future<BankAccountSubmission> submitBankDocument({
    required String accountId,
    required Uint8List bytes,
    required String filename,
    required String contentType,
  }) async =>
      BankAccountSubmission.fromJson(
        await _api.postFile(
          '/sacco-payment-accounts/$accountId/bank-document',
          bytes: bytes,
          filename: filename,
          contentType: contentType,
        ),
      );

  Future<DocumentBytes> bankDocumentContent(String accountId) =>
      _api.getBytes('/sacco-payment-accounts/$accountId/bank-document');

  Future<List<OrganizationKycDocument>> organizationKycDocuments() async =>
      (await _api.getList('/tenant-kyc-documents'))
          .map(OrganizationKycDocument.fromJson)
          .toList();

  Future<OrganizationKycReadiness> organizationKycReadiness() async =>
      OrganizationKycReadiness.fromJson(
        await _api.get('/tenant-kyc-documents/readiness'),
      );

  Future<DocumentBytes> organizationKycDocumentContent(String documentId) =>
      _api.getBytes('/tenant-kyc-documents/$documentId/content');

  Future<OrganizationKycDocument> submitOrganizationKycDocument({
    required String documentType,
    required Uint8List bytes,
    required String filename,
    required String contentType,
    String certificateNumber = '',
    String issuingAuthority = '',
    String issueDate = '',
    String expiryDate = '',
  }) async =>
      OrganizationKycDocument.fromJson(
        await _api.postFile(
          '/tenant-kyc-documents?documentType=$documentType',
          bytes: bytes,
          filename: filename,
          contentType: contentType,
          fields: {
            if (certificateNumber.trim().isNotEmpty)
              'certificateNumber': certificateNumber.trim(),
            if (issuingAuthority.trim().isNotEmpty)
              'issuingAuthority': issuingAuthority.trim(),
            if (issueDate.trim().isNotEmpty) 'issueDate': issueDate.trim(),
            if (expiryDate.trim().isNotEmpty) 'expiryDate': expiryDate.trim(),
          },
        ),
      );

  Future<List<AccountingPeriodRecord>> accountingPeriods() async =>
      (await _api.getList('/accounting-periods'))
          .map(AccountingPeriodRecord.fromJson)
          .toList();

  Future<AccountingPeriodRecord> createAccountingPeriod(String period) async =>
      AccountingPeriodRecord.fromJson(
        await _api.post('/accounting-periods', {'period': period.trim()}),
      );

  Future<AccountingPeriodRecord> setAccountingPeriodStatus({
    required String id,
    required String status,
  }) async =>
      AccountingPeriodRecord.fromJson(
        await _api.patch('/accounting-periods/$id/status', {'status': status}),
      );

  Future<List<FixedAssetRecord>> fixedAssets() async =>
      (await _api.getList('/assets')).map(FixedAssetRecord.fromJson).toList();

  Future<List<FixedAssetLifecycleEvent>> fixedAssetLifecycle(
          String assetId) async =>
      (await _api.getList('/assets/$assetId/lifecycle'))
          .map(FixedAssetLifecycleEvent.fromJson)
          .toList();

  Future<FixedAssetRecord> createFixedAsset({
    required String name,
    required String category,
    required num cost,
    required num salvageValue,
    required int usefulLifeMonths,
    required String purchaseDate,
    required String channel,
    required String reference,
    required String location,
  }) async =>
      FixedAssetRecord.fromJson(await _api.post('/assets', {
        'name': name.trim(),
        'category': category,
        'assetAccountCode': '1300',
        'cost': cost,
        'salvageValue': salvageValue,
        'usefulLifeMonths': usefulLifeMonths,
        'purchaseDate': purchaseDate,
        'depreciationStartDate': '${purchaseDate.substring(0, 7)}-01',
        'channel': channel,
        if (reference.trim().isNotEmpty) 'reference': reference.trim(),
        if (location.trim().isNotEmpty) 'location': location.trim(),
      }));

  Future<FixedAssetRecord> updateFixedAssetLifecycle({
    required String assetId,
    required String action,
    num? amount,
    String? effectiveDate,
    String? channel,
    required String idempotencyKey,
    String? location,
    String? custodianUserId,
    String? notes,
  }) async =>
      FixedAssetRecord.fromJson(
        await _api.patch('/assets/$assetId/lifecycle', {
          'action': action,
          if (amount != null) 'amount': amount,
          if (effectiveDate != null && effectiveDate.isNotEmpty)
            'effectiveDate': effectiveDate,
          if (channel != null && channel.isNotEmpty) 'channel': channel,
          'idempotencyKey': idempotencyKey,
          if (location != null && location.trim().isNotEmpty)
            'location': location.trim(),
          if (custodianUserId != null && custodianUserId.trim().isNotEmpty)
            'custodianUserId': custodianUserId.trim(),
          if (notes != null && notes.trim().isNotEmpty) 'notes': notes.trim(),
        }),
      );

  Future<MigrationTemplate> migrationTemplate(String path) async =>
      MigrationTemplate.fromJson(await _api.get(path));

  Future<MigrationImportResult> runMigrationImport({
    required String path,
    required List<Map<String, dynamic>> rows,
    required bool dryRun,
  }) async =>
      MigrationImportResult.fromJson(await _api.post(path, {
        'dryRun': dryRun,
        'rows': rows,
      }));

  Future<FundDepositReport> fundDepositReport() async =>
      FundDepositReport.fromJson(await _api.get('/reports/fund-deposits'));
}

class OrganizationKycDocument {
  const OrganizationKycDocument({
    required this.id,
    required this.documentType,
    required this.originalName,
    required this.verificationStatus,
    required this.reviewReason,
    required this.certificateNumber,
    required this.issuingAuthority,
    required this.issueDate,
    required this.expiryDate,
    required this.supersededByDocumentId,
    required this.expired,
  });

  final String id;
  final String documentType;
  final String originalName;
  final String verificationStatus;
  final String reviewReason;
  final String certificateNumber;
  final String issuingAuthority;
  final String issueDate;
  final String expiryDate;
  final String supersededByDocumentId;
  final bool expired;

  factory OrganizationKycDocument.fromJson(Map<String, dynamic> json) =>
      OrganizationKycDocument(
        id: '${json['id'] ?? ''}',
        documentType: '${json['documentType'] ?? ''}',
        originalName: '${json['originalName'] ?? ''}',
        verificationStatus: '${json['verificationStatus'] ?? 'pending_review'}',
        reviewReason: '${json['reviewReason'] ?? ''}',
        certificateNumber: '${json['certificateNumber'] ?? ''}',
        issuingAuthority: '${json['issuingAuthority'] ?? ''}',
        issueDate: '${json['issueDate'] ?? ''}',
        expiryDate: '${json['expiryDate'] ?? ''}',
        supersededByDocumentId: '${json['supersededByDocumentId'] ?? ''}',
        expired: json['expired'] == true,
      );
}

class OrganizationKycReadiness {
  const OrganizationKycReadiness({
    required this.ready,
    required this.missingRequirements,
  });

  final bool ready;
  final List<String> missingRequirements;

  factory OrganizationKycReadiness.fromJson(Map<String, dynamic> json) =>
      OrganizationKycReadiness(
        ready: json['ready'] == true,
        missingRequirements: (json['missingRequirements'] as List? ?? const [])
            .map((item) => '$item')
            .toList(),
      );
}

class BankAccountSubmission {
  const BankAccountSubmission({
    required this.id,
    required this.accountName,
    required this.accountNumber,
    required this.bankName,
    required this.branch,
    required this.verificationStatus,
    required this.bankDocumentPresent,
    required this.bankDocumentOriginalName,
    required this.reviewReason,
    required this.active,
  });

  final String id;
  final String accountName;
  final String accountNumber;
  final String bankName;
  final String branch;
  final String verificationStatus;
  final bool bankDocumentPresent;
  final String bankDocumentOriginalName;
  final String reviewReason;
  final bool active;

  factory BankAccountSubmission.fromJson(Map<String, dynamic> json) =>
      BankAccountSubmission(
        id: '${json['id'] ?? ''}',
        accountName: '${json['accountName'] ?? ''}',
        accountNumber: '${json['accountNumber'] ?? ''}',
        bankName: '${json['bankName'] ?? ''}',
        branch: '${json['branch'] ?? ''}',
        verificationStatus: '${json['verificationStatus'] ?? 'not_submitted'}',
        bankDocumentPresent: json['bankDocumentPresent'] == true,
        bankDocumentOriginalName: '${json['bankDocumentOriginalName'] ?? ''}',
        reviewReason: '${json['reviewReason'] ?? ''}',
        active: json['active'] != false,
      );
}
