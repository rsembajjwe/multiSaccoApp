num _num(dynamic v) => v is num ? v : num.tryParse('${v ?? 0}') ?? 0;
int _int(dynamic v) => _num(v).toInt();

class StaffSession {
  const StaffSession({
    required this.token,
    required this.userId,
    required this.userName,
    required this.email,
    required this.phone,
    required this.roleNames,
    required this.permissions,
    required this.saccoName,
    required this.tenantId,
    this.expiresAt,
    this.currency = 'UGX',
    this.currencyDigits = 0,
  });

  final String token;
  final String userId;
  final String userName;
  final String email;
  final String phone;
  final List<String> roleNames;
  final List<String> permissions;
  final String saccoName;
  final String tenantId;
  final DateTime? expiresAt;
  final String currency;
  final int currencyDigits;

  bool can(String permission) => permissions.contains(permission);
  bool canAny(List<String> perms) => perms.any(permissions.contains);

  static List<String> _strList(dynamic v) => v is List
      ? v.map((e) => '$e').where((e) => e.isNotEmpty).toList()
      : const [];

  factory StaffSession.fromLogin(Map<String, dynamic> j) {
    final user = j['user'] as Map<String, dynamic>?;
    final tenant = j['tenant'] as Map<String, dynamic>?;
    return StaffSession(
      token: '${j['token'] ?? ''}',
      userId: '${user?['id'] ?? ''}',
      userName:
          '${user?['fullName'] ?? user?['name'] ?? user?['username'] ?? ''}',
      email: '${user?['email'] ?? ''}',
      phone: '${user?['phone'] ?? ''}',
      roleNames: _strList(j['roleNames']),
      permissions: _strList(j['permissionIds']),
      saccoName: '${tenant?['name'] ?? tenant?['saccoName'] ?? ''}',
      tenantId: '${user?['tenantId'] ?? tenant?['id'] ?? ''}',
      expiresAt: DateTime.tryParse('${j['expiresAt'] ?? ''}'),
      currency: '${tenant?['currencyCode'] ?? 'UGX'}'.isEmpty
          ? 'UGX'
          : '${tenant?['currencyCode'] ?? 'UGX'}',
      currencyDigits: _int(tenant?['currencyDigits'] ?? 0),
    );
  }
}

class SaccoProfile {
  const SaccoProfile({
    required this.id,
    required this.tenantId,
    required this.legalName,
    required this.email,
    required this.phone,
    required this.website,
    required this.loanInterestRate,
    required this.loanMaxDsrPercent,
    required this.loanApprovalSingleMax,
    required this.loanApprovalDualMax,
    required this.loanInterestMethod,
    required this.loanPenaltyRate,
    required this.logoDataUrl,
    required this.membershipSubscriptionAmount,
    required this.savingsCyclePeriod,
    required this.savingsCycleStartMonth,
    required this.savingsCycleStartDay,
    required this.savingsWithdrawalWindowDays,
  });

  final String id;
  final String tenantId;
  final String legalName;
  final String email;
  final String phone;
  final String website;
  final num loanInterestRate;
  final int loanMaxDsrPercent;
  final num loanApprovalSingleMax;
  final num loanApprovalDualMax;
  final String loanInterestMethod;
  final num loanPenaltyRate;
  final String logoDataUrl;
  final num membershipSubscriptionAmount;
  final String savingsCyclePeriod;
  final int savingsCycleStartMonth;
  final int savingsCycleStartDay;
  final int savingsWithdrawalWindowDays;

  factory SaccoProfile.fromJson(Map<String, dynamic> j) => SaccoProfile(
        id: _str(j['id']),
        tenantId: _str(j['tenantId']),
        legalName: _str(j['legalName']),
        email: _str(j['email']),
        phone: _str(j['phone']),
        website: _str(j['website']),
        loanInterestRate: _num(j['loanInterestRate']),
        loanMaxDsrPercent: _int(j['loanMaxDsrPercent'] ?? 100),
        loanApprovalSingleMax: _num(j['loanApprovalSingleMax'] ?? 500000),
        loanApprovalDualMax: _num(j['loanApprovalDualMax'] ?? 5000000),
        loanInterestMethod: _str(j['loanInterestMethod']).isEmpty
            ? 'flat'
            : _str(j['loanInterestMethod']),
        loanPenaltyRate: _num(j['loanPenaltyRate']),
        logoDataUrl: _str(j['logoDataUrl']),
        membershipSubscriptionAmount: _num(j['membershipSubscriptionAmount']),
        savingsCyclePeriod: _str(j['savingsCyclePeriod']).isEmpty
            ? 'continuous'
            : _str(j['savingsCyclePeriod']),
        savingsCycleStartMonth: _int(j['savingsCycleStartMonth'] ?? 1),
        savingsCycleStartDay: _int(j['savingsCycleStartDay'] ?? 1),
        savingsWithdrawalWindowDays:
            _int(j['savingsWithdrawalWindowDays'] ?? 30),
      );
}

class SmsSchedule {
  const SmsSchedule({
    required this.id,
    required this.title,
    required this.mode,
    required this.status,
    required this.scheduledAt,
    required this.estimatedCredits,
    required this.recipients,
    required this.creditsUsed,
    required this.emailEnabled,
    required this.emailRecipients,
    required this.failureReason,
  });

  final String id;
  final String title;
  final String mode;
  final String status;
  final DateTime? scheduledAt;
  final int estimatedCredits;
  final int recipients;
  final int creditsUsed;
  final bool emailEnabled;
  final int emailRecipients;
  final String failureReason;

  factory SmsSchedule.fromJson(Map<String, dynamic> j) => SmsSchedule(
        id: _str(j['id']),
        title: _str(j['title']),
        mode: _str(j['mode']),
        status: _str(j['status']),
        scheduledAt: DateTime.tryParse(_str(j['scheduledAt'])),
        estimatedCredits: _int(j['estimatedCredits']),
        recipients: _int(j['recipients']),
        creditsUsed: _int(j['creditsUsed']),
        emailEnabled: j['emailEnabled'] == true,
        emailRecipients: _int(j['emailRecipients']),
        failureReason: _str(j['failureReason']),
      );
}

class MfaChallenge {
  const MfaChallenge({
    required this.challengeId,
    required this.deliveryChannel,
    required this.demoCode,
    this.expiresAt,
  });

  final String challengeId;
  final String deliveryChannel;
  final String demoCode;
  final DateTime? expiresAt;

  factory MfaChallenge.fromJson(Map<String, dynamic> j) => MfaChallenge(
        challengeId: '${j['challengeId'] ?? ''}',
        deliveryChannel: '${j['deliveryChannel'] ?? ''}',
        demoCode: '${j['demoCode'] ?? ''}',
        expiresAt: DateTime.tryParse('${j['expiresAt'] ?? ''}'),
      );
}

class FirstLoginRequirement {
  const FirstLoginRequirement({required this.verificationChannel});
  final String verificationChannel;

  factory FirstLoginRequirement.fromJson(Map<String, dynamic> j) =>
      FirstLoginRequirement(
        verificationChannel: '${j['verificationChannel'] ?? ''}',
      );
}

/// Result of a login attempt: a session, MFA challenge, or password change.
class LoginOutcome {
  const LoginOutcome({this.session, this.mfa, this.firstLogin});
  final StaffSession? session;
  final MfaChallenge? mfa;
  final FirstLoginRequirement? firstLogin;
  bool get needsMfa => mfa != null;
  bool get needsPasswordChange => firstLogin != null;
}

class SaccoStatus {
  const SaccoStatus({
    required this.members,
    required this.activeMembers,
    required this.pendingPostings,
    required this.openLoans,
    required this.openComplaints,
    required this.totalSavings,
    required this.totalShares,
    required this.totalWelfare,
    required this.cashOnHand,
    required this.loanPortfolio,
    this.loanTaken = 0,
    required this.memberFunds,
    required this.smsBalance,
    required this.smsRate,
  });

  final int members;
  final int activeMembers;
  final int pendingPostings;
  final int openLoans;
  final int openComplaints;
  final num totalSavings;
  final num totalShares;
  final num totalWelfare;
  final num cashOnHand;
  final num loanTaken;
  final num loanPortfolio;
  final List<FundBalanceSummary> memberFunds;
  final int smsBalance;
  final num smsRate;

  factory SaccoStatus.fromJson(Map<String, dynamic> j) {
    final c = (j['counts'] as Map?) ?? const {};
    final f = (j['financials'] as Map?) ?? const {};
    return SaccoStatus(
      members: _int(c['members']),
      activeMembers: _int(c['activeMembers']),
      pendingPostings: _int(c['pendingFinancialTransactions']),
      openLoans: _int(c['openLoans']),
      openComplaints: _int(c['openComplaints']),
      totalSavings: _num(f['totalSavings']),
      totalShares: _num(f['totalShares']),
      totalWelfare: _num(f['totalWelfare']),
      cashOnHand: _num(f['cashOnHand']),
      loanTaken: _num(f['loanTaken']),
      loanPortfolio: _num(f['loanPortfolio']),
      memberFunds: (f['memberFunds'] as List? ?? const [])
          .whereType<Map<String, dynamic>>()
          .map(FundBalanceSummary.fromJson)
          .toList(),
      smsBalance: _int(f['smsBalance']),
      smsRate: _num(f['smsRate']),
    );
  }
}

class FundBalanceSummary {
  const FundBalanceSummary({
    required this.code,
    required this.name,
    required this.basis,
    required this.system,
    required this.balance,
  });

  final String code;
  final String name;
  final String basis;
  final bool system;
  final num balance;

  factory FundBalanceSummary.fromJson(Map<String, dynamic> j) =>
      FundBalanceSummary(
        code: _str(j['code']),
        name: _str(j['name']),
        basis: _str(j['basis']),
        system: j['system'] == true,
        balance: _num(j['balance']),
      );
}

String _str(dynamic v) => v == null ? '' : '$v';
String? _strn(dynamic v) {
  if (v == null) return null;
  final t = '$v';
  return t.isEmpty ? null : t;
}

List<String> _strListTop(dynamic v) => v is List
    ? v.map((e) => '$e').where((e) => e.isNotEmpty).toList()
    : const <String>[];

/// A member with their financial balances (from GET /members[/{id}]).
class Member {
  const Member({
    required this.id,
    required this.branchId,
    required this.nationalId,
    required this.membershipNo,
    required this.fullName,
    required this.memberType,
    required this.phone,
    required this.whatsapp,
    required this.email,
    required this.address,
    required this.status,
    required this.kycStatus,
    this.kycReviewedByUserId = '',
    this.kycReviewedAt = '',
    this.kycReviewDueAt = '',
    this.kycDecisionReason = '',
    required this.joiningDate,
    required this.savings,
    required this.shares,
    required this.welfare,
    this.loanBalance = 0,
    this.loanStatus = 'none',
    this.guaranteedLoanBalance = 0,
    this.guaranteeCapacity = 0,
  });

  final String id;
  final String branchId;
  final String nationalId;
  final String membershipNo;
  final String fullName;
  final String memberType;
  final String phone;
  final String whatsapp;
  final String email;
  final String address;
  final String status;
  final String kycStatus;
  final String kycReviewedByUserId;
  final String kycReviewedAt;
  final String kycReviewDueAt;
  final String kycDecisionReason;
  final String joiningDate;
  final num savings;
  final num shares;
  final num welfare;
  final num loanBalance;
  final String loanStatus;
  final num guaranteedLoanBalance;
  final num guaranteeCapacity;

  num get totalWorth => savings + shares + welfare;

  num balanceForFund(String code, Map<String, num> fundBalances) {
    return switch (code) {
      'savings' => savings,
      'shares' => shares,
      'welfare' => welfare,
      _ => fundBalances[code] ?? 0,
    };
  }

  factory Member.fromJson(Map<String, dynamic> j) => Member(
        id: _str(j['id'] ?? j['memberId']),
        branchId: _str(j['branchId']),
        nationalId: _str(j['nationalId']),
        membershipNo: _str(j['membershipNo']),
        fullName: _str(j['fullName']),
        memberType: _str(j['memberType']),
        phone: _str(j['phone']),
        whatsapp: _str(j['whatsapp']),
        email: _str(j['email']),
        address: _str(j['address']),
        status: _str(j['status']),
        kycStatus: _str(j['kycStatus']),
        kycReviewedByUserId: _str(j['kycReviewedByUserId']),
        kycReviewedAt: _str(j['kycReviewedAt']),
        kycReviewDueAt: _str(j['kycReviewDueAt']),
        kycDecisionReason: _str(j['kycDecisionReason']),
        joiningDate: _str(j['joiningDate']),
        savings: _num(j['savingsBalance']),
        shares: _num(j['sharesBalance']),
        welfare: _num(j['welfareBalance']),
        loanBalance: _num(j['loanBalance'] ?? j['openLoanBalance']),
        loanStatus: _str(j['loanStatus']).isEmpty
            ? (_num(j['loanBalance'] ?? j['openLoanBalance']) > 0
                ? 'active'
                : 'none')
            : _str(j['loanStatus']),
        guaranteedLoanBalance: _num(j['guaranteedLoanBalance']),
        guaranteeCapacity: _num(j['guaranteeCapacity']),
      );
}

bool memberStatusAllowsLoanSelection(String status) {
  final normalized = status.trim().toLowerCase();
  return normalized.isEmpty || normalized == 'active';
}

class MemberFundBalance {
  const MemberFundBalance({
    required this.memberId,
    required this.fundCode,
    required this.balance,
    required this.updatedAt,
  });

  final String memberId;
  final String fundCode;
  final num balance;
  final String updatedAt;

  factory MemberFundBalance.fromJson(Map<String, dynamic> j) =>
      MemberFundBalance(
        memberId: _str(j['memberId']),
        fundCode: _str(j['fundCode']),
        balance: _num(j['balance']),
        updatedAt: _str(j['updatedAt']),
      );
}

/// A loan (from GET /loans).
class Loan {
  const Loan({
    required this.id,
    required this.memberId,
    required this.product,
    required this.amount,
    required this.balance,
    required this.interestRate,
    required this.interestAmount,
    required this.chargeFee,
    required this.totalPayable,
    required this.monthlyInstallment,
    required this.status,
    required this.stage,
    required this.repayments,
    required this.repaymentTotal,
    required this.scheduledInstallments,
    required this.paidInstallments,
    required this.arrearsInstallments,
    required this.arrearsAmount,
    required this.nextDueDate,
    required this.repaymentMonths,
    required this.disbursedAt,
    required this.createdAt,
    required this.purpose,
  });

  final String id;
  final String memberId;
  final String product;
  final num amount;
  final num balance;
  final num interestRate;
  final num interestAmount;
  final num chargeFee;
  final num totalPayable;
  final num monthlyInstallment;
  final String status;
  final String stage;
  final int repayments;
  final num repaymentTotal;
  final int scheduledInstallments;
  final int paidInstallments;
  final int arrearsInstallments;
  final num arrearsAmount;
  final String nextDueDate;
  final int repaymentMonths;
  final String disbursedAt;
  final String createdAt;
  final String purpose;

  bool get isOpen => status == 'active' || status == 'overdue';
  bool get inArrears => arrearsAmount > 0 || arrearsInstallments > 0;
  bool get isRecoveryEligible =>
      balance > 0 && (status == 'overdue' || inArrears);

  factory Loan.fromJson(Map<String, dynamic> j) => Loan(
        id: _str(j['id']),
        memberId: _str(j['memberId']),
        product: _str(j['product']),
        amount: _num(j['amount']),
        balance: _num(j['balance']),
        interestRate: _num(j['interestRate']),
        interestAmount: _num(j['interestAmount']),
        chargeFee: _num(j['chargeFee']),
        totalPayable: _num(j['totalPayable']),
        monthlyInstallment: _num(j['monthlyInstallment']),
        status: _str(j['status']),
        stage: _str(j['stage']),
        repayments: _int(j['repayments']),
        repaymentTotal: _num(j['repaymentTotal']),
        scheduledInstallments: _int(j['scheduledInstallments']),
        paidInstallments: _int(j['paidInstallments']),
        arrearsInstallments: _int(j['arrearsInstallments']),
        arrearsAmount: _num(j['arrearsAmount']),
        nextDueDate: _str(j['nextDueDate']),
        repaymentMonths: _int(j['repaymentMonths']),
        disbursedAt: _str(j['disbursedAt']),
        createdAt: _str(j['createdAt']),
        purpose: _str(j['purpose']),
      );
}

class FundType {
  const FundType({
    required this.id,
    required this.code,
    required this.name,
    required this.basis,
    required this.description,
    required this.system,
    required this.active,
    required this.displayOrder,
  });

  final String id;
  final String code;
  final String name;
  final String basis;
  final String description;
  final bool system;
  final bool active;
  final int displayOrder;

  factory FundType.fromJson(Map<String, dynamic> j) => FundType(
        id: _str(j['id']),
        code: _str(j['code']),
        name: _str(j['name']),
        basis: _str(j['basis']),
        description: _str(j['description']),
        system: j['system'] == true,
        active: j['active'] != false,
        displayOrder: _int(j['displayOrder']),
      );
}

class SaccoOfficial {
  const SaccoOfficial({
    required this.office,
    required this.memberId,
    required this.fullName,
  });

  final String office;
  final String memberId;
  final String fullName;

  factory SaccoOfficial.fromJson(Map<String, dynamic> json) => SaccoOfficial(
        office: _str(json['office']),
        memberId: _str(json['memberId']),
        fullName: _str(json['fullName']),
      );
}

class LoanGuarantor {
  const LoanGuarantor({
    required this.id,
    required this.loanId,
    required this.memberId,
    required this.guaranteedAmount,
    required this.status,
    required this.loan,
    required this.capacity,
    required this.guaranteeCeiling,
    required this.committedGuarantees,
  });

  final String id;
  final String loanId;
  final String memberId;
  final num guaranteedAmount;
  final String status;
  final Loan? loan;
  final num capacity;
  final num guaranteeCeiling;
  final num committedGuarantees;

  num get guaranteedLoanBalance => loan?.balance ?? guaranteedAmount;

  bool get activeCommitment =>
      status != 'rejected' && status != 'released' && status != 'cancelled';

  factory LoanGuarantor.fromJson(Map<String, dynamic> j) => LoanGuarantor(
        id: _str(j['id']),
        loanId: _str(j['loanId']),
        memberId: _str(j['memberId']),
        guaranteedAmount: _num(j['guaranteedAmount']),
        status: _str(j['status']),
        loan: j['loan'] is Map<String, dynamic>
            ? Loan.fromJson(j['loan'] as Map<String, dynamic>)
            : null,
        capacity: _num(j['capacity']),
        guaranteeCeiling: _num(j['guaranteeCeiling']),
        committedGuarantees: _num(j['committedGuarantees']),
      );
}

/// A member's loan standing for the loan form (GET /loans/member-exposure/:id),
/// computed server-side so the form need not load all members, loans and
/// guarantor requests. [openLoan] is the current uncleared loan, or null.
class MemberLoanExposure {
  const MemberLoanExposure({
    required this.memberId,
    required this.fullName,
    required this.membershipNo,
    required this.status,
    required this.savings,
    required this.shares,
    required this.welfare,
    required this.openLoanCount,
    required this.openLoanBalance,
    required this.guaranteedLoanBalance,
    required this.guaranteeCeiling,
    required this.committedGuarantees,
    required this.guaranteeCapacity,
    required this.guaranteeLabels,
    required this.openLoan,
  });

  final String memberId;
  final String fullName;
  final String membershipNo;
  final String status;
  final num savings;
  final num shares;
  final num welfare;
  final int openLoanCount;
  final num openLoanBalance;
  final num guaranteedLoanBalance;
  final num guaranteeCeiling;
  final num committedGuarantees;
  final num guaranteeCapacity;
  final List<String> guaranteeLabels;
  final Loan? openLoan;

  bool get hasOpenLoan => openLoan != null;
  num get totalLoanExposure => openLoanBalance + guaranteedLoanBalance;

  factory MemberLoanExposure.fromJson(Map<String, dynamic> j) =>
      MemberLoanExposure(
        memberId: _str(j['memberId']),
        fullName: _str(j['fullName']),
        membershipNo: _str(j['membershipNo']),
        status: _str(j['status']),
        savings: _num(j['savingsBalance']),
        shares: _num(j['sharesBalance']),
        welfare: _num(j['welfareBalance']),
        openLoanCount: _int(j['openLoanCount']),
        openLoanBalance: _num(j['openLoanBalance']),
        guaranteedLoanBalance: _num(j['guaranteedLoanBalance']),
        guaranteeCeiling: _num(j['guaranteeCeiling']),
        committedGuarantees: _num(j['committedGuarantees']),
        guaranteeCapacity: _num(j['guaranteeCapacity']),
        guaranteeLabels: (j['guaranteeLabels'] as List<dynamic>? ?? const [])
            .map((e) => '$e')
            .toList(),
        openLoan: j['openLoan'] is Map<String, dynamic>
            ? Loan.fromJson(j['openLoan'] as Map<String, dynamic>)
            : null,
      );
}

/// Aggregate loan-portfolio figures for the Reports screen
/// (GET /loans/portfolio-summary), so Reports need not load every loan.
class LoanPortfolioSummary {
  const LoanPortfolioSummary({
    required this.openLoanCount,
    required this.disbursedOpen,
    required this.outstandingOpen,
    required this.arrearsCount,
    required this.arrearsAmount,
    required this.interestTotal,
  });

  final int openLoanCount;
  final num disbursedOpen;
  final num outstandingOpen;
  final int arrearsCount;
  final num arrearsAmount;
  final num interestTotal;

  factory LoanPortfolioSummary.fromJson(Map<String, dynamic> j) =>
      LoanPortfolioSummary(
        openLoanCount: _int(j['openLoanCount']),
        disbursedOpen: _num(j['disbursedOpen']),
        outstandingOpen: _num(j['outstandingOpen']),
        arrearsCount: _int(j['arrearsCount']),
        arrearsAmount: _num(j['arrearsAmount']),
        interestTotal: _num(j['interestTotal']),
      );
}

class LoanExtension {
  const LoanExtension({
    required this.id,
    required this.tenantId,
    required this.loanId,
    required this.additionalMonths,
    required this.chargeFee,
    required this.reason,
    required this.requestedByMember,
    required this.recordedByUserId,
    required this.createdAt,
  });

  final String id;
  final String tenantId;
  final String loanId;
  final int additionalMonths;
  final num chargeFee;
  final String reason;
  final bool requestedByMember;
  final String recordedByUserId;
  final String createdAt;

  factory LoanExtension.fromJson(Map<String, dynamic> j) => LoanExtension(
        id: _str(j['id']),
        tenantId: _str(j['tenantId']),
        loanId: _str(j['loanId']),
        additionalMonths: _int(j['additionalMonths']),
        chargeFee: _num(j['chargeFee']),
        reason: _str(j['reason']),
        requestedByMember: j['requestedByMember'] != false,
        recordedByUserId: _str(j['recordedByUserId']),
        createdAt: _str(j['createdAt']),
      );
}

/// A single loan repayment (from GET /loans/{id}/repayments).
class LoanRepayment {
  const LoanRepayment({
    required this.id,
    required this.loanId,
    required this.memberId,
    required this.amount,
    required this.channel,
    required this.reference,
    required this.narration,
    required this.status,
    required this.receivedAt,
    required this.approvedAt,
  });

  final String id;
  final String loanId;
  final String memberId;
  final num amount;
  final String channel;
  final String reference;
  final String narration;
  final String status;
  final String receivedAt;
  final String approvedAt;

  factory LoanRepayment.fromJson(Map<String, dynamic> j) => LoanRepayment(
        id: _str(j['id']),
        loanId: _str(j['loanId']),
        memberId: _str(j['memberId']),
        amount: _num(j['amount']),
        channel: _str(j['channel']),
        reference: _str(j['reference']),
        narration: _str(j['narration']),
        status: _str(j['status']),
        receivedAt: _str(j['receivedAt']),
        approvedAt: _str(j['approvedAt']),
      );
}

class LoanRecoveryAllocation {
  const LoanRecoveryAllocation({
    required this.id,
    required this.sourceMemberId,
    required this.sourceMemberName,
    required this.sourceMembershipNo,
    required this.sourceType,
    required this.guarantorId,
    required this.amount,
    required this.availableSavingsAtProposal,
    required this.guaranteeLimitAtProposal,
    required this.status,
    required this.financialTransactionId,
    required this.loanRepaymentId,
  });

  final String id;
  final String sourceMemberId;
  final String sourceMemberName;
  final String sourceMembershipNo;
  final String sourceType;
  final String guarantorId;
  final num amount;
  final num availableSavingsAtProposal;
  final num guaranteeLimitAtProposal;
  final String status;
  final String financialTransactionId;
  final String loanRepaymentId;

  factory LoanRecoveryAllocation.fromJson(Map<String, dynamic> j) =>
      LoanRecoveryAllocation(
        id: _str(j['id']),
        sourceMemberId: _str(j['sourceMemberId']),
        sourceMemberName: _str(j['sourceMemberName']),
        sourceMembershipNo: _str(j['sourceMembershipNo']),
        sourceType: _str(j['sourceType']),
        guarantorId: _str(j['guarantorId']),
        amount: _num(j['amount']),
        availableSavingsAtProposal: _num(j['availableSavingsAtProposal']),
        guaranteeLimitAtProposal: _num(j['guaranteeLimitAtProposal']),
        status: _str(j['status']),
        financialTransactionId: _str(j['financialTransactionId']),
        loanRepaymentId: _str(j['loanRepaymentId']),
      );
}

class LoanAppraisal {
  const LoanAppraisal({
    required this.id,
    required this.appraisedByUserId,
    required this.recommendation,
    required this.recommendedAmount,
    required this.recommendedTermMonths,
    required this.notes,
    required this.createdAt,
  });

  final String id;
  final String appraisedByUserId;
  final String recommendation;
  final num recommendedAmount;
  final int recommendedTermMonths;
  final String notes;
  final String createdAt;

  factory LoanAppraisal.fromJson(Map<String, dynamic> json) => LoanAppraisal(
        id: _str(json['id']),
        appraisedByUserId: _str(json['appraisedByUserId']),
        recommendation: _str(json['recommendation']),
        recommendedAmount: _num(json['recommendedAmount']),
        recommendedTermMonths: _int(json['recommendedTermMonths']),
        notes: _str(json['notes']),
        createdAt: _str(json['createdAt']),
      );
}

class LoanRecoveryCase {
  const LoanRecoveryCase({
    required this.id,
    required this.loanId,
    required this.reference,
    required this.status,
    required this.reason,
    required this.recoveryMethod,
    required this.noticeReference,
    required this.noticeServedAt,
    required this.graceEndsAt,
    required this.outstandingAtProposal,
    required this.borrowerSavingsProposed,
    required this.guarantorSavingsProposed,
    required this.totalProposed,
    required this.remainingAfterProposal,
    required this.makerUserId,
    required this.checkerUserId,
    required this.createdAt,
    required this.allocations,
  });

  final String id;
  final String loanId;
  final String reference;
  final String status;
  final String reason;
  final String recoveryMethod;
  final String noticeReference;
  final String noticeServedAt;
  final String graceEndsAt;
  final num outstandingAtProposal;
  final num borrowerSavingsProposed;
  final num guarantorSavingsProposed;
  final num totalProposed;
  final num remainingAfterProposal;
  final String makerUserId;
  final String checkerUserId;
  final String createdAt;
  final List<LoanRecoveryAllocation> allocations;

  factory LoanRecoveryCase.fromJson(Map<String, dynamic> j) => LoanRecoveryCase(
        id: _str(j['id']),
        loanId: _str(j['loanId']),
        reference: _str(j['reference']),
        status: _str(j['status']),
        reason: _str(j['reason']),
        recoveryMethod: _str(j['recoveryMethod']),
        noticeReference: _str(j['noticeReference']),
        noticeServedAt: _str(j['noticeServedAt']),
        graceEndsAt: _str(j['graceEndsAt']),
        outstandingAtProposal: _num(j['outstandingAtProposal']),
        borrowerSavingsProposed: _num(j['borrowerSavingsProposed']),
        guarantorSavingsProposed: _num(j['guarantorSavingsProposed']),
        totalProposed: _num(j['totalProposed']),
        remainingAfterProposal: _num(j['remainingAfterProposal']),
        makerUserId: _str(j['makerUserId']),
        checkerUserId: _str(j['checkerUserId']),
        createdAt: _str(j['createdAt']),
        allocations: (j['allocations'] as List<dynamic>? ?? const [])
            .whereType<Map<String, dynamic>>()
            .map(LoanRecoveryAllocation.fromJson)
            .toList(),
      );
}

/// The SACCO's platform subscription (from GET /api/v1/subscriptions).
class Subscription {
  const Subscription({
    required this.id,
    required this.packageId,
    required this.status,
    required this.lifecycleState,
    required this.invoice,
    required this.amount,
    required this.paid,
    required this.memberCount,
    required this.billableMembers,
    required this.paidMemberCapacity,
    required this.inactiveMemberOverflow,
    required this.unitPrice,
    required this.tierLabel,
    required this.billingDescription,
    required this.expiry,
    required this.daysToExpiry,
  });

  final String id;
  final String packageId;
  final String status;
  final String lifecycleState;
  final String invoice;
  final num amount;
  final num paid;
  final int memberCount;
  final int billableMembers;
  final int paidMemberCapacity;
  final int inactiveMemberOverflow;
  final num unitPrice;
  final String tierLabel;
  final String billingDescription;
  final String expiry;
  final int? daysToExpiry;

  num get balanceDue => (amount - paid) < 0 ? 0 : (amount - paid);
  int get uncoveredMembers => memberCount - paidMemberCapacity < 0
      ? 0
      : memberCount - paidMemberCapacity;

  factory Subscription.fromJson(Map<String, dynamic> j) => Subscription(
        id: _str(j['id']),
        packageId: _str(j['packageId']),
        status: _str(j['status']),
        lifecycleState: _str(j['lifecycleState']),
        invoice: _str(j['invoice']),
        amount: _num(j['amount']),
        paid: _num(j['paid']),
        memberCount: _int(j['memberCount']),
        billableMembers: _int(j['billableMembers']),
        paidMemberCapacity: _int(j['paidMemberCapacity']),
        inactiveMemberOverflow: _int(j['inactiveMemberOverflow']),
        unitPrice: _num(j['unitPrice']),
        tierLabel: _str(j['tierLabel']),
        billingDescription: _str(j['billingDescription']),
        expiry: _str(j['expiry']),
        daysToExpiry:
            j['daysToExpiry'] == null ? null : _int(j['daysToExpiry']),
      );
}

/// A subscription package/tier (from GET /api/v1/subscription-packages).
class SubscriptionPackage {
  const SubscriptionPackage({
    required this.id,
    required this.name,
    required this.price,
    required this.billingPeriod,
    required this.minMembers,
    required this.memberLimit,
    required this.tierLabel,
  });

  final String id;
  final String name;
  final num price;
  final String billingPeriod;
  final int minMembers;
  final int memberLimit;
  final String tierLabel;

  factory SubscriptionPackage.fromJson(Map<String, dynamic> j) =>
      SubscriptionPackage(
        id: _str(j['id']),
        name: _str(j['name']),
        price: _num(j['price']),
        billingPeriod: _str(j['billingPeriod']),
        minMembers: _int(j['minMembers']),
        memberLimit: _int(j['memberLimit']),
        tierLabel: _str(j['tierLabel']),
      );
}

/// Paid/unpaid/total member-subscription counts (GET /member-subscriptions/summary).
class MemberSubscriptionSummary {
  const MemberSubscriptionSummary({
    required this.paid,
    required this.unpaid,
    required this.total,
  });

  final int paid;
  final int unpaid;
  final int total;

  factory MemberSubscriptionSummary.fromJson(Map<String, dynamic> j) =>
      MemberSubscriptionSummary(
        paid: _int(j['paid']),
        unpaid: _int(j['unpaid']),
        total: _int(j['total']),
      );
}

class MemberSubscription {
  const MemberSubscription({
    required this.id,
    required this.tenantId,
    required this.memberId,
    required this.planName,
    required this.amount,
    required this.paid,
    required this.balanceDue,
    required this.status,
    required this.billingPeriod,
    required this.expiry,
    required this.lifecycleState,
  });

  final String id;
  final String tenantId;
  final String memberId;
  final String planName;
  final num amount;
  final num paid;
  final num balanceDue;
  final String status;
  final String billingPeriod;
  final String expiry;
  final String lifecycleState;

  bool get isPaid => balanceDue <= 0 && status == 'active';

  factory MemberSubscription.fromJson(Map<String, dynamic> j) =>
      MemberSubscription(
        id: _str(j['id']),
        tenantId: _str(j['tenantId']),
        memberId: _str(j['memberId']),
        planName: _str(j['planName']),
        amount: _num(j['amount']),
        paid: _num(j['paid']),
        balanceDue: _num(j['balanceDue']),
        status: _str(j['status']),
        billingPeriod: _str(j['billingPeriod']),
        expiry: _str(j['expiry']),
        lifecycleState: _str(j['lifecycleState']),
      );
}

/// Interest booked in a given year, derived from loans on the client.
class InterestYear {
  const InterestYear({
    required this.year,
    required this.interest,
    required this.principal,
    required this.loanCount,
  });

  final int year;
  final num interest;
  final num principal;
  final int loanCount;
}

/// A single line in a member statement (from GET /members/{id}/statement).
class StatementLine {
  const StatementLine({
    this.fundCode = '',
    this.fundSource = '',
    this.fundName = '',
    required this.type,
    required this.channel,
    required this.reference,
    required this.narration,
    required this.amount,
    this.withdrawalFee = 0,
    required this.savingsMovement,
    required this.sharesMovement,
    required this.welfareMovement,
    required this.savingsBalance,
    required this.sharesBalance,
    required this.welfareBalance,
    required this.postedAt,
  });

  final String type;
  final String channel;
  final String reference;
  final String narration;
  final num amount;
  final num withdrawalFee;
  final num savingsMovement;
  final num sharesMovement;
  final num welfareMovement;
  final num savingsBalance;
  final num sharesBalance;
  final num welfareBalance;
  final String postedAt;
  final String fundCode;
  final String fundSource;
  final String fundName;

  num get fundMovement => savingsMovement + sharesMovement + welfareMovement;

  num movementFor(String fund) => fund == 'savings'
      ? savingsMovement
      : fund == 'shares'
          ? sharesMovement
          : welfareMovement;

  num balanceFor(String fund) => fund == 'savings'
      ? savingsBalance
      : fund == 'shares'
          ? sharesBalance
          : welfareBalance;

  factory StatementLine.fromJson(Map<String, dynamic> j) => StatementLine(
        fundCode: _str(j['fundCode']),
        fundSource: _str(j['fundSource']),
        fundName: _str(j['fundName']),
        type: _str(j['type']),
        channel: _str(j['channel']),
        reference: _str(j['reference']),
        narration: _str(j['narration']),
        amount: _num(j['amount']),
        withdrawalFee: _num(j['withdrawalFee']),
        savingsMovement: _num(j['savingsMovement']),
        sharesMovement: _num(j['sharesMovement']),
        welfareMovement: _num(j['welfareMovement']),
        savingsBalance: _num(j['savingsBalance']),
        sharesBalance: _num(j['sharesBalance']),
        welfareBalance: _num(j['welfareBalance']),
        postedAt: _str(j['postedAt']),
      );
}

/// A member statement over a date range, with opening/closing fund balances.
class MemberStatement {
  const MemberStatement({
    required this.openSavings,
    required this.openShares,
    required this.openWelfare,
    required this.closeSavings,
    required this.closeShares,
    required this.closeWelfare,
    required this.lines,
    required this.csv,
    this.pendingWithdrawals = const [],
  });

  final num openSavings;
  final num openShares;
  final num openWelfare;
  final num closeSavings;
  final num closeShares;
  final num closeWelfare;
  final List<StatementLine> lines;
  final String csv;
  final List<({String reference, num amount, num fee})> pendingWithdrawals;

  num openingFor(String fund) => fund == 'savings'
      ? openSavings
      : fund == 'shares'
          ? openShares
          : openWelfare;
  num closingFor(String fund) => fund == 'savings'
      ? closeSavings
      : fund == 'shares'
          ? closeShares
          : closeWelfare;

  /// Lines that moved the given fund, newest first.
  List<StatementLine> forFund(String fund) {
    final rows = lines.where((l) => l.movementFor(fund) != 0).toList();
    rows.sort((a, b) => b.postedAt.compareTo(a.postedAt));
    return rows;
  }

  factory MemberStatement.fromJson(Map<String, dynamic> j) {
    final open = (j['openingBalances'] as Map?) ?? const {};
    final close = (j['closingBalances'] as Map?) ?? const {};
    final rawLines = (j['lines'] as List?) ?? const [];
    return MemberStatement(
      openSavings: _num(open['savings']),
      openShares: _num(open['shares']),
      openWelfare: _num(open['welfare']),
      closeSavings: _num(close['savings']),
      closeShares: _num(close['shares']),
      closeWelfare: _num(close['welfare']),
      lines: rawLines
          .whereType<Map<String, dynamic>>()
          .map(StatementLine.fromJson)
          .toList(),
      csv: _str(j['csv']),
      pendingWithdrawals: ((j['pendingWithdrawals'] as List?) ?? const [])
          .whereType<Map<String, dynamic>>()
          .map((row) => (reference: _str(row['reference']), amount: _num(row['amount']), fee: _num(row['withdrawalFee'])))
          .toList(),
    );
  }
}

/// A single entry in a member's loan ledger (disbursement or repayment).
class LoanLedgerEntry {
  const LoanLedgerEntry({
    required this.date,
    required this.kind,
    required this.product,
    required this.amount,
    required this.reference,
    required this.status,
  });

  final String date;
  final String kind; // 'disbursement' | 'repayment'
  final String product;
  final num amount;
  final String reference;
  final String status;

  bool get isDisbursement => kind == 'disbursement';
}

/// A SACCO financial transaction (from GET /financial-transactions).
class FinancialTxn {
  const FinancialTxn({
    required this.id,
    required this.memberId,
    required this.type,
    required this.channel,
    required this.amount,
    this.withdrawalFee = 0,
    required this.status,
    required this.reference,
    required this.narration,
    required this.postedAt,
    required this.createdAt,
    required this.makerUserId,
    required this.checkerUserId,
    required this.rejectionReason,
    required this.reversalReason,
    this.withdrawalAuthorizationReference = '',
  });

  final String id;
  final String memberId;
  final String type;
  final String channel;
  final num amount;
  final num withdrawalFee;
  final String status;
  final String reference;
  final String narration;
  final String postedAt;
  final String createdAt;
  final String makerUserId;
  final String checkerUserId;
  final String rejectionReason;
  final String reversalReason;
  final String withdrawalAuthorizationReference;

  /// Whether this transaction reduces a member's funds (outflow).
  bool get isOutflow =>
      type.contains('withdrawal') ||
      type.contains('claim') ||
      type.contains('disburse');

  /// The date to display/sort by (posted, else created).
  String get date => postedAt.isNotEmpty ? postedAt : createdAt;

  factory FinancialTxn.fromJson(Map<String, dynamic> j) => FinancialTxn(
        id: _str(j['id']),
        memberId: _str(j['memberId']),
        type: _str(j['type']),
        channel: _str(j['channel']),
        amount: _num(j['amount']),
        withdrawalFee: _num(j['withdrawalFee']),
        status: _str(j['status']),
        reference: _str(j['reference']),
        narration: _str(j['narration']),
        postedAt: _str(j['postedAt']),
        createdAt: _str(j['createdAt']),
        makerUserId: _str(j['makerUserId']),
        checkerUserId: _str(j['checkerUserId']),
        rejectionReason: _str(j['rejectionReason']),
        reversalReason: _str(j['reversalReason']),
        withdrawalAuthorizationReference: _str(j['withdrawalAuthorizationReference']),
      );
}

/// A welfare claim (from GET /welfare-claims).
class WelfareClaim {
  const WelfareClaim({
    required this.id,
    required this.memberName,
    required this.membershipNo,
    required this.claimType,
    required this.amount,
    required this.channel,
    required this.reference,
    required this.description,
    required this.status,
    required this.submittedAt,
    required this.decidedAt,
    required this.paidAt,
  });

  final String id;
  final String memberName;
  final String membershipNo;
  final String claimType;
  final num amount;
  final String channel;
  final String reference;
  final String description;
  final String status;
  final String submittedAt;
  final String decidedAt;
  final String paidAt;

  factory WelfareClaim.fromJson(Map<String, dynamic> j) => WelfareClaim(
        id: _str(j['id']),
        memberName: _str(j['memberName']),
        membershipNo: _str(j['membershipNo']),
        claimType: _str(j['claimType']),
        amount: _num(j['amount']),
        channel: _str(j['channel']),
        reference: _str(j['reference']),
        description: _str(j['description']),
        status: _str(j['status']),
        submittedAt: _str(j['submittedAt']),
        decidedAt: _str(j['decidedAt']),
        paidAt: _str(j['paidAt']),
      );
}

/// An audit event (from GET /audit-events).
class AuditEvent {
  const AuditEvent({
    required this.id,
    required this.actorName,
    required this.action,
    required this.resourceType,
    required this.resourceId,
    required this.ipAddress,
    required this.createdAt,
  });

  final String id;
  final String actorName;
  final String action;
  final String resourceType;
  final String resourceId;
  final String ipAddress;
  final String createdAt;

  factory AuditEvent.fromJson(Map<String, dynamic> j) => AuditEvent(
        id: _str(j['id']),
        actorName: _str(j['actorName']),
        action: _str(j['action']),
        resourceType: _str(j['resourceType']),
        resourceId: _str(j['resourceId']),
        ipAddress: _str(j['ipAddress']),
        createdAt: _str(j['createdAt']),
      );
}

/// A staff user (from GET /users).
class AppUser {
  const AppUser({
    required this.id,
    required this.fullName,
    required this.email,
    required this.phone,
    required this.status,
    required this.mfaEnabled,
    required this.passwordResetRequired,
    required this.onboardingChannel,
    required this.onboardingDeliveryStatus,
    required this.emailVerified,
    required this.phoneVerified,
    required this.activeSessionCount,
  });

  final String id;
  final String fullName;
  final String email;
  final String phone;
  final String status;
  final bool mfaEnabled;
  final bool passwordResetRequired;
  final String onboardingChannel;
  final String onboardingDeliveryStatus;
  final bool emailVerified;
  final bool phoneVerified;
  final int activeSessionCount;

  factory AppUser.fromJson(Map<String, dynamic> j) => AppUser(
        id: _str(j['id']),
        fullName: _str(j['fullName']),
        email: _str(j['email']),
        phone: _str(j['phone']),
        status: _str(j['status']),
        mfaEnabled: j['mfaEnabled'] == true,
        passwordResetRequired: j['passwordResetRequired'] == true,
        onboardingChannel: _str(j['onboardingChannel']),
        onboardingDeliveryStatus: _str(j['onboardingDeliveryStatus']),
        emailVerified: j['emailVerified'] == true,
        phoneVerified: j['phoneVerified'] == true,
        activeSessionCount: (j['activeSessionCount'] as num?)?.toInt() ?? 0,
      );
}

/// A role with its permissions (from GET /roles).
class AppRole {
  const AppRole({
    required this.id,
    required this.name,
    required this.protectedRole,
    required this.permissionIds,
  });

  final String id;
  final String name;
  final bool protectedRole;
  final List<String> permissionIds;

  factory AppRole.fromJson(Map<String, dynamic> j) => AppRole(
        id: _str(j['id']),
        name: _str(j['name']),
        protectedRole: j['protectedRole'] == true,
        permissionIds: _strListTop(j['permissionIds']),
      );
}

class AppPermission {
  const AppPermission({
    required this.id,
    required this.module,
    required this.action,
    required this.description,
  });

  final String id;
  final String module;
  final String action;
  final String description;

  factory AppPermission.fromJson(Map<String, dynamic> json) => AppPermission(
        id: _str(json['id']),
        module: _str(json['module']),
        action: _str(json['action']),
        description: _str(json['description']),
      );
}

/// One installment in a loan's repayment schedule (GET /loans/{id}/schedule).
class LoanScheduleRow {
  const LoanScheduleRow({
    required this.installmentNo,
    required this.dueDate,
    required this.principalDue,
    required this.interestDue,
    required this.totalDue,
    required this.paidAmount,
    required this.balanceDue,
    required this.daysPastDue,
    required this.agingBucket,
    required this.status,
  });

  final int installmentNo;
  final String dueDate;
  final num principalDue;
  final num interestDue;
  final num totalDue;
  final num paidAmount;
  final num balanceDue;
  final int daysPastDue;
  final String agingBucket;
  final String status;

  bool get isPaid => status.contains('paid') || balanceDue <= 0;
  bool get isOverdue => daysPastDue > 0 && balanceDue > 0;

  factory LoanScheduleRow.fromJson(Map<String, dynamic> j) => LoanScheduleRow(
        installmentNo: _int(j['installmentNo']),
        dueDate: _str(j['dueDate']),
        principalDue: _num(j['principalDue']),
        interestDue: _num(j['interestDue']),
        totalDue: _num(j['totalDue']),
        paidAmount: _num(j['paidAmount']),
        balanceDue: _num(j['balanceDue']),
        daysPastDue: _int(j['daysPastDue']),
        agingBucket: _str(j['agingBucket']),
        status: _str(j['status']),
      );
}

/// A member's next of kin (GET /members/{id}/next-of-kin).
class NextOfKin {
  const NextOfKin({
    required this.fullName,
    required this.relationship,
    required this.phone,
    required this.address,
    required this.primaryContact,
  });
  final String fullName;
  final String relationship;
  final String phone;
  final String address;
  final bool primaryContact;

  factory NextOfKin.fromJson(Map<String, dynamic> j) => NextOfKin(
        fullName: _str(j['fullName']),
        relationship: _str(j['relationship']),
        phone: _str(j['phone']),
        address: _str(j['address']),
        primaryContact: j['primaryContact'] == true,
      );
}

class GroupOfficial {
  const GroupOfficial({
    required this.id,
    required this.role,
    required this.fullName,
    required this.phone,
    required this.email,
  });

  final String id;
  final String role;
  final String fullName;
  final String phone;
  final String email;

  factory GroupOfficial.fromJson(Map<String, dynamic> j) => GroupOfficial(
        id: _str(j['id']),
        role: _str(j['role']),
        fullName: _str(j['fullName']),
        phone: _str(j['phone']),
        email: _str(j['email']),
      );
}

/// A member's beneficiary (GET /members/{id}/beneficiaries).
class Beneficiary {
  const Beneficiary({
    required this.fullName,
    required this.relationship,
    required this.phone,
    required this.allocationPercent,
  });
  final String fullName;
  final String relationship;
  final String phone;
  final num allocationPercent;

  factory Beneficiary.fromJson(Map<String, dynamic> j) => Beneficiary(
        fullName: _str(j['fullName']),
        relationship: _str(j['relationship']),
        phone: _str(j['phone']),
        allocationPercent: _num(j['allocationPercent']),
      );
}

/// A member KYC document (GET /members/{id}/documents).
class MemberDocument {
  const MemberDocument({
    required this.id,
    required this.documentType,
    required this.verificationStatus,
    required this.verificationReason,
    required this.verifiedByUserId,
    required this.verifiedAt,
    required this.verificationMethod,
    required this.presenceMethod,
    required this.consentConfirmed,
    required this.originalDocumentSeen,
    required this.identityDetailsMatch,
    required this.photoMatch,
    required this.retentionStatus,
    required this.createdAt,
  });
  final String id;
  final String documentType;
  final String verificationStatus;
  final String verificationReason;
  final String verifiedByUserId;
  final String verifiedAt;
  final String verificationMethod;
  final String presenceMethod;
  final bool consentConfirmed;
  final bool originalDocumentSeen;
  final bool identityDetailsMatch;
  final bool photoMatch;
  final String retentionStatus;
  final String createdAt;

  bool get isPdf => documentType.toLowerCase().contains('pdf');

  factory MemberDocument.fromJson(Map<String, dynamic> j) => MemberDocument(
        id: _str(j['id']),
        documentType: _str(j['documentType']),
        verificationStatus: _str(j['verificationStatus']),
        verificationReason: _str(j['verificationReason']),
        verifiedByUserId: _str(j['verifiedByUserId']),
        verifiedAt: _str(j['verifiedAt']),
        verificationMethod: _str(j['verificationMethod']),
        presenceMethod: _str(j['presenceMethod']),
        consentConfirmed: j['consentConfirmed'] == true,
        originalDocumentSeen: j['originalDocumentSeen'] == true,
        identityDetailsMatch: j['identityDetailsMatch'] == true,
        photoMatch: j['photoMatch'] == true,
        retentionStatus: _str(j['retentionStatus']),
        createdAt: _str(j['createdAt']),
      );
}

/// A member complaint (GET /complaints).
class Complaint {
  const Complaint({
    required this.id,
    required this.memberId,
    required this.category,
    required this.subject,
    required this.description,
    required this.channel,
    required this.priority,
    required this.status,
    required this.resolutionNotes,
    required this.assignedUserId,
    required this.resolvedByUserId,
    required this.resolvedAt,
    required this.createdAt,
    required this.messages,
  });

  final String id;
  final String memberId;
  final String category;
  final String subject;
  final String description;
  final String channel;
  final String priority;
  final String status;
  final String resolutionNotes;
  final String assignedUserId;
  final String resolvedByUserId;
  final String resolvedAt;
  final String createdAt;
  final List<ComplaintMessage> messages;

  factory Complaint.fromJson(Map<String, dynamic> j) => Complaint(
        id: _str(j['id']),
        memberId: _str(j['memberId']),
        category: _str(j['category']),
        subject: _str(j['subject']),
        description: _str(j['description']),
        channel: _str(j['channel']),
        priority: _str(j['priority']),
        status: _str(j['status']),
        resolutionNotes: _str(j['resolutionNotes']),
        assignedUserId: _str(j['assignedUserId']),
        resolvedByUserId: _str(j['resolvedByUserId']),
        resolvedAt: _str(j['resolvedAt']),
        createdAt: _str(j['createdAt']),
        messages: ((j['messages'] as List?) ?? const [])
            .whereType<Map<String, dynamic>>()
            .map(ComplaintMessage.fromJson)
            .toList(),
      );
}

class ComplaintMessage {
  const ComplaintMessage({
    required this.id,
    required this.senderType,
    required this.senderUserId,
    required this.senderMemberId,
    required this.senderName,
    required this.senderRole,
    required this.senderCode,
    required this.visibility,
    required this.action,
    required this.message,
    required this.createdAt,
  });

  final String id;
  final String senderType;
  final String senderUserId;
  final String senderMemberId;
  final String senderName;
  final String senderRole;
  final String senderCode;
  final String visibility;
  final String action;
  final String message;
  final String createdAt;

  factory ComplaintMessage.fromJson(Map<String, dynamic> j) => ComplaintMessage(
        id: _str(j['id']),
        senderType: _str(j['senderType']),
        senderUserId: _str(j['senderUserId']),
        senderMemberId: _str(j['senderMemberId']),
        senderName: _str(j['senderName']),
        senderRole: _str(j['senderRole']),
        senderCode: _str(j['senderCode']),
        visibility: _str(j['visibility']),
        action: _str(j['action']),
        message: _str(j['message']),
        createdAt: _str(j['createdAt']),
      );
}

/// Raw bytes of a fetched document plus its content type.
class DocumentBytes {
  const DocumentBytes(this.bytes, this.contentType);
  final List<int> bytes;
  final String contentType;
  bool get isImage => contentType.startsWith('image/');
  bool get isPdf => contentType.contains('pdf');
}

/// A SACCO notification message (GET /notifications/messages).
class AppNotification {
  const AppNotification({
    required this.id,
    required this.memberId,
    required this.category,
    required this.eventType,
    required this.title,
    required this.body,
    required this.status,
    required this.createdAt,
    this.readAt,
    this.resourceType,
    this.resourceId,
  });

  final String id;
  final String memberId;
  final String category;
  final String eventType;
  final String title;
  final String body;
  final String status;
  final String createdAt;
  final String? readAt;
  final String? resourceType;
  final String? resourceId;

  bool get isRead => readAt != null && readAt!.isNotEmpty;

  factory AppNotification.fromJson(Map<String, dynamic> j) => AppNotification(
        id: _str(j['id']),
        memberId: _str(j['memberId']),
        category: _str(j['category']),
        eventType: _str(j['eventType']),
        title: _str(j['title']),
        body: _str(j['body']),
        status: _str(j['status']),
        createdAt: _str(j['createdAt']),
        readAt: _strn(j['readAt']),
        resourceType: _strn(j['resourceType']),
        resourceId: _strn(j['resourceId']),
      );
}

class MobileMoneyBalance {
  const MobileMoneyBalance({
    required this.providerId,
    required this.label,
    required this.available,
    this.balance,
    this.currency,
    this.message,
    this.checkedAt,
  });

  final String providerId;
  final String label;
  final bool available;
  final num? balance;
  final String? currency;
  final String? message;
  final String? checkedAt;

  factory MobileMoneyBalance.fromJson(Map<String, dynamic> j) =>
      MobileMoneyBalance(
        providerId: _str(j['providerId']),
        label: _str(j['label']),
        available: j['available'] == true,
        balance: j['balance'] == null ? null : _num(j['balance']),
        currency: _strn(j['currency']),
        message: _strn(j['message']),
        checkedAt: _strn(j['checkedAt']),
      );
}

/// A mobile-money payment request initiated by a member or staff prompt.
class MobileMoneyPaymentRequest {
  const MobileMoneyPaymentRequest({
    required this.id,
    required this.tenantId,
    required this.memberId,
    required this.loanId,
    required this.purpose,
    required this.amount,
    required this.currencyCode,
    required this.payerPhone,
    required this.externalReference,
    required this.provider,
    required this.providerReference,
    required this.status,
    required this.statusMessage,
    required this.checkoutPrompt,
    required this.callbackPosting,
    required this.requestedAt,
    required this.completedAt,
    required this.createdAt,
    required this.updatedAt,
  });

  final String id;
  final String tenantId;
  final String memberId;
  final String loanId;
  final String purpose;
  final num amount;
  final String currencyCode;
  final String payerPhone;
  final String externalReference;
  final String provider;
  final String providerReference;
  final String status;
  final String statusMessage;
  final String checkoutPrompt;
  final bool callbackPosting;
  final String requestedAt;
  final String completedAt;
  final String createdAt;
  final String updatedAt;

  bool get canRefresh =>
      status != 'posted' &&
      status != 'failed' &&
      status != 'expired' &&
      status != 'cancelled';

  bool get canCloseManually => canRefresh;

  factory MobileMoneyPaymentRequest.fromJson(Map<String, dynamic> j) =>
      MobileMoneyPaymentRequest(
        id: _str(j['id']),
        tenantId: _str(j['tenantId']),
        memberId: _str(j['memberId']),
        loanId: _str(j['loanId']),
        purpose: _str(j['purpose']),
        amount: _num(j['amount']),
        currencyCode: _str(j['currencyCode']),
        payerPhone: _str(j['payerPhone']),
        externalReference: _str(j['externalReference']),
        provider: _str(j['provider']),
        providerReference: _str(j['providerReference']),
        status: _str(j['status']),
        statusMessage: _str(j['statusMessage']),
        checkoutPrompt: _str(j['checkoutPrompt']),
        callbackPosting: j['callbackPosting'] == true,
        requestedAt: _str(j['requestedAt']),
        completedAt: _str(j['completedAt']),
        createdAt: _str(j['createdAt']),
        updatedAt: _str(j['updatedAt']),
      );
}

/// A provider callback received for a mobile-money payment.
class MobileMoneyCallback {
  const MobileMoneyCallback({
    required this.id,
    required this.tenantId,
    required this.memberId,
    required this.purpose,
    required this.amount,
    required this.externalReference,
    required this.provider,
    required this.status,
    required this.resourceType,
    required this.resourceId,
    required this.receivedAt,
    required this.createdAt,
    required this.duplicate,
    required this.suggestedCollectionAccountId,
    required this.suggestedCollectionAccount,
    required this.collectionAccountId,
    required this.collectionAccount,
  });

  final String id;
  final String tenantId;
  final String memberId;
  final String purpose;
  final num amount;
  final String externalReference;
  final String provider;
  final String status;
  final String resourceType;
  final String resourceId;
  final String receivedAt;
  final String createdAt;
  final bool duplicate;
  final String suggestedCollectionAccountId;
  final String suggestedCollectionAccount;
  final String collectionAccountId;
  final String collectionAccount;

  String get accountLabel => collectionAccount.isNotEmpty
      ? collectionAccount
      : suggestedCollectionAccount;

  factory MobileMoneyCallback.fromJson(Map<String, dynamic> j) =>
      MobileMoneyCallback(
        id: _str(j['id']),
        tenantId: _str(j['tenantId']),
        memberId: _str(j['memberId']),
        purpose: _str(j['purpose']),
        amount: _num(j['amount']),
        externalReference: _str(j['externalReference']),
        provider: _str(j['provider']),
        status: _str(j['status']),
        resourceType: _str(j['resourceType']),
        resourceId: _str(j['resourceId']),
        receivedAt: _str(j['receivedAt']),
        createdAt: _str(j['createdAt']),
        duplicate: j['duplicate'] == true,
        suggestedCollectionAccountId: _str(j['suggestedCollectionAccountId']),
        suggestedCollectionAccount: _str(j['suggestedCollectionAccount']),
        collectionAccountId: _str(j['collectionAccountId']),
        collectionAccount: _str(j['collectionAccount']),
      );
}

class ReconciliationReport {
  const ReconciliationReport({
    required this.summary,
    required this.matches,
    required this.unmatchedStatementLines,
    required this.unmatchedLedgerLines,
  });

  final ReconciliationSummary summary;
  final List<ReconciliationMatch> matches;
  final List<ReconciliationStatementLine> unmatchedStatementLines;
  final List<ReconciliationLedgerLine> unmatchedLedgerLines;

  factory ReconciliationReport.fromJson(Map<String, dynamic> j) =>
      ReconciliationReport(
        summary: ReconciliationSummary.fromJson(
          (j['summary'] as Map<String, dynamic>?) ?? const {},
        ),
        matches: ((j['matches'] as List?) ?? const [])
            .whereType<Map<String, dynamic>>()
            .map(ReconciliationMatch.fromJson)
            .toList(),
        unmatchedStatementLines:
            ((j['unmatchedStatementLines'] as List?) ?? const [])
                .whereType<Map<String, dynamic>>()
                .map(ReconciliationStatementLine.fromJson)
                .toList(),
        unmatchedLedgerLines: ((j['unmatchedLedgerLines'] as List?) ?? const [])
            .whereType<Map<String, dynamic>>()
            .map(ReconciliationLedgerLine.fromJson)
            .toList(),
      );
}

class ReconciliationSummary {
  const ReconciliationSummary({
    required this.statementLines,
    required this.ledgerLines,
    required this.matched,
    required this.unmatchedStatementLines,
    required this.unmatchedLedgerLines,
    required this.matchedAmount,
    required this.unmatchedStatementAmount,
    required this.unmatchedLedgerAmount,
  });

  final int statementLines;
  final int ledgerLines;
  final int matched;
  final int unmatchedStatementLines;
  final int unmatchedLedgerLines;
  final num matchedAmount;
  final num unmatchedStatementAmount;
  final num unmatchedLedgerAmount;

  int get exceptionCount => unmatchedStatementLines + unmatchedLedgerLines;

  factory ReconciliationSummary.fromJson(Map<String, dynamic> j) =>
      ReconciliationSummary(
        statementLines: _int(j['statementLines']),
        ledgerLines: _int(j['ledgerLines']),
        matched: _int(j['matched']),
        unmatchedStatementLines: _int(j['unmatchedStatementLines']),
        unmatchedLedgerLines: _int(j['unmatchedLedgerLines']),
        matchedAmount: _num(j['matchedAmount']),
        unmatchedStatementAmount: _num(j['unmatchedStatementAmount']),
        unmatchedLedgerAmount: _num(j['unmatchedLedgerAmount']),
      );
}

class ReconciliationMatch {
  const ReconciliationMatch({
    required this.statementLine,
    required this.ledgerLine,
  });

  final ReconciliationStatementLine statementLine;
  final ReconciliationLedgerLine ledgerLine;

  factory ReconciliationMatch.fromJson(Map<String, dynamic> j) =>
      ReconciliationMatch(
        statementLine: ReconciliationStatementLine.fromJson(
          (j['statementLine'] as Map<String, dynamic>?) ?? const {},
        ),
        ledgerLine: ReconciliationLedgerLine.fromJson(
          (j['ledgerLine'] as Map<String, dynamic>?) ?? const {},
        ),
      );
}

class ReconciliationStatementLine {
  const ReconciliationStatementLine({
    required this.id,
    required this.tenantId,
    required this.accountCode,
    required this.channel,
    required this.amount,
    required this.externalReference,
    required this.description,
    required this.statementDate,
    required this.suggestedCollectionAccountId,
    required this.suggestedCollectionAccount,
    required this.collectionAccountId,
    required this.collectionAccount,
  });

  final String id;
  final String tenantId;
  final String accountCode;
  final String channel;
  final num amount;
  final String externalReference;
  final String description;
  final String statementDate;
  final String suggestedCollectionAccountId;
  final String suggestedCollectionAccount;
  final String collectionAccountId;
  final String collectionAccount;

  String get accountLabel => collectionAccount.isNotEmpty
      ? collectionAccount
      : suggestedCollectionAccount;

  factory ReconciliationStatementLine.fromJson(Map<String, dynamic> j) =>
      ReconciliationStatementLine(
        id: _str(j['id']),
        tenantId: _str(j['tenantId']),
        accountCode: _str(j['accountCode']),
        channel: _str(j['channel']),
        amount: _num(j['amount']),
        externalReference: _str(j['externalReference']),
        description: _str(j['description']),
        statementDate: _str(j['statementDate']),
        suggestedCollectionAccountId: _str(j['suggestedCollectionAccountId']),
        suggestedCollectionAccount: _str(j['suggestedCollectionAccount']),
        collectionAccountId: _str(j['collectionAccountId']),
        collectionAccount: _str(j['collectionAccount']),
      );
}

class ReconciliationLedgerLine {
  const ReconciliationLedgerLine({
    required this.id,
    required this.tenantId,
    required this.journalEntryId,
    required this.sourceType,
    required this.sourceId,
    required this.reference,
    required this.description,
    required this.postedAt,
    required this.accountCode,
    required this.accountName,
    required this.amount,
  });

  final String id;
  final String tenantId;
  final String journalEntryId;
  final String sourceType;
  final String sourceId;
  final String reference;
  final String description;
  final String postedAt;
  final String accountCode;
  final String accountName;
  final num amount;

  factory ReconciliationLedgerLine.fromJson(Map<String, dynamic> j) =>
      ReconciliationLedgerLine(
        id: _str(j['id']),
        tenantId: _str(j['tenantId']),
        journalEntryId: _str(j['journalEntryId']),
        sourceType: _str(j['sourceType']),
        sourceId: _str(j['sourceId']),
        reference: _str(j['reference']),
        description: _str(j['description']),
        postedAt: _str(j['postedAt']),
        accountCode: _str(j['accountCode']),
        accountName: _str(j['accountName']),
        amount: _num(j['amount']),
      );
}

/// A page of results with paging metadata (from a PagedResponse envelope).
class PageResult<T> {
  const PageResult(this.items, this.page, this.totalPages, this.total);
  final List<T> items;
  final int page;
  final int totalPages;
  final int total;

  bool get hasMore => page + 1 < totalPages;

  PageResult<R> mapItems<R>(R Function(T) f) =>
      PageResult<R>(items.map(f).toList(), page, totalPages, total);
}

/// A support chat thread (GET /chat/threads).
class ChatThread {
  const ChatThread({
    required this.id,
    required this.type,
    required this.memberId,
    required this.memberName,
    required this.subject,
    required this.status,
    required this.lastMessageAt,
    required this.lastMessagePreview,
    required this.lastMessageSenderType,
  });

  final String id;
  final String type;
  final String memberId;
  final String memberName;
  final String subject;
  final String status;
  final String lastMessageAt;
  final String lastMessagePreview;
  final String lastMessageSenderType;

  /// The member spoke last, so the thread is awaiting a staff reply.
  bool get awaitingReply => lastMessageSenderType == 'member';

  factory ChatThread.fromJson(Map<String, dynamic> j) => ChatThread(
        id: _str(j['id']),
        type: _str(j['type']),
        memberId: _str(j['memberId']),
        memberName: _str(j['memberName']),
        subject: _str(j['subject']),
        status: _str(j['status']),
        lastMessageAt: _str(j['lastMessageAt']),
        lastMessagePreview: _str(j['lastMessagePreview']),
        lastMessageSenderType: _str(j['lastMessageSenderType']),
      );
}

/// A message within a chat thread (GET /chat/threads/{id}/messages).
class ChatMessage {
  const ChatMessage({
    required this.id,
    required this.senderType,
    required this.senderName,
    required this.body,
    required this.createdAt,
  });

  final String id;
  final String senderType;
  final String senderName;
  final String body;
  final String createdAt;

  bool get fromStaff => senderType != 'member';

  factory ChatMessage.fromJson(Map<String, dynamic> j) => ChatMessage(
        id: _str(j['id']),
        senderType: _str(j['senderType']),
        senderName: _str(j['senderName']),
        body: _str(j['body']),
        createdAt: _str(j['createdAt']),
      );
}

/// A SACCO branch (GET /branches).
class Branch {
  const Branch({
    required this.id,
    required this.code,
    required this.name,
    required this.address,
    required this.managerUserId,
    required this.status,
  });

  final String id;
  final String code;
  final String name;
  final String address;
  final String managerUserId;
  final String status;

  factory Branch.fromJson(Map<String, dynamic> j) => Branch(
        id: _str(j['id']),
        code: _str(j['code']),
        name: _str(j['name']),
        address: _str(j['address']),
        managerUserId: _str(j['managerUserId']),
        status: _str(j['status']),
      );
}

/// A financial product (GET /financial-products).
class FinancialProduct {
  const FinancialProduct({
    required this.id,
    required this.productType,
    required this.code,
    required this.ledgerCode,
    required this.name,
    required this.contributionAmount,
    required this.minimumBalance,
    required this.interestRate,
    this.totalBalance = 0,
    required this.status,
  });

  final String id;
  final String productType;
  final String code;
  final String ledgerCode;
  final String name;
  final num contributionAmount;
  final num minimumBalance;
  final num interestRate;
  final num totalBalance;
  final String status;

  String get interestLabel {
    if (interestRate <= 0) return '—';
    final pct = interestRate <= 1 ? interestRate * 100 : interestRate;
    return '${pct.toStringAsFixed(pct % 1 == 0 ? 0 : 1)}%';
  }

  factory FinancialProduct.fromJson(Map<String, dynamic> j) => FinancialProduct(
        id: _str(j['id']),
        productType: _str(j['productType']),
        code: _str(j['code']),
        ledgerCode: _str(j['ledgerCode']),
        name: _str(j['name']),
        contributionAmount: _num(j['contributionAmount']),
        minimumBalance: _num(j['minimumBalance']),
        interestRate: _num(j['interestRate']),
        totalBalance: _num(j['totalBalance']),
        status: _str(j['status']),
      );
}

class FundDepositReport {
  const FundDepositReport({
    required this.total,
    required this.lines,
    required this.from,
    required this.to,
  });

  final num total;
  final List<FundDepositReportLine> lines;
  final String from;
  final String to;

  factory FundDepositReport.fromJson(Map<String, dynamic> json) =>
      FundDepositReport(
        total: _num(json['total']),
        lines: (json['lines'] as List? ?? const [])
            .whereType<Map<String, dynamic>>()
            .map(FundDepositReportLine.fromJson)
            .toList(),
        from: _str(json['from']),
        to: _str(json['to']),
      );
}

class FundDepositReportLine {
  const FundDepositReportLine({
    required this.fundCode,
    required this.fundName,
    required this.productCode,
    required this.productName,
    required this.paymentMode,
    required this.paymentLine,
    required this.depositCount,
    required this.amount,
  });

  final String fundCode;
  final String fundName;
  final String productCode;
  final String productName;
  final String paymentMode;
  final String paymentLine;
  final int depositCount;
  final num amount;

  factory FundDepositReportLine.fromJson(Map<String, dynamic> json) =>
      FundDepositReportLine(
        fundCode: _str(json['fundCode']),
        fundName: _str(json['fundName']),
        productCode: _str(json['productCode']),
        productName: _str(json['productName']),
        paymentMode: _str(json['paymentMode']),
        paymentLine: _str(json['paymentLine']),
        depositCount: _num(json['depositCount']).toInt(),
        amount: _num(json['amount']),
      );
}

class SavingsTransfer {
  const SavingsTransfer({
    required this.id,
    required this.sourceMemberId,
    required this.sourceFundCode,
    required this.amount,
    required this.destinationType,
    this.destinationFundCode,
    this.destinationMemberId,
    this.loanId,
    this.batchId,
    required this.reference,
    this.reason,
    this.authorizationReference,
    this.resolutionReference,
    required this.status,
    this.createdByUserId,
    this.decidedByUserId,
    this.firstApprovedByUserId,
    this.decisionReason,
    this.createdAt,
  });

  final String id;
  final String sourceMemberId;
  final String sourceFundCode;
  final num amount;
  final String destinationType;
  final String? destinationFundCode;
  final String? destinationMemberId;
  final String? loanId;
  final String? batchId;
  final String reference;
  final String? reason;
  final String? authorizationReference;
  final String? resolutionReference;
  final String status;
  final String? createdByUserId;
  final String? decidedByUserId;
  final String? firstApprovedByUserId;
  final String? decisionReason;
  final DateTime? createdAt;

  bool get isPending =>
      status == 'pending' || status == 'awaiting_second_approval';

  String get destinationLabel {
    switch (destinationType) {
      case 'own_fund':
        return '$sourceFundCode to ${destinationFundCode ?? 'fund'}';
      case 'loan_repayment':
        return 'Loan repayment';
      case 'sacco_income':
        return 'SACCO income';
      case 'another_member':
        return 'Another member';
      default:
        return destinationType.replaceAll('_', ' ');
    }
  }

  factory SavingsTransfer.fromJson(Map<String, dynamic> j) => SavingsTransfer(
        id: _str(j['id']),
        sourceMemberId: _str(j['sourceMemberId']),
        sourceFundCode: _str(j['sourceFundCode']).isEmpty
            ? 'savings'
            : _str(j['sourceFundCode']),
        amount: _num(j['amount']),
        destinationType: _str(j['destinationType']),
        destinationFundCode: _strn(j['destinationFundCode']),
        destinationMemberId: _strn(j['destinationMemberId']),
        loanId: _strn(j['loanId']),
        batchId: _strn(j['batchId']),
        reference: _str(j['reference']),
        reason: _strn(j['reason']),
        authorizationReference: _strn(j['authorizationReference']),
        resolutionReference: _strn(j['resolutionReference']),
        status: _str(j['status']),
        createdByUserId: _strn(j['createdByUserId']),
        decidedByUserId: _strn(j['decidedByUserId']),
        firstApprovedByUserId: _strn(j['firstApprovedByUserId']),
        decisionReason: _strn(j['decisionReason']),
        createdAt: DateTime.tryParse(_str(j['createdAt'])),
      );
}

class GovernanceResolution {
  const GovernanceResolution({
    required this.id,
    required this.title,
    this.decision,
    this.ownerName,
    this.ownerTitle,
    this.dueDate,
    required this.status,
  });

  final String id;
  final String title;
  final String? decision;
  final String? ownerName;
  final String? ownerTitle;
  final String? dueDate;
  final String status;

  factory GovernanceResolution.fromJson(Map<String, dynamic> j) =>
      GovernanceResolution(
        id: _str(j['id']),
        title: _str(j['title']),
        decision: _strn(j['decision']),
        ownerName: _strn(j['ownerName']),
        ownerTitle: _strn(j['ownerTitle']),
        dueDate: _strn(j['dueDate']),
        status: _str(j['status']),
      );
}

class GovernanceMeeting {
  const GovernanceMeeting({
    required this.id,
    required this.title,
    required this.meetingType,
    this.scheduledAt,
    required this.status,
    this.minutes,
    this.chairMemberId,
    this.openResolutions = 0,
    this.resolutions = const [],
  });

  final String id;
  final String title;
  final String meetingType;
  final DateTime? scheduledAt;
  final String status;
  final String? minutes;
  final String? chairMemberId;
  final int openResolutions;
  final List<GovernanceResolution> resolutions;

  String get typeLabel => meetingType.replaceAll('_', ' ');

  factory GovernanceMeeting.fromJson(Map<String, dynamic> j) =>
      GovernanceMeeting(
        id: _str(j['id']),
        title: _str(j['title']),
        meetingType: _str(j['meetingType']),
        scheduledAt: DateTime.tryParse(_str(j['scheduledAt'])),
        status: _str(j['status']),
        minutes: _strn(j['minutes']),
        chairMemberId: _strn(j['chairMemberId']),
        openResolutions: _int(j['openResolutions']),
        resolutions: (j['resolutions'] as List?)
                ?.whereType<Map<String, dynamic>>()
                .map(GovernanceResolution.fromJson)
                .toList() ??
            const [],
      );
}

/// A SACCO source-of-funds register entry (capital): where the SACCO's money
/// comes from. Distinct from [FundType], which are member account buckets.
class FundingSource {
  const FundingSource({
    required this.id,
    required this.sourceType,
    required this.provider,
    required this.amount,
    required this.currencyCode,
    required this.reference,
    required this.dateReceived,
    required this.status,
    required this.notes,
  });

  final String id;
  final String sourceType;
  final String? provider;
  final num amount;
  final String currencyCode;
  final String? reference;
  final DateTime? dateReceived;
  final String status;
  final String? notes;

  bool get isActive => status == 'active';

  factory FundingSource.fromJson(Map<String, dynamic> j) => FundingSource(
        id: _str(j['id']),
        sourceType: _str(j['sourceType']),
        provider: _strn(j['provider']),
        amount: _num(j['amount']),
        currencyCode:
            _str(j['currencyCode']).isEmpty ? 'UGX' : _str(j['currencyCode']),
        reference: _strn(j['reference']),
        dateReceived: DateTime.tryParse('${j['dateReceived'] ?? ''}'),
        status: _str(j['status']).isEmpty ? 'active' : _str(j['status']),
        notes: _strn(j['notes']),
      );
}

/// One line in the Treasurer's cash book: cash in from the bank, or cash out to a use.
class TreasuryCashEntry {
  const TreasuryCashEntry({
    required this.id,
    required this.direction,
    required this.purpose,
    required this.amount,
    required this.reference,
    required this.description,
    required this.memberId,
    required this.entryDate,
  });

  final String id;
  final String direction; // in | out
  final String purpose;
  final num amount;
  final String? reference;
  final String? description;
  final String? memberId;
  final DateTime? entryDate;

  bool get isIn => direction == 'in';

  factory TreasuryCashEntry.fromJson(Map<String, dynamic> j) =>
      TreasuryCashEntry(
        id: _str(j['id']),
        direction: _str(j['direction']),
        purpose: _str(j['purpose']),
        amount: _num(j['amount']),
        reference: _strn(j['reference']),
        description: _strn(j['description']),
        memberId: _strn(j['memberId']),
        entryDate: DateTime.tryParse('${j['entryDate'] ?? ''}'),
      );
}

/// The cash book: running cash-on-hand plus the entries behind it.
class CashBook {
  const CashBook({
    required this.cashOnHand,
    required this.totalIn,
    required this.totalOut,
    required this.entries,
  });

  final num cashOnHand;
  final num totalIn;
  final num totalOut;
  final List<TreasuryCashEntry> entries;

  factory CashBook.fromJson(Map<String, dynamic> j) => CashBook(
        cashOnHand: _num(j['cashOnHand']),
        totalIn: _num(j['totalIn']),
        totalOut: _num(j['totalOut']),
        entries: ((j['entries'] as List?) ?? const [])
            .map((e) => TreasuryCashEntry.fromJson(e as Map<String, dynamic>))
            .toList(),
      );
}

/// A chart-of-accounts line (used to pick an expense account).
class ChartAccount {
  const ChartAccount(
      {required this.code, required this.name, required this.type});
  final String code;
  final String name;
  final String type;
  bool get isExpense => type == 'expense';
  factory ChartAccount.fromJson(Map<String, dynamic> j) => ChartAccount(
        code: _str(j['code']),
        name: _str(j['name']),
        type: _str(j['type']),
      );
}

/// A recorded operating expense (rent, utilities, staff...).
class Expense {
  const Expense({
    required this.id,
    required this.accountCode,
    required this.amount,
    required this.channel,
    required this.reference,
    required this.description,
    required this.expenseDate,
    required this.status,
    required this.supplierId,
  });
  final String id;
  final String accountCode;
  final num amount;
  final String channel;
  final String? reference;
  final String? description;
  final DateTime? expenseDate;
  final String status;
  final String? supplierId;
  factory Expense.fromJson(Map<String, dynamic> j) => Expense(
        id: _str(j['id']),
        accountCode: _str(j['accountCode']),
        amount: _num(j['amount']),
        channel: _str(j['channel']),
        reference: _strn(j['reference']),
        description: _strn(j['description']),
        expenseDate: DateTime.tryParse('${j['expenseDate'] ?? ''}'),
        status: _str(j['status']),
        supplierId: _strn(j['supplierId']),
      );
}

/// A supplier / payee that expenses can be attributed to.
class Supplier {
  const Supplier({
    required this.id,
    required this.name,
    required this.phone,
    required this.email,
    required this.taxId,
    required this.status,
  });
  final String id;
  final String name;
  final String? phone;
  final String? email;
  final String? taxId;
  final String status;
  factory Supplier.fromJson(Map<String, dynamic> j) => Supplier(
        id: _str(j['id']),
        name: _str(j['name']),
        phone: _strn(j['phone']),
        email: _strn(j['email']),
        taxId: _strn(j['taxId']),
        status: _str(j['status']).isEmpty ? 'active' : _str(j['status']),
      );
}

class RegulatoryReport {
  const RegulatoryReport({
    required this.generatedAt,
    required this.period,
    required this.report,
  });

  final String generatedAt;
  final String period;
  final RegulatoryTenantReport report;

  factory RegulatoryReport.fromJson(Map<String, dynamic> json) =>
      RegulatoryReport(
        generatedAt: _str(json['generatedAt']),
        period: _str(json['period']),
        report: RegulatoryTenantReport.fromJson(
          (json['consolidated'] as Map?)?.cast<String, dynamic>() ?? const {},
        ),
      );
}

class RegulatoryTenantReport {
  const RegulatoryTenantReport({
    required this.tenantName,
    required this.memberCount,
    required this.activeMembers,
    required this.savings,
    required this.shares,
    required this.welfare,
    required this.loanPortfolio,
    required this.activeLoans,
    required this.loansAtRisk,
    required this.parPercent,
    required this.expenseTotal,
    required this.assetCost,
    required this.assetNetBookValue,
    required this.journalEntries,
    required this.unbalancedJournalEntries,
    required this.reconciliationExceptions,
    required this.openComplaints,
    required this.openResolutions,
    required this.dataProtection,
    required this.complianceStatus,
  });

  final String tenantName;
  final int memberCount;
  final int activeMembers;
  final num savings;
  final num shares;
  final num welfare;
  final num loanPortfolio;
  final int activeLoans;
  final num loansAtRisk;
  final int parPercent;
  final num expenseTotal;
  final num assetCost;
  final num assetNetBookValue;
  final int journalEntries;
  final int unbalancedJournalEntries;
  final int reconciliationExceptions;
  final int openComplaints;
  final int openResolutions;
  final RegulatoryDataProtection dataProtection;
  final String complianceStatus;

  factory RegulatoryTenantReport.fromJson(Map<String, dynamic> json) =>
      RegulatoryTenantReport(
        tenantName: _str(json['tenantName']),
        memberCount: _int(json['memberCount']),
        activeMembers: _int(json['activeMembers']),
        savings: _num(json['savings']),
        shares: _num(json['shares']),
        welfare: _num(json['welfare']),
        loanPortfolio: _num(json['loanPortfolio']),
        activeLoans: _int(json['activeLoans']),
        loansAtRisk: _num(json['loansAtRisk']),
        parPercent: _int(json['parPercent']),
        expenseTotal: _num(json['expenseTotal']),
        assetCost: _num(json['assetCost']),
        assetNetBookValue: _num(json['assetNetBookValue']),
        journalEntries: _int(json['journalEntries']),
        unbalancedJournalEntries: _int(json['unbalancedJournalEntries']),
        reconciliationExceptions: _int(json['reconciliationExceptions']),
        openComplaints: _int(json['openComplaints']),
        openResolutions: _int(json['openResolutions']),
        dataProtection: RegulatoryDataProtection.fromJson(
          (json['dataProtectionEvidence'] as Map?)?.cast<String, dynamic>() ??
              const {},
        ),
        complianceStatus: _str(json['complianceStatus']),
      );
}

class RegulatoryDataProtection {
  const RegulatoryDataProtection({
    required this.privacyRequests,
    required this.openPrivacyRequests,
    required this.completedPrivacyRequests,
    required this.kycDocuments,
    required this.kycDocumentsReviewDue,
    required this.kycDocumentsDisposed,
    required this.kycStorageActions,
    required this.evidenceStatus,
  });

  final int privacyRequests;
  final int openPrivacyRequests;
  final int completedPrivacyRequests;
  final int kycDocuments;
  final int kycDocumentsReviewDue;
  final int kycDocumentsDisposed;
  final int kycStorageActions;
  final String evidenceStatus;

  factory RegulatoryDataProtection.fromJson(Map<String, dynamic> json) =>
      RegulatoryDataProtection(
        privacyRequests: _int(json['privacyRequests']),
        openPrivacyRequests: _int(json['openPrivacyRequests']),
        completedPrivacyRequests: _int(json['completedPrivacyRequests']),
        kycDocuments: _int(json['kycDocuments']),
        kycDocumentsReviewDue: _int(json['kycDocumentsReviewDue']),
        kycDocumentsDisposed: _int(json['kycDocumentsDisposed']),
        kycStorageActions: _int(json['kycStorageActions']),
        evidenceStatus: _str(json['evidenceStatus']),
      );
}

class AccountingPeriodRecord {
  const AccountingPeriodRecord({
    required this.id,
    required this.period,
    required this.status,
    required this.closedByUserId,
    required this.closedAt,
  });

  final String id;
  final String period;
  final String status;
  final String closedByUserId;
  final String closedAt;

  factory AccountingPeriodRecord.fromJson(Map<String, dynamic> json) =>
      AccountingPeriodRecord(
        id: _str(json['id']),
        period: _str(json['period']),
        status: _str(json['status']),
        closedByUserId: _str(json['closedByUserId']),
        closedAt: _str(json['closedAt']),
      );
}

class FixedAssetRecord {
  const FixedAssetRecord({
    required this.id,
    required this.name,
    required this.category,
    required this.cost,
    required this.salvageValue,
    required this.accumulatedDepreciation,
    required this.netBookValue,
    required this.usefulLifeMonths,
    required this.purchaseDate,
    required this.reference,
    required this.location,
    required this.status,
    required this.lastMaintenanceAt,
    required this.maintenanceNotes,
    required this.disposedAt,
    required this.disposalProceeds,
  });

  final String id;
  final String name;
  final String category;
  final num cost;
  final num salvageValue;
  final num accumulatedDepreciation;
  final num netBookValue;
  final int usefulLifeMonths;
  final String purchaseDate;
  final String reference;
  final String location;
  final String status;
  final String lastMaintenanceAt;
  final String maintenanceNotes;
  final String disposedAt;
  final num disposalProceeds;

  factory FixedAssetRecord.fromJson(Map<String, dynamic> json) =>
      FixedAssetRecord(
        id: _str(json['id']),
        name: _str(json['name']),
        category: _str(json['category']),
        cost: _num(json['cost']),
        salvageValue: _num(json['salvageValue']),
        accumulatedDepreciation: _num(json['accumulatedDepreciation']),
        netBookValue: _num(json['netBookValue']),
        usefulLifeMonths: _int(json['usefulLifeMonths']),
        purchaseDate: _str(json['purchaseDate']),
        reference: _str(json['reference']),
        location: _str(json['location']),
        status: _str(json['status']),
        lastMaintenanceAt: _str(json['lastMaintenanceAt']),
        maintenanceNotes: _str(json['maintenanceNotes']),
        disposedAt: _str(json['disposedAt']),
        disposalProceeds: _num(json['disposalProceeds']),
      );
}

class FixedAssetLifecycleEvent {
  const FixedAssetLifecycleEvent({
    required this.id,
    required this.action,
    required this.previousValue,
    required this.newValue,
    required this.amount,
    required this.previousLocation,
    required this.newLocation,
    required this.notes,
    required this.effectiveDate,
    required this.recordedByUserId,
  });

  final String id;
  final String action;
  final num previousValue;
  final num newValue;
  final num amount;
  final String previousLocation;
  final String newLocation;
  final String notes;
  final String effectiveDate;
  final String recordedByUserId;

  factory FixedAssetLifecycleEvent.fromJson(Map<String, dynamic> json) =>
      FixedAssetLifecycleEvent(
        id: _str(json['id']),
        action: _str(json['action']),
        previousValue: _num(json['previousValue']),
        newValue: _num(json['newValue']),
        amount: _num(json['amount']),
        previousLocation: _str(json['previousLocation']),
        newLocation: _str(json['newLocation']),
        notes: _str(json['notes']),
        effectiveDate: _str(json['effectiveDate']),
        recordedByUserId: _str(json['recordedByUserId']),
      );
}

class MigrationTemplate {
  const MigrationTemplate({
    required this.filename,
    required this.headers,
    required this.csv,
  });

  final String filename;
  final List<String> headers;
  final String csv;

  factory MigrationTemplate.fromJson(Map<String, dynamic> json) =>
      MigrationTemplate(
        filename: _str(json['filename']),
        headers: (json['headers'] as List<dynamic>? ?? const [])
            .map((item) => '$item')
            .toList(),
        csv: _str(json['csv']),
      );
}

class MigrationImportResult {
  const MigrationImportResult({
    required this.dryRun,
    required this.valid,
    required this.totalRows,
    required this.createdCount,
    required this.skippedCount,
    required this.errors,
  });

  final bool dryRun;
  final bool valid;
  final int totalRows;
  final int createdCount;
  final int skippedCount;
  final List<MigrationImportError> errors;

  factory MigrationImportResult.fromJson(Map<String, dynamic> json) =>
      MigrationImportResult(
        dryRun: json['dryRun'] == true,
        valid: json['valid'] == true,
        totalRows: _int(json['totalRows']),
        createdCount: _int(json['createdCount']),
        skippedCount: _int(json['skippedCount']),
        errors: (json['errors'] as List<dynamic>? ?? const [])
            .whereType<Map<String, dynamic>>()
            .map(MigrationImportError.fromJson)
            .toList(),
      );
}

class MigrationImportError {
  const MigrationImportError({
    required this.row,
    required this.field,
    required this.code,
    required this.message,
  });

  final int row;
  final String field;
  final String code;
  final String message;

  factory MigrationImportError.fromJson(Map<String, dynamic> json) =>
      MigrationImportError(
        row: _int(json['row'] ?? json['rowNumber']),
        field: _str(json['field']),
        code: _str(json['code']),
        message: _str(json['message']),
      );
}
