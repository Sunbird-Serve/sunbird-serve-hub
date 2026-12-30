package org.sunbird.serve.hub.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;

class AuthenticatedIdentityTest {

    @Test
    void takesIssuerAndSubjectFromTheToken() {
        Jwt jwt = mock(Jwt.class);
        when(jwt.getClaimAsString("iss")).thenReturn("https://kc/realms/serve");
        when(jwt.getSubject()).thenReturn("sub-1");

        AuthenticatedIdentity identity = AuthenticatedIdentity.from(jwt);

        assertThat(identity.issuer()).isEqualTo("https://kc/realms/serve");
        assertThat(identity.subject()).isEqualTo("sub-1");
        // No other claim, such as email, is read.
        verify(jwt).getClaimAsString("iss");
        verify(jwt).getSubject();
        verifyNoMoreInteractions(jwt);
    }
}
