package com.campuswatch.module.file.service;

import com.campuswatch.framework.common.security.AuthenticatedActor;

/**
 * Extension point allowing business domains (knowledge, incident, task feedback, closure)
 * to grant download permission on a file asset based on domain relationships.
 */
public interface FileDownloadAccessPolicy {

    boolean supports(FilePurpose purpose);

    boolean canDownload(AuthenticatedActor actor, FileAssetSnapshot asset);
}
