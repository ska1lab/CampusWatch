package com.campuswatch.module.incident.service;

import com.campuswatch.module.incident.dal.IncidentMapper;
import com.campuswatch.module.incident.dal.IncidentReportMapper;
import com.campuswatch.module.incident.dal.dataobject.IncidentDO;
import com.campuswatch.module.incident.dal.dataobject.IncidentReportDO;
import com.campuswatch.module.knowledge.service.QaContextLookupPort;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Bridges knowledge QA context checks to incident and incident_report tables.
 */
@Component
public class IncidentQaContextLookupAdapter implements QaContextLookupPort {

    private final IncidentMapper incidentMapper;
    private final IncidentReportMapper reportMapper;

    public IncidentQaContextLookupAdapter(
            IncidentMapper incidentMapper, IncidentReportMapper reportMapper) {
        this.incidentMapper = incidentMapper;
        this.reportMapper = reportMapper;
    }

    @Override
    public Optional<IncidentContextSnapshot> findIncident(UUID incidentId) {
        if (incidentId == null) {
            return Optional.empty();
        }
        IncidentDO incident = incidentMapper.selectById(incidentId);
        if (incident == null) {
            return Optional.empty();
        }
        return Optional.of(
                new IncidentContextSnapshot(
                        incident.getId(),
                        incident.getCampusId(),
                        incident.getPhase(),
                        incident.getCurrentRisk()));
    }

    @Override
    public Optional<ReportContextSnapshot> findReport(UUID reportId) {
        if (reportId == null) {
            return Optional.empty();
        }
        IncidentReportDO report = reportMapper.selectById(reportId);
        if (report == null) {
            return Optional.empty();
        }
        return Optional.of(
                new ReportContextSnapshot(
                        report.getId(),
                        report.getReporterId(),
                        report.getOccurredCampusId(),
                        report.getLocation(),
                        report.getDescription()));
    }
}
