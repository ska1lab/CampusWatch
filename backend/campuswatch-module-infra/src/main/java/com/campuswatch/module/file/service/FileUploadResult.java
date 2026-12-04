package com.campuswatch.module.file.service;

import com.campuswatch.module.file.controller.vo.FileAssetResponse;

public record FileUploadResult(FileAssetResponse response, boolean replayed) {}
