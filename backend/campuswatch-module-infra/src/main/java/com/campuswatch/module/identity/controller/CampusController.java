package com.campuswatch.module.identity.controller;

import com.campuswatch.framework.common.security.AuthenticatedActor;
import com.campuswatch.framework.web.security.CurrentActor;
import com.campuswatch.module.identity.controller.vo.CampusListResponse;
import com.campuswatch.module.identity.controller.vo.CampusResponderListResponse;
import com.campuswatch.module.identity.service.CampusDirectoryService;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/campuses")
public class CampusController {

    private final CampusDirectoryService campusDirectoryService;

    public CampusController(CampusDirectoryService campusDirectoryService) {
        this.campusDirectoryService = campusDirectoryService;
    }

    @GetMapping
    public CampusListResponse listCampuses(
            @CurrentActor AuthenticatedActor actor,
            @RequestParam(name = "scope", required = false) String scope) {
        return campusDirectoryService.listCampuses(actor, scope);
    }

    @GetMapping("/{campusId}/responders")
    public CampusResponderListResponse listCampusResponders(
            @CurrentActor AuthenticatedActor actor, @PathVariable("campusId") UUID campusId) {
        return campusDirectoryService.listCampusResponders(actor, campusId);
    }
}
