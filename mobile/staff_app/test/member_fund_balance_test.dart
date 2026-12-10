import 'package:flutter_test/flutter_test.dart';
import 'package:sacco_staff_app/domain/models.dart';

void main() {
  test('member totals take precedence over fund allocations', () {
    final member = Member.fromJson({
      'savingsBalance': 520000,
      'sharesBalance': 130000,
      'welfareBalance': 40000,
    });
    const allocations = {'savings': 0, 'shares': 1, 'welfare': 2, 'dev': 300000};

    expect(member.balanceForFund('savings', allocations), 520000);
    expect(member.balanceForFund('shares', allocations), 130000);
    expect(member.balanceForFund('welfare', allocations), 40000);
    expect(member.balanceForFund('dev', allocations), 300000);
  });
}
