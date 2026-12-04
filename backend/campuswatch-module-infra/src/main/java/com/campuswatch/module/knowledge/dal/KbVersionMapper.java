package com.campuswatch.module.knowledge.dal;

import com.campuswatch.module.knowledge.dal.dataobject.KbVersionDO;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface KbVersionMapper {

    @Insert(
            """
            INSERT INTO kb_version (
                id, source_id, edition, file_id, digest, scope_type,
                status, index_status, failure_step, failure_message, index_attempt_count,
                valid_from, valid_until, change_summary, supersedes_version_id,
                reviewed_by, reviewed_at, review_reason, version,
                created_by, created_at, updated_at
            )
            VALUES (
                #{id}, #{sourceId}, #{edition}, #{fileId}, #{digest}, #{scopeType},
                #{status}, #{indexStatus}, #{failureStep}, #{failureMessage}, #{indexAttemptCount},
                #{validFrom}, #{validUntil}, #{changeSummary}, #{supersedesVersionId},
                #{reviewedBy}, #{reviewedAt}, #{reviewReason}, #{version},
                #{createdBy}, #{createdAt}, #{updatedAt}
            )
            """)
    int insertVersion(KbVersionDO version);

    @Insert(
            """
            INSERT INTO kb_version_campus (version_id, campus_id)
            VALUES (#{versionId}, #{campusId})
            ON CONFLICT (version_id, campus_id) DO NOTHING
            """)
    int insertVersionCampus(@Param("versionId") UUID versionId, @Param("campusId") UUID campusId);

    @Select(
            """
            SELECT campus_id
            FROM kb_version_campus
            WHERE version_id = #{versionId}
            ORDER BY campus_id ASC
            """)
    List<UUID> selectCampusIdsByVersionId(@Param("versionId") UUID versionId);

    @Select(
            """
            SELECT id, source_id, edition, file_id, digest, scope_type,
                   status, index_status, failure_step, failure_message, index_attempt_count,
                   valid_from, valid_until, change_summary, supersedes_version_id,
                   reviewed_by, reviewed_at, review_reason, version,
                   created_by, created_at, updated_at
            FROM kb_version
            WHERE id = #{id}
            """)
    KbVersionDO selectById(@Param("id") UUID id);

    @Select(
            """
            SELECT id, source_id, edition, file_id, digest, scope_type,
                   status, index_status, failure_step, failure_message, index_attempt_count,
                   valid_from, valid_until, change_summary, supersedes_version_id,
                   reviewed_by, reviewed_at, review_reason, version,
                   created_by, created_at, updated_at
            FROM kb_version
            WHERE id = #{id}
            FOR UPDATE
            """)
    KbVersionDO selectByIdForUpdate(@Param("id") UUID id);

    @Select(
            """
            SELECT id, source_id, edition, file_id, digest, scope_type,
                   status, index_status, failure_step, failure_message, index_attempt_count,
                   valid_from, valid_until, change_summary, supersedes_version_id,
                   reviewed_by, reviewed_at, review_reason, version,
                   created_by, created_at, updated_at
            FROM kb_version
            WHERE source_id = #{sourceId} AND edition = #{edition}
            """)
    KbVersionDO selectBySourceAndEdition(
            @Param("sourceId") UUID sourceId, @Param("edition") String edition);

    @Select(
            """
            SELECT id, source_id, edition, file_id, digest, scope_type,
                   status, index_status, failure_step, failure_message, index_attempt_count,
                   valid_from, valid_until, change_summary, supersedes_version_id,
                   reviewed_by, reviewed_at, review_reason, version,
                   created_by, created_at, updated_at
            FROM kb_version
            WHERE source_id = #{sourceId}
            ORDER BY created_at DESC, id DESC
            """)
    List<KbVersionDO> selectBySourceId(@Param("sourceId") UUID sourceId);

    @Select(
            """
            SELECT id, source_id, edition, file_id, digest, scope_type,
                   status, index_status, failure_step, failure_message, index_attempt_count,
                   valid_from, valid_until, change_summary, supersedes_version_id,
                   reviewed_by, reviewed_at, review_reason, version,
                   created_by, created_at, updated_at
            FROM kb_version
            WHERE file_id = #{fileId}
            ORDER BY created_at DESC, id DESC
            """)
    List<KbVersionDO> selectByFileId(@Param("fileId") UUID fileId);

    @Update(
            """
            UPDATE kb_version
            SET index_status = #{indexStatus},
                failure_step = #{failureStep},
                failure_message = #{failureMessage},
                index_attempt_count = index_attempt_count + 1,
                updated_at = #{updatedAt}
            WHERE id = #{id}
            """)
    int updateIndexState(
            @Param("id") UUID id,
            @Param("indexStatus") String indexStatus,
            @Param("failureStep") String failureStep,
            @Param("failureMessage") String failureMessage,
            @Param("updatedAt") Instant updatedAt);

    @Update(
            """
            UPDATE kb_version
            SET status = #{status},
                valid_from = #{validFrom},
                valid_until = #{validUntil},
                supersedes_version_id = #{supersedesVersionId},
                reviewed_by = #{reviewedBy},
                reviewed_at = #{reviewedAt},
                review_reason = #{reviewReason},
                version = version + 1,
                updated_at = #{updatedAt}
            WHERE id = #{id}
              AND version = #{expectedVersion}
            """)
    int updateReviewDecision(
            @Param("id") UUID id,
            @Param("expectedVersion") long expectedVersion,
            @Param("status") String status,
            @Param("validFrom") Instant validFrom,
            @Param("validUntil") Instant validUntil,
            @Param("supersedesVersionId") UUID supersedesVersionId,
            @Param("reviewedBy") UUID reviewedBy,
            @Param("reviewedAt") Instant reviewedAt,
            @Param("reviewReason") String reviewReason,
            @Param("updatedAt") Instant updatedAt);
}
