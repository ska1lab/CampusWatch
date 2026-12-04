package com.campuswatch.server.architecture.fixtures.controller;

import com.campuswatch.module.infra.dal.health.DatabaseHealthProbe;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class BadDalController {

    private final DatabaseHealthProbe probe;

    public BadDalController(DatabaseHealthProbe probe) {
        this.probe = probe;
    }

    public boolean check() {
        return probe.isUp();
    }
}
