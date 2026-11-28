import 'package:flutter_test/flutter_test.dart';
import 'package:sacco_staff_app/data/admin_repository.dart';

void main() {
  test('organization KYC document parses lifecycle metadata', () {
    final document = OrganizationKycDocument.fromJson({
      'id': 'document_1',
      'documentType': 'registration_certificate',
      'originalName': 'certificate.pdf',
      'verificationStatus': 'superseded',
      'reviewReason': '',
      'certificateNumber': 'CERT-2026-1',
      'issuingAuthority': 'Registrar',
      'issueDate': '2026-01-01',
      'expiryDate': '2027-01-01',
      'supersededByDocumentId': 'document_2',
      'expired': false,
    });

    expect(document.certificateNumber, 'CERT-2026-1');
    expect(document.verificationStatus, 'superseded');
    expect(document.supersededByDocumentId, 'document_2');
    expect(document.expired, isFalse);
  });

  test('organization KYC readiness preserves missing requirements', () {
    final readiness = OrganizationKycReadiness.fromJson({
      'ready': false,
      'missingRequirements': [
        'verified SACCO bylaws',
        'confirmed bank confirmation document',
      ],
    });

    expect(readiness.ready, isFalse);
    expect(readiness.missingRequirements, hasLength(2));
  });
}
