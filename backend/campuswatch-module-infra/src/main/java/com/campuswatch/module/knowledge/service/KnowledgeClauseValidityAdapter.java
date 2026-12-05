package com.campuswatch.module.knowledge.service;

import com.campuswatch.module.confirmation.service.ClauseValidityLookupPort;
import com.campuswatch.module.knowledge.dal.KbClauseMapper;
import com.campuswatch.module.knowledge.dal.KbSourceMapper;
import com.campuswatch.module.knowledge.dal.KbVersionMapper;
import com.campuswatch.module.knowledge.dal.dataobject.KbClauseVersionDO;
import com.campuswatch.module.knowledge.dal.dataobject.KbSourceDO;
import com.campuswatch.module.knowledge.dal.dataobject.KbVersionDO;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Knowledge-domain adapter supplying live clause validity and material-revision snapshots to
 * confirmation and dispatch guards.
 */
@Component
public class KnowledgeClauseValidityAdapter implements ClauseValidityLookupPort {

    private final KbClauseMapper kbClauseMapper;
    private final KbVersionMapper kbVersionMapper;
    private final KbSourceMapper kbSourceMapper;

    public KnowledgeClauseValidityAdapter(
            KbClauseMapper kbClauseMapper,
            KbVersionMapper kbVersionMapper,
            KbSourceMapper kbSourceMapper) {
        this.kbClauseMapper = kbClauseMapper;
        this.kbVersionMapper = kbVersionMapper;
        this.kbSourceMapper = kbSourceMapper;
    }

    @Override
    public Optional<ClauseValiditySnapshot> findClauseVersion(UUID clauseVersionId) {
        if (clauseVersionId == null) {
            return Optional.empty();
        }
        KbClauseVersionDO cv = kbClauseMapper.selectClauseVersionById(clauseVersionId);
        if (cv == null) {
            return Optional.empty();
        }
        KbVersionDO version = kbVersionMapper.selectById(cv.getVersionId());
        if (version == null) {
            return Optional.empty();
        }
        KbSourceDO source = kbSourceMapper.selectById(version.getSourceId());
        String sourceTitle = source == null ? "公开安全制度" : source.getTitle();
        return Optional.of(
                new ClauseValiditySnapshot(
                        cv.getId(),
                        cv.getClauseId(),
                        version.getId(),
                        cv.getMaterialRevision() == null ? 1L : cv.getMaterialRevision(),
                        version.getStatus(),
                        version.getIndexStatus(),
                        cv.getValidFrom(),
                        cv.getValidUntil(),
                        cv.getWithdrawnAt(),
                        cv.getLocator(),
                        version.getEdition(),
                        sourceTitle));
    }
}
