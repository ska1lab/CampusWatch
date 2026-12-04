package com.campuswatch.module.file.dal.dataobject;

import java.util.UUID;

public class FileAssetContentDO {
    private UUID fileId;
    private byte[] content;

    public UUID getFileId() {
        return fileId;
    }

    public void setFileId(UUID fileId) {
        this.fileId = fileId;
    }

    public byte[] getContent() {
        return content;
    }

    public void setContent(byte[] content) {
        this.content = content;
    }
}
