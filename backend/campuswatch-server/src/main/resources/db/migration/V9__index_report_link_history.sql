CREATE INDEX idx_report_incident_link_history
    ON report_incident_link (report_id, valid_from, id);
