package com.campuswatch.module.confirmation.dal;

import com.campuswatch.module.confirmation.dal.dataobject.DraftCitationDO;
import java.util.List;
import java.util.UUID;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface DraftCitationMapper {

    @Insert(
            """
            INSERT INTO draft_citation (
                id, draft_id, revision_no, clause_version_id, clause_id,
                material_revision, is_critical, supported_statement,
                locator, edition, source_title, created_at
            ) VALUES (
                #{id}, #{draftId}, #{revisionNo}, #{clauseVersionId}, #{clauseId},
                #{materialRevision}, #{isCritical}, #{supportedStatement},
                #{locator}, #{edition}, #{sourceTitle}, #{createdAt}
            )
            """)
    int insertCitation(DraftCitationDO citation);

    @Select(
            """
            SELECT id, draft_id, revision_no, clause_version_id, clause_id,
                   material_revision, is_critical, supported_statement,
                   locator, edition, source_title, created_at
            FROM draft_citation
            WHERE draft_id = #{draftId}
              AND revision_no = #{revisionNo}
            ORDER BY created_at ASC, id ASC
            """)
    List<DraftCitationDO> selectByDraftAndRevision(
            @Param("draftId") UUID draftId, @Param("revisionNo") int revisionNo);
}
