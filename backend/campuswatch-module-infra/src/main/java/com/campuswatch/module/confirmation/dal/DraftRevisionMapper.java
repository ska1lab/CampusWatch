package com.campuswatch.module.confirmation.dal;

import com.campuswatch.module.confirmation.dal.dataobject.DraftRevisionDO;
import java.util.List;
import java.util.UUID;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface DraftRevisionMapper {

    @Insert(
            """
            INSERT INTO draft_revision (
                draft_id, revision_no, payload, editor_id, edit_reason, created_at
            ) VALUES (
                #{draftId}, #{revisionNo}, CAST(#{payload} AS jsonb), #{editorId}, #{editReason}, #{createdAt}
            )
            """)
    int insertRevision(DraftRevisionDO revision);

    @Select(
            """
            SELECT draft_id, revision_no, payload::text AS payload, editor_id, edit_reason, created_at
            FROM draft_revision
            WHERE draft_id = #{draftId}
            ORDER BY revision_no ASC
            """)
    List<DraftRevisionDO> selectByDraftId(@Param("draftId") UUID draftId);

    @Select(
            """
            SELECT draft_id, revision_no, payload::text AS payload, editor_id, edit_reason, created_at
            FROM draft_revision
            WHERE draft_id = #{draftId}
              AND revision_no = #{revisionNo}
            """)
    DraftRevisionDO selectByDraftIdAndRevisionNo(
            @Param("draftId") UUID draftId, @Param("revisionNo") int revisionNo);
}
