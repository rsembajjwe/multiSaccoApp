package com.methaltech.sacco.member;

public interface DocumentStorageService {
    String store(String tenantId, String memberId, String documentType, String originalFilename, String contentType, byte[] content);
    String storeTenantEvidence(String tenantId, String subjectType, String subjectId, String originalFilename, String contentType, byte[] content);
    DocumentStorageObject read(String storageKey);
    DocumentStorageActionResult dispose(String storageKey);
}
