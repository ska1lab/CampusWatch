package com.campuswatch.module.knowledge.dal;

import com.campuswatch.module.knowledge.dal.dataobject.KbSourceDO;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface KbSourceMapper {

    @Insert(
            """
            INSERT INTO kb_source (
                id, source_code, title, publisher, public_origin, summary,
                created_by, created_at, updated_at
            )
            VALUES (
                #{id}, #{sourceCode}, #{title}, #{publisher}, #{publicOrigin}, #{summary},
                #{createdBy}, #{createdAt}, #{updatedAt}
            )
            """)
    int insertSource(KbSourceDO source);

    @Update(
            """
            UPDATE kb_source
            SET updated_at = #{updatedAt}
            WHERE id = #{id}
            """)
    int touchUpdatedAt(@Param("id") UUID id, @Param("updatedAt") Instant updatedAt);

    @Select(
            """
            SELECT id, source_code, title, publisher, public_origin, summary,
                   created_by, created_at, updated_at
            FROM kb_source
            WHERE id = #{id}
            """)
    KbSourceDO selectById(@Param("id") UUID id);

    @Select(
            """
            SELECT id, source_code, title, publisher, public_origin, summary,
                   created_by, created_at, updated_at
            FROM kb_source
            WHERE source_code = #{sourceCode}
            """)
    KbSourceDO selectBySourceCode(@Param("sourceCode") String sourceCode);

    @Select(
            """
            <script>
            SELECT s.id, s.source_code, s.title, s.publisher, s.public_origin, s.summary,
                   s.created_by, s.created_at, s.updated_at
            FROM kb_source s
            WHERE (
                NOT EXISTS (SELECT 1 FROM kb_version v0 WHERE v0.source_id = s.id)
                OR EXISTS (
                    SELECT 1 FROM kb_version v
                    WHERE v.source_id = s.id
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
                )
            )
            <if test="filterCampusId != null">
              AND EXISTS (
                  SELECT 1 FROM kb_version vf
                  WHERE vf.source_id = s.id
                    AND (
                      vf.scope_type = 'ALL_CAMPUSES'
                      OR EXISTS (
                          SELECT 1 FROM kb_version_campus vcf
                          WHERE vcf.version_id = vf.id
                            AND vcf.campus_id = #{filterCampusId}
                      )
                    )
              )
            </if>
            <if test="keyword != null and keyword != ''">
              AND (
                  LOWER(s.title) LIKE CONCAT('%', LOWER(#{keyword}), '%')
                  OR LOWER(s.source_code) LIKE CONCAT('%', LOWER(#{keyword}), '%')
                  OR LOWER(s.publisher) LIKE CONCAT('%', LOWER(#{keyword}), '%')
              )
            </if>
            ORDER BY s.updated_at DESC, s.id DESC
            LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<KbSourceDO> selectAdminVisibleSources(
            @Param("campusIds") Collection<UUID> campusIds,
            @Param("filterCampusId") UUID filterCampusId,
            @Param("keyword") String keyword,
            @Param("limit") int limit,
            @Param("offset") int offset);

    @Select(
            """
            <script>
            SELECT COUNT(*)
            FROM kb_source s
            WHERE (
                NOT EXISTS (SELECT 1 FROM kb_version v0 WHERE v0.source_id = s.id)
                OR EXISTS (
                    SELECT 1 FROM kb_version v
                    WHERE v.source_id = s.id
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
                )
            )
            <if test="filterCampusId != null">
              AND EXISTS (
                  SELECT 1 FROM kb_version vf
                  WHERE vf.source_id = s.id
                    AND (
                      vf.scope_type = 'ALL_CAMPUSES'
                      OR EXISTS (
                          SELECT 1 FROM kb_version_campus vcf
                          WHERE vcf.version_id = vf.id
                            AND vcf.campus_id = #{filterCampusId}
                      )
                    )
              )
            </if>
            <if test="keyword != null and keyword != ''">
              AND (
                  LOWER(s.title) LIKE CONCAT('%', LOWER(#{keyword}), '%')
                  OR LOWER(s.source_code) LIKE CONCAT('%', LOWER(#{keyword}), '%')
                  OR LOWER(s.publisher) LIKE CONCAT('%', LOWER(#{keyword}), '%')
              )
            </if>
            </script>
            """)
    long countAdminVisibleSources(
            @Param("campusIds") Collection<UUID> campusIds,
            @Param("filterCampusId") UUID filterCampusId,
            @Param("keyword") String keyword);

    @Select(
            """
            <script>
            SELECT s.id, s.source_code, s.title, s.publisher, s.public_origin, s.summary,
                   s.created_by, s.created_at, s.updated_at
            FROM kb_source s
            WHERE EXISTS (
                SELECT 1 FROM kb_version v
                WHERE v.source_id = s.id
                  AND v.status = 'ACTIVE'
                  AND v.index_status = 'READY'
                  AND v.valid_from &lt;= #{asOf}
                  AND (v.valid_until IS NULL OR v.valid_until &gt; #{asOf})
                  AND (
                      v.scope_type = 'ALL_CAMPUSES'
                      OR EXISTS (
                          SELECT 1 FROM kb_version_campus vc
                          WHERE vc.version_id = v.id
                            AND vc.campus_id = #{campusId}
                      )
                  )
            )
            <if test="keyword != null and keyword != ''">
              AND (
                  LOWER(s.title) LIKE CONCAT('%', LOWER(#{keyword}), '%')
                  OR LOWER(s.source_code) LIKE CONCAT('%', LOWER(#{keyword}), '%')
                  OR LOWER(s.publisher) LIKE CONCAT('%', LOWER(#{keyword}), '%')
              )
            </if>
            ORDER BY s.updated_at DESC, s.id DESC
            LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<KbSourceDO> selectPublicActiveSources(
            @Param("campusId") UUID campusId,
            @Param("asOf") Instant asOf,
            @Param("keyword") String keyword,
            @Param("limit") int limit,
            @Param("offset") int offset);

    @Select(
            """
            <script>
            SELECT COUNT(*)
            FROM kb_source s
            WHERE EXISTS (
                SELECT 1 FROM kb_version v
                WHERE v.source_id = s.id
                  AND v.status = 'ACTIVE'
                  AND v.index_status = 'READY'
                  AND v.valid_from &lt;= #{asOf}
                  AND (v.valid_until IS NULL OR v.valid_until &gt; #{asOf})
                  AND (
                      v.scope_type = 'ALL_CAMPUSES'
                      OR EXISTS (
                          SELECT 1 FROM kb_version_campus vc
                          WHERE vc.version_id = v.id
                            AND vc.campus_id = #{campusId}
                      )
                  )
            )
            <if test="keyword != null and keyword != ''">
              AND (
                  LOWER(s.title) LIKE CONCAT('%', LOWER(#{keyword}), '%')
                  OR LOWER(s.source_code) LIKE CONCAT('%', LOWER(#{keyword}), '%')
                  OR LOWER(s.publisher) LIKE CONCAT('%', LOWER(#{keyword}), '%')
              )
            </if>
            </script>
            """)
    long countPublicActiveSources(
            @Param("campusId") UUID campusId,
            @Param("asOf") Instant asOf,
            @Param("keyword") String keyword);
}
