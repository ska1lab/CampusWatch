package com.campuswatch.module.confirmation.dal;

import com.campuswatch.module.confirmation.dal.dataobject.ActionConfirmationDO;
import java.util.UUID;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface ActionConfirmationMapper {

    @Insert(
            """
            INSERT INTO action_confirmation (
                id, actor_id, action_type, target_ref, expected_target_version,
                draft_id, revision_no, selected_item_ids, reviewed_digest,
                audience_digest, reviewed_snapshot, confirmed_at
            ) VALUES (
                #{id}, #{actorId}, #{actionType}, #{targetRef}, #{expectedTargetVersion},
                #{draftId}, #{revisionNo}, CAST(#{selectedItemIds} AS jsonb), #{reviewedDigest},
                #{audienceDigest}, CAST(#{reviewedSnapshot} AS jsonb), #{confirmedAt}
            )
            """)
    int insertConfirmation(ActionConfirmationDO confirmation);

    @Select(
            """
            SELECT id, actor_id, action_type, target_ref, expected_target_version,
                   draft_id, revision_no, selected_item_ids::text AS selected_item_ids,
                   reviewed_digest, audience_digest, reviewed_snapshot::text AS reviewed_snapshot,
                   confirmed_at
            FROM action_confirmation
            WHERE id = #{id}
            """)
    ActionConfirmationDO selectById(@Param("id") UUID id);

    @Select(
            """
            SELECT id, actor_id, action_type, target_ref, expected_target_version,
                   draft_id, revision_no, selected_item_ids::text AS selected_item_ids,
                   reviewed_digest, audience_digest, reviewed_snapshot::text AS reviewed_snapshot,
                   confirmed_at
            FROM action_confirmation
            WHERE id = #{id}
            FOR UPDATE
            """)
    ActionConfirmationDO selectByIdForUpdate(@Param("id") UUID id);

    @Select(
            """
            SELECT id, actor_id, action_type, target_ref, expected_target_version,
                   draft_id, revision_no, selected_item_ids::text AS selected_item_ids,
                   reviewed_digest, audience_digest, reviewed_snapshot::text AS reviewed_snapshot,
                   confirmed_at
            FROM action_confirmation
            WHERE draft_id = #{draftId}
            ORDER BY confirmed_at DESC, id DESC
            LIMIT 1
            """)
    ActionConfirmationDO selectLatestByDraftId(@Param("draftId") UUID draftId);
}
