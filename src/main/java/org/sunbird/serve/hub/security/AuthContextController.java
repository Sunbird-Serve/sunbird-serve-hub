package org.sunbird.serve.hub.security;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Minimal authenticated endpoint used to verify the Keycloak integration end to end. */
@RestController
@RequestMapping("/auth")
@Tag(name = "Authentication")
public class AuthContextController {

    @GetMapping("/identity")
    @Operation(summary = "Issuer and subject of the caller's validated access token",
            description = "Returns only the token issuer and subject. No token, email or profile data.")
    public AuthenticatedIdentity identity(@AuthenticationPrincipal Jwt jwt) {
        return AuthenticatedIdentity.from(jwt);
    }
}
