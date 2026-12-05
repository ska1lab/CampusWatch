package com.campuswatch.module.confirmation.dal;

import com.campuswatch.module.confirmation.dal.dataobject.ActionDraftDO;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface ActionDraftMapper {

    @Insert(
            """
            INSERT INTO action_draft (
                id, author_id, source_run_id, origin, action_type, target_ref,
                status, current_revision_no, version, created_at, updated_at
            ) VALUES (
                #{id}, #{authorId}, #{sourceRunId}, #{origin}, #{actionType}, #{targetRef},
                #{status}, #{currentRevisionNo}, #{version}, #{createdAt}, #{updatedAt}
            )
            """)
    int insertDraft(ActionDraftDO draft);

    @Select(
            """
            SELECT id, author_id, source_run_id, origin, action_type, target_ref,
                   status, current_revision_no, version, created_at, updated_at,
                   dismissed_by, dismissed_at, dismiss_reason
            FROM action_draft
            WHERE id = #{id}
            """)
    ActionDraftDO selectById(@Param("id") UUID id);

    @Select(
            """
            SELECT id, author_id, source_run_id, origin, action_type, target_ref,
                   status, current_revision_no, version, created_at, updated_at,
                   dismissed_by, dismissed_at, dismiss_reason
            FROM action_draft
            WHERE id = #{id}
            FOR UPDATE
            """)
    ActionDraftDO selectByIdForUpdate(@Param("id") UUID id);

    @Select(
            """
            <script>
            SELECT id, author_id, source_run_id, origin, action_type, target_ref,
                   status, current_revision_no, version, created_at, updated_at,
                   dismissed_by, dismissed_at, dismiss_reason
            FROM action_draft
            <where>
              <if test="actionType != null">
                AND action_type = #{actionType}
              </if>
              <if test="status != null">
                AND status = #{status}
              </if>
              <if test="origin != null">
                AND origin = #{origin}
              </if>
              <if test="targetRef != null">
                AND target_ref = #{targetRef}
              </if>
            </where>
            ORDER BY updated_at DESC, id DESC
            </script>
            """)
    List<ActionDraftDO> selectDraftsFiltered(
            @Param("actionType") String actionType,
            @Param("status") String status,
            @Param("origin") String origin,
            @Param("targetRef") UUID targetRef);

    @Update(
            """
            UPDATE action_draft
            SET current_revision_no = #{newRevisionNo},
                status = #{status},
                version = version + 1,
                updated_at = #{updatedAt}
            WHERE id = #{id}
              AND current_revision_no = #{expectedRevisionNo}
            """)
    int advanceRevision(
            @Param("id") UUID id,
            @Param("expectedRevisionNo") int expectedRevisionNo,
            @Param("newRevisionNo") int newRevisionNo,
            @Param("status") String status,
            @Param("updatedAt") Instant updatedAt);

    @Update(
            """
            UPDATE action_draft
            SET status = #{status},
                version = version + 1,
                updated_at = #{updatedAt}
            WHERE id = #{id}
            """)
    int updateStatus(
            @Param("id") UUID id,
            @Param("status") String status,
            @Param("updatedAt") Instant updatedAt);

    @Update(
            """
            UPDATE action_draft
            SET status = 'DISMISSED',
                dismissed_by = #{dismissedBy},
                dismissed_at = #{dismissedAt},
                dismiss_reason = #{dismissReason},
                version = version + 1,
                updated_at = #{dismissedAt}
            WHERE id = #{id}
              AND current_revision_no = #{expectedRevisionNo}
              AND status IN ('DRAFT', 'CONFIRMED')
            """)
    int markDismissed(
            @Param("id") UUID id,
            @Param("expectedRevisionNo") int expectedRevisionNo,
            @Param("dismissedBy") UUID dismissedBy,
            @Param("dismissedAt") Instant dismissedAt,
            @Param("dismissReason") String dismissReason);
}
