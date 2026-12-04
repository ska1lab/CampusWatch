package com.campuswatch.module.identity.controller;

import com.campuswatch.framework.common.security.AuthenticatedActor;
import com.campuswatch.framework.web.security.BearerTokenExtractor;
import com.campuswatch.framework.web.security.CurrentActor;
import com.campuswatch.module.identity.controller.vo.ActorProfileResponse;
import com.campuswatch.module.identity.controller.vo.SignInRequest;
import com.campuswatch.module.identity.controller.vo.SignInResponse;
import com.campuswatch.module.identity.service.AuthSessionService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final AuthSessionService authSessionService;

    public AuthController(AuthSessionService authSessionService) {
        this.authSessionService = authSessionService;
    }

    @PostMapping("/sessions")
    public ResponseEntity<SignInResponse> signIn(@Valid @RequestBody SignInRequest request) {
        SignInResponse response = authSessionService.signIn(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @DeleteMapping("/sessions/current")
    public ResponseEntity<Void> signOut(HttpServletRequest request) {
        authSessionService.revokeCurrentSession(BearerTokenExtractor.extract(request));
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/me")
    public ActorProfileResponse me(@CurrentActor AuthenticatedActor actor) {
        return authSessionService.getCurrentProfile(actor);
    }
}
