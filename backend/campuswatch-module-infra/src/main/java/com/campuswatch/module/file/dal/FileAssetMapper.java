package com.campuswatch.module.file.dal;

import com.campuswatch.module.file.dal.dataobject.FileAssetContentDO;
import com.campuswatch.module.file.dal.dataobject.FileAssetDO;
import java.util.UUID;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface FileAssetMapper {

    @Insert(
            """
            INSERT INTO file_asset (
                id, uploader_id, purpose, original_filename, storage_ref,
                media_type, size, digest, validation_status, created_at
            )
            VALUES (
                #{id}, #{uploaderId}, #{purpose}, #{originalFilename}, #{storageRef},
                #{mediaType}, #{size}, #{digest}, #{validationStatus}, #{createdAt}
            )
            """)
    int insertFileAsset(FileAssetDO asset);

    @Insert(
            """
            INSERT INTO file_asset_content (file_id, content)
            VALUES (#{fileId}, #{content})
            """)
    int insertFileContent(FileAssetContentDO content);

    @Select(
            """
            SELECT id, uploader_id, purpose, original_filename, storage_ref,
                   media_type, size, digest, validation_status, created_at
            FROM file_asset
            WHERE id = #{id}
            """)
    FileAssetDO selectById(@Param("id") UUID id);

    @Select(
            """
            SELECT file_id, content
            FROM file_asset_content
            WHERE file_id = #{fileId}
            """)
    FileAssetContentDO selectContentByFileId(@Param("fileId") UUID fileId);
}
