package com.campuswatch.module.incident.service;

import com.campuswatch.module.confirmation.service.RiskIncidentTargetSnapshot;
import com.campuswatch.module.confirmation.service.RiskTargetLookupPort;
import com.campuswatch.module.incident.dal.IncidentMapper;
import com.campuswatch.module.incident.dal.dataobject.IncidentDO;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Bridges confirmation domain lookups for {@code SET_RISK_LEVEL} drafts to the incident table.
 */
@Component
public class IncidentRiskTargetLookupAdapter implements RiskTargetLookupPort {

    private final IncidentMapper incidentMapper;

    public IncidentRiskTargetLookupAdapter(IncidentMapper incidentMapper) {
        this.incidentMapper = incidentMapper;
    }

    @Override
    public Optional<RiskIncidentTargetSnapshot> findIncidentTarget(UUID incidentId) {
        if (incidentId == null) {
            return Optional.empty();
        }
        IncidentDO incident = incidentMapper.selectById(incidentId);
        if (incident == null) {
            return Optional.empty();
        }
        return Optional.of(
                new RiskIncidentTargetSnapshot(
                        incident.getId(),
                        incident.getCampusId(),
                        incident.getPhase(),
                        incident.getCurrentRisk(),
                        incident.getVersion() == null ? 1L : incident.getVersion()));
    }
}
