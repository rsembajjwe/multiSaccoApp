import 'dart:typed_data';

import '../api_contract.dart';
import '../domain/models.dart';
import 'api_client.dart';

class DepositNotificationRoute {
  const DepositNotificationRoute({
    required this.mode,
    required this.smsCreditBalance,
    required this.emailAvailable,
    required this.smsAvailable,
  });

  final String mode;
  final int smsCreditBalance;
  final bool emailAvailable;
  final bool smsAvailable;

  factory DepositNotificationRoute.fromJson(Map<String, dynamic> json) =>
      DepositNotificationRoute(
        mode: json['mode'] as String? ?? 'email',
        smsCreditBalance: (json['smsCreditBalance'] as num?)?.toInt() ?? 0,
        emailAvailable: json['emailAvailable'] as bool? ?? false,
        smsAvailable: json['smsAvailable'] as bool? ?? false,
      );
}

class ProfileRepository {
  ProfileRepository(this._api);

  final ApiClient _api;

  static const _prefsPath = '/member-auth/notification-preferences';
  static const _depositRoutePath = '/member-auth/deposit-notification-route';

  Future<MemberProfile> me() async {
    final data = await _api.get(ApiPaths.me);
    return MemberProfile.fromJson(data);
  }

  /// Channel -> enabled map (email, sms, push, whatsapp), parsed defensively.
  Future<Map<String, bool>> channels() async {
    final data = await _api.get(_prefsPath);
    final src = (data['channels'] as Map<String, dynamic>?) ?? data;
    final out = <String, bool>{};
    src.forEach((k, v) {
      if (v is bool) {
        out[k] = v;
      } else if (v is Map && v['enabled'] is bool) {
        out[k] = v['enabled'] as bool;
      }
    });
    return out;
  }

  Future<void> setChannel(String channel, bool enabled) async {
    await _api.put(_prefsPath, {'channel': channel, 'enabled': enabled});
  }

  Future<DepositNotificationRoute> depositNotificationRoute() async =>
      DepositNotificationRoute.fromJson(await _api.get(_depositRoutePath));

  Future<DepositNotificationRoute> setDepositNotificationRoute(
          String mode) async =>
      DepositNotificationRoute.fromJson(
          await _api.put(_depositRoutePath, {'mode': mode}));

  Future<void> uploadPhoto(String filePath) =>
      _api.uploadFile(ApiPaths.profilePhoto, filePath);

  Future<Uint8List?> photo() => _api.getBytes(ApiPaths.profilePhoto);

  Future<void> updateContact({String? phone, String? whatsapp, String? email}) async {
    await _api.patch(ApiPaths.profileUpdate, {
      if (phone != null) 'phone': phone,
      if (whatsapp != null) 'whatsapp': whatsapp,
      if (email != null) 'email': email,
    });
  }
}
