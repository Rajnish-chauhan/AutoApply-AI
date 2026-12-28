package com.autoapply.web.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

import java.util.List;

public record ProfileRequest(
        @NotBlank(message = "Full name is required") String fullName,
        @Email(message = "Must be a valid email address") String email,
        String phone,
        String countryCode,
        String linkedinUrl,
        String githubUrl,
        String portfolioUrl,
        String resumePath,
        List<String> skills,
        @Valid QaVaultDto qaVault
) {
    public record QaVaultDto(
            @Pattern(regexp = "^$|\\d+(\\.\\d+)?$", message = "Experience years must be numeric or decimal")
            String experienceYears,
            String noticePeriod,
            @Pattern(regexp = "^$|\\d+(\\.\\d+)?$", message = "Current CTC must be numeric or decimal")
            String currentCtc,
            @Pattern(regexp = "^$|Negotiable|\\d+(\\.\\d+)?$", message = "Expected CTC must be numeric, decimal, or Negotiable")
            String expectedCtc,
            String workAuthorization,
            String requireSponsorship,
            String willingToRelocate,
            String gender
    ) {
    }
}
