package com.campuswatch.module.knowledge.dal;

import com.campuswatch.module.knowledge.dal.dataobject.KbChunkDO;
import com.campuswatch.module.knowledge.dal.dataobject.KbClauseDO;
import com.campuswatch.module.knowledge.dal.dataobject.KbClauseVersionDO;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface KbClauseMapper {

    @Insert(
            """
            INSERT INTO kb_clause (id, source_id, clause_key, material_revision, created_at, updated_at)
            VALUES (#{id}, #{sourceId}, #{clauseKey}, #{materialRevision}, #{createdAt}, #{updatedAt})
            ON CONFLICT (source_id, clause_key) DO NOTHING
            """)
    int insertClauseIgnoreConflict(KbClauseDO clause);

    @Select(
            """
            SELECT id, source_id, clause_key, material_revision, created_at, updated_at
            FROM kb_clause
            WHERE source_id = #{sourceId} AND clause_key = #{clauseKey}
            """)
    KbClauseDO selectClauseBySourceAndKey(
            @Param("sourceId") UUID sourceId, @Param("clauseKey") String clauseKey);

    @Update(
            """
            UPDATE kb_clause
            SET material_revision = material_revision + 1,
                updated_at = #{updatedAt}
            WHERE source_id = #{sourceId} AND clause_key = #{clauseKey}
            """)
    int incrementMaterialRevision(
            @Param("sourceId") UUID sourceId,
            @Param("clauseKey") String clauseKey,
            @Param("updatedAt") Instant updatedAt);

    @Insert(
            """
            INSERT INTO kb_clause_version (
                id, clause_id, version_id, clause_order, locator, clause_title,
                original_text, valid_from, valid_until, withdrawn_at, created_at
            )
            VALUES (
                #{id}, #{clauseId}, #{versionId}, #{clauseOrder}, #{locator}, #{clauseTitle},
                #{originalText}, #{validFrom}, #{validUntil}, #{withdrawnAt}, #{createdAt}
            )
            ON CONFLICT (version_id, clause_id) DO UPDATE SET
                clause_order = EXCLUDED.clause_order,
                locator = EXCLUDED.locator,
                clause_title = EXCLUDED.clause_title,
                original_text = EXCLUDED.original_text,
                valid_from = EXCLUDED.valid_from,
                valid_until = EXCLUDED.valid_until
            """)
    int upsertClauseVersion(KbClauseVersionDO clauseVersion);

    @Select(
            """
            SELECT cv.id, cv.clause_id, cv.version_id, cv.clause_order, cv.locator,
                   cv.clause_title, cv.original_text, cv.valid_from, cv.valid_until,
                   cv.withdrawn_at, cv.created_at,
                   c.clause_key, c.material_revision,
                   (SELECT COUNT(*) FROM kb_chunk ck WHERE ck.clause_version_id = cv.id) AS chunk_count
            FROM kb_clause_version cv
            INNER JOIN kb_clause c ON c.id = cv.clause_id
            WHERE cv.version_id = #{versionId}
            ORDER BY cv.clause_order ASC, cv.id ASC
            """)
    List<KbClauseVersionDO> selectClauseVersionsByVersionId(@Param("versionId") UUID versionId);

    @Select(
            """
            SELECT cv.id, cv.clause_id, cv.version_id, cv.clause_order, cv.locator,
                   cv.clause_title, cv.original_text, cv.valid_from, cv.valid_until,
                   cv.withdrawn_at, cv.created_at,
                   c.clause_key, c.material_revision,
                   (SELECT COUNT(*) FROM kb_chunk ck WHERE ck.clause_version_id = cv.id) AS chunk_count
            FROM kb_clause_version cv
            INNER JOIN kb_clause c ON c.id = cv.clause_id
            WHERE cv.id = #{id}
            """)
    KbClauseVersionDO selectClauseVersionById(@Param("id") UUID id);

    @Select(
            """
            SELECT cv.id, cv.clause_id, cv.version_id, cv.clause_order, cv.locator,
                   cv.clause_title, cv.original_text, cv.valid_from, cv.valid_until,
                   cv.withdrawn_at, cv.created_at,
                   c.clause_key, c.material_revision,
                   (SELECT COUNT(*) FROM kb_chunk ck WHERE ck.clause_version_id = cv.id) AS chunk_count
            FROM kb_clause_version cv
            INNER JOIN kb_clause c ON c.id = cv.clause_id
            WHERE cv.version_id = #{versionId} AND cv.clause_order = #{clauseOrder}
            """)
    KbClauseVersionDO selectClauseVersionByOrder(
            @Param("versionId") UUID versionId, @Param("clauseOrder") int clauseOrder);

    @Update(
            """
            UPDATE kb_clause_version
            SET valid_from = #{validFrom},
                valid_until = #{validUntil}
            WHERE version_id = #{versionId}
            """)
    int updateValidityByVersionId(
            @Param("versionId") UUID versionId,
            @Param("validFrom") Instant validFrom,
            @Param("validUntil") Instant validUntil);

    @Update(
            """
            UPDATE kb_clause_version
            SET withdrawn_at = #{withdrawnAt}
            WHERE version_id = #{versionId}
              AND withdrawn_at IS NULL
            """)
    int markWithdrawnByVersionId(
            @Param("versionId") UUID versionId, @Param("withdrawnAt") Instant withdrawnAt);

    @Insert(
            """
            INSERT INTO kb_chunk (id, clause_version_id, ordinal, start_offset, end_offset, content, created_at)
            VALUES (#{id}, #{clauseVersionId}, #{ordinal}, #{startOffset}, #{endOffset}, #{content}, #{createdAt})
            ON CONFLICT (clause_version_id, ordinal) DO UPDATE SET
                start_offset = EXCLUDED.start_offset,
                end_offset = EXCLUDED.end_offset,
                content = EXCLUDED.content
            """)
    int upsertChunk(KbChunkDO chunk);

    @Select(
            """
            SELECT id, clause_version_id, ordinal, start_offset, end_offset, content, created_at
            FROM kb_chunk
            WHERE clause_version_id = #{clauseVersionId}
            ORDER BY ordinal ASC
            """)
    List<KbChunkDO> selectChunksByClauseVersionId(@Param("clauseVersionId") UUID clauseVersionId);

    @Select(
            """
            SELECT ck.id
            FROM kb_chunk ck
            INNER JOIN kb_clause_version cv ON cv.id = ck.clause_version_id
            WHERE cv.version_id = #{versionId}
            ORDER BY ck.id ASC
            """)
    List<UUID> selectChunkIdsByVersionId(@Param("versionId") UUID versionId);

    @Delete(
            """
            DELETE FROM kb_chunk
            WHERE id = #{id}
            """)
    int deleteChunkById(@Param("id") UUID id);

    @Select(
            """
            SELECT COUNT(*)
            FROM kb_clause_version
            WHERE version_id = #{versionId}
            """)
    int countClausesByVersionId(@Param("versionId") UUID versionId);

    @Select(
            """
            SELECT COUNT(*)
            FROM kb_chunk ck
            INNER JOIN kb_clause_version cv ON cv.id = ck.clause_version_id
            WHERE cv.version_id = #{versionId}
            """)
    int countChunksByVersionId(@Param("versionId") UUID versionId);
}
