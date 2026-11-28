package com.methaltech.sacco.member;

public record DocumentStorageObject(
        String storageKey,
        String filename,
        String contentType,
        byte[] content) {
}
