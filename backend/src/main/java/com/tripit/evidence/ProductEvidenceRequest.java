package com.tripit.evidence;

import java.time.LocalDate;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class ProductEvidenceRequest {

    @NotBlank
    @Size(max = 150)
    private String evidenceReference;

    @NotNull
    private LocalDate usageDate;

    @NotNull
    @Positive
    private Integer people;

    @NotBlank
    @Size(max = 300)
    private String transferMethod;
}
