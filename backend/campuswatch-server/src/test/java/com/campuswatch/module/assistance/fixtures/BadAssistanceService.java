package com.campuswatch.module.assistance.fixtures;

import com.campuswatch.module.incident.dal.fixtures.FakeIncidentMapper;

public class BadAssistanceService {

    private final FakeIncidentMapper incidentMapper;

    public BadAssistanceService(FakeIncidentMapper incidentMapper) {
        this.incidentMapper = incidentMapper;
    }

    public int writeDirectly() {
        return incidentMapper.insertIncident("bypass");
    }
}
