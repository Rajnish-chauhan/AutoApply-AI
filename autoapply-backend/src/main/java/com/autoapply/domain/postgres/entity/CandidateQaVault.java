package com.autoapply.domain.postgres.entity;

import jakarta.persistence.Embeddable;

@Embeddable
public class CandidateQaVault {

    private String experienceYears = "1";
    private String noticePeriod = "Immediate";
    private String currentCtc = "0";
    private String expectedCtc = "0";
    private String workAuthorization = "Yes";
    private String requireSponsorship = "No";
    private String willingToRelocate = "Yes";
    private String gender = "Decline to state";

    public String getExperienceYears() {
        return experienceYears;
    }

    public void setExperienceYears(String experienceYears) {
        this.experienceYears = experienceYears;
    }

    public String getNoticePeriod() {
        return noticePeriod;
    }

    public void setNoticePeriod(String noticePeriod) {
        this.noticePeriod = noticePeriod;
    }

    public String getCurrentCtc() {
        return currentCtc;
    }

    public void setCurrentCtc(String currentCtc) {
        this.currentCtc = currentCtc;
    }

    public String getExpectedCtc() {
        return expectedCtc;
    }

    public void setExpectedCtc(String expectedCtc) {
        this.expectedCtc = expectedCtc;
    }

    public String getWorkAuthorization() {
        return workAuthorization;
    }

    public void setWorkAuthorization(String workAuthorization) {
        this.workAuthorization = workAuthorization;
    }

    public String getRequireSponsorship() {
        return requireSponsorship;
    }

    public void setRequireSponsorship(String requireSponsorship) {
        this.requireSponsorship = requireSponsorship;
    }

    public String getWillingToRelocate() {
        return willingToRelocate;
    }

    public void setWillingToRelocate(String willingToRelocate) {
        this.willingToRelocate = willingToRelocate;
    }

    public String getGender() {
        return gender;
    }

    public void setGender(String gender) {
        this.gender = gender;
    }
}
