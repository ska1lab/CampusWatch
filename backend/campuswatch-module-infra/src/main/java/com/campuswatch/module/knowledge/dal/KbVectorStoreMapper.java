package com.campuswatch.module.knowledge.dal;

import com.campuswatch.module.knowledge.dal.dataobject.KbSearchHitRow;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface KbVectorStoreMapper {

    @Insert(
            """
            INSERT INTO public.vector_store (id, content, metadata, embedding)
            VALUES (#{id}, #{content}, CAST(#{metadataJson} AS json), CAST(#{vectorLiteral} AS vector))
            ON CONFLICT (id) DO UPDATE SET
                content = EXCLUDED.content,
                metadata = EXCLUDED.metadata,
                embedding = EXCLUDED.embedding
            """)
    int upsertVector(
            @Param("id") UUID id,
            @Param("content") String content,
            @Param("metadataJson") String metadataJson,
            @Param("vectorLiteral") String vectorLiteral);

    @Delete(
            """
            DELETE FROM public.vector_store
            WHERE id = #{id}
            """)
    int deleteById(@Param("id") UUID id);

    @Select(
            """
            <script>
            WITH ranked AS (
                SELECT ck.id AS chunk_id,
                       cv.id AS clause_version_id,
                       cv.clause_id,
                       c.clause_key,
                       v.id AS version_id,
                       v.edition,
                       s.id AS source_id,
                       s.source_code,
                       s.title AS source_title,
                       s.publisher,
                       cv.locator,
                       cv.clause_title,
                       ck.content AS chunk_content,
                       ck.start_offset,
                       ck.end_offset,
                       GREATEST(0.0, 1.0 - (vs.embedding &lt;=&gt; CAST(#{queryVector} AS vector)))::double precision AS score,
                       v.scope_type,
                       v.valid_from,
                       v.valid_until,
                       v.file_id,
                       ROW_NUMBER() OVER (
                           PARTITION BY cv.id
                           ORDER BY (vs.embedding &lt;=&gt; CAST(#{queryVector} AS vector)) ASC, ck.ordinal ASC
                       ) AS rn
                FROM public.vector_store vs
                INNER JOIN kb_chunk ck ON ck.id = vs.id
                INNER JOIN kb_clause_version cv ON cv.id = ck.clause_version_id
                INNER JOIN kb_clause c ON c.id = cv.clause_id
                INNER JOIN kb_version v ON v.id = cv.version_id
                INNER JOIN kb_source s ON s.id = v.source_id
                WHERE v.status = 'ACTIVE'
                  AND v.index_status = 'READY'
                  AND cv.withdrawn_at IS NULL
                  AND v.valid_from &lt;= #{asOf}
                  AND (v.valid_until IS NULL OR v.valid_until &gt; #{asOf})
                  AND cv.valid_from &lt;= #{asOf}
                  AND (cv.valid_until IS NULL OR cv.valid_until &gt; #{asOf})
                  AND (
                      v.scope_type = 'ALL_CAMPUSES'
                      OR EXISTS (
                          SELECT 1 FROM kb_version_campus vc
                          WHERE vc.version_id = v.id
                            AND vc.campus_id IN
                            <foreach item="cid" collection="campusIds" open="(" separator="," close=")">
                                #{cid}
                            </foreach>
                      )
                  )
                <if test="sourceId != null">
                  AND s.id = #{sourceId}
                </if>
            )
            SELECT chunk_id, clause_version_id, clause_id, clause_key, version_id, edition,
                   source_id, source_code, source_title, publisher, locator, clause_title,
                   chunk_content, start_offset, end_offset, score, scope_type,
                   valid_from, valid_until, file_id
            FROM ranked
            WHERE rn = 1
            ORDER BY score DESC, clause_version_id ASC
            LIMIT #{topK}
            </script>
            """)
    List<KbSearchHitRow> searchActiveClauses(
            @Param("queryVector") String queryVector,
            @Param("campusIds") Collection<UUID> campusIds,
            @Param("sourceId") UUID sourceId,
            @Param("asOf") Instant asOf,
            @Param("topK") int topK);
}
