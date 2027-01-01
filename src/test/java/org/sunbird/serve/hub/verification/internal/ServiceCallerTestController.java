package org.sunbird.serve.hub.verification.internal;

import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.sunbird.serve.hub.verification.api.SubjectRef;
import org.sunbird.serve.hub.verification.api.VerificationException;
import org.sunbird.serve.hub.verification.api.VerificationId;
import org.sunbird.serve.hub.verification.api.VerificationRequest;
import org.sunbird.serve.hub.verification.api.VerificationType;
import org.sunbird.serve.hub.verification.api.VerificationView;

/**
 * Test sources only. A stand-in for the future Verification service API (Hub #7), used to test
 * service-to-service authentication through the real security chain. It deliberately accepts a
 * caller-supplied consumer ({@code ?consumer=} and {@code X-Verification-Consumer}) and ignores it,
 * to prove the consumer identity comes only from the authenticated service.
 */
@RestController
@RequestMapping("/test-only/service")
class ServiceCallerTestController {

    private final ServiceConsumers consumers;

    ServiceCallerTestController(ServiceConsumers consumers) {
        this.consumers = consumers;
    }

    @GetMapping("/consumer")
    Map<String, String> consumer(Authentication authentication,
            @RequestParam(name = "consumer", required = false) String suppliedConsumer,
            @RequestHeader(name = "X-Verification-Consumer", required = false) String suppliedHeader) {
        return Map.of("consumer", consumers.consumerOf(authentication).value());
    }

    record StartRequest(String subjectId, String value, String idempotencyKey, String consumer) {
    }

    @PostMapping("/verifications")
    Map<String, String> start(Authentication authentication, @RequestBody StartRequest body) {
        VerificationView view = consumers.forAuthenticatedService(authentication).request(new VerificationRequest(
                new SubjectRef("registration", body.subjectId()), new VerificationType("MOBILE_OWNERSHIP"),
                body.value(), body.idempotencyKey()));
        return Map.of("id", view.id().toString(), "status", view.status().name());
    }

    @GetMapping("/verifications/{id}")
    ResponseEntity<Map<String, String>> read(Authentication authentication, @PathVariable("id") String id) {
        return consumers.forAuthenticatedService(authentication).find(VerificationId.parse(id))
                .map(v -> ResponseEntity.ok(Map.of("id", v.id().toString(), "status", v.status().name())))
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("code", "NOT_FOUND")));
    }

    @ExceptionHandler(VerificationException.class)
    ResponseEntity<Map<String, String>> refused(VerificationException e) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("code", e.reason().name()));
    }
}
