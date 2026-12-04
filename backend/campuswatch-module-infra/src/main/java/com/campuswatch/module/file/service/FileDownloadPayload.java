package com.campuswatch.module.file.service;

public record FileDownloadPayload(FileAssetSnapshot metadata, byte[] content) {}
