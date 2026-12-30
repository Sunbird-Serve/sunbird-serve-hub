package org.sunbird.serve.hub.support;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.sunbird.serve.hub.registry.RegistryClient;

/**
 * Exists only on the test classpath. Exercises error handling and Registry error mapping through
 * the real security chain, without adding any business endpoint to the product.
 */
@RestController
@RequestMapping("/test-only")
public class TestOnlyController {

    public record Payload(@NotBlank String name) {
    }

    private final RegistryClient registry;

    public TestOnlyController(RegistryClient registry) {
        this.registry = registry;
    }

    @GetMapping("/registry/{id}")
    JsonNode registry(@PathVariable String id) {
        return registry.get("Thing", id);
    }

    @PostMapping("/validated")
    Payload validated(@Valid @RequestBody Payload payload) {
        return payload;
    }

    @GetMapping("/boom")
    String boom() {
        throw new IllegalStateException("secret internal detail jdbc:postgresql://db/prod");
    }
}
