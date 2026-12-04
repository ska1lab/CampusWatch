package com.campuswatch.module.tracking.service;

import com.campuswatch.module.tracking.dal.AuditFactMapper;
import com.campuswatch.module.tracking.dal.OperationAttemptMapper;
import com.campuswatch.module.tracking.dal.dataobject.AuditFactDO;
import com.campuswatch.module.tracking.dal.dataobject.OperationAttemptDO;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Records committed business audit facts (in caller's transaction) and rejected/failed operation
 * attempts (in an isolated REQUIRES_NEW transaction so attempts survive rollback).
 */
@Service
public class AuditTrailService {

    private final AuditFactMapper auditFactMapper;
    private final OperationAttemptMapper operationAttemptMapper;
    private final Clock clock;

    public AuditTrailService(
            AuditFactMapper auditFactMapper,
            OperationAttemptMapper operationAttemptMapper,
            Clock clock) {
        this.auditFactMapper = auditFactMapper;
        this.operationAttemptMapper = operationAttemptMapper;
        this.clock = clock;
    }

    public void recordFact(
            String domain,
            UUID sourceId,
            long sourceVersion,
            int ordinal,
            String kind,
            UUID campusId,
            UUID actorId,
            Instant occurredAt,
            String fromState,
            String toState,
            UUID confirmationId,
            String visibility,
            String detailsJson) {
        recordFact(
                domain,
                sourceId,
                sourceVersion,
                ordinal,
                kind,
                campusId,
                actorId,
                occurredAt,
                fromState,
                toState,
                null,
                null,
                confirmationId,
                visibility,
                detailsJson);
    }

    public void recordFact(
            String domain,
            UUID sourceId,
            long sourceVersion,
            int ordinal,
            String kind,
            UUID campusId,
            UUID actorId,
            Instant occurredAt,
            String fromState,
            String toState,
            UUID incidentId,
            UUID taskId,
            UUID confirmationId,
            String visibility,
            String detailsJson) {
        AuditFactDO fact = new AuditFactDO();
        fact.setId(UUID.randomUUID());
        fact.setDomain(domain);
        fact.setSourceId(sourceId);
        fact.setSourceVersion(sourceVersion);
        fact.setOrdinal(ordinal);
        fact.setKind(kind);
        fact.setCampusId(campusId);
        fact.setActorId(actorId);
        fact.setOccurredAt(occurredAt);
        fact.setFromState(fromState);
        fact.setToState(toState);
        fact.setIncidentId(incidentId);
        fact.setTaskId(taskId);
        fact.setConfirmationId(confirmationId);
        fact.setVisibility(visibility == null ? "ADMIN" : visibility);
        fact.setDetails(detailsJson == null ? "{}" : detailsJson);
        auditFactMapper.insertIgnoreConflict(fact);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordAttempt(
            String traceId,
            UUID actorId,
            UUID campusId,
            String action,
            UUID targetRef,
            UUID confirmationId,
            String outcome,
            String reasonCode) {
        OperationAttemptDO attempt = new OperationAttemptDO();
        attempt.setId(UUID.randomUUID());
        attempt.setTraceId(traceId == null || traceId.isBlank() ? UUID.randomUUID().toString() : traceId);
        attempt.setActorId(actorId);
        attempt.setCampusId(campusId);
        attempt.setAction(action);
        attempt.setTargetRef(targetRef);
        attempt.setConfirmationId(confirmationId);
        attempt.setOccurredAt(clock.instant());
        attempt.setOutcome(outcome);
        attempt.setReasonCode(reasonCode);
        operationAttemptMapper.insertAttempt(attempt);
    }
}
