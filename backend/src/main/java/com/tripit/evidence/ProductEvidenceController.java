package com.tripit.evidence;

import java.security.Principal;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class ProductEvidenceController {

    private final ProductEvidenceService evidenceService;

    @PutMapping("/api/me/products/{productId}/evidence")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void submit(
            @PathVariable("productId") long productId,
            @Valid @RequestBody ProductEvidenceRequest request,
            Principal principal
    ) {
        evidenceService.submit(productId, principal.getName(), request);
    }
}
