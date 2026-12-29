package com.autoapply.service;

import com.autoapply.domain.postgres.entity.SearchSettings;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class JobSearchFilterServiceTest {

    private final JobSearchFilterService filterService = new JobSearchFilterService();

    private SearchSettings defaultFresherSettings() {
        SearchSettings s = new SearchSettings();
        s.setQueries(List.of("Full Stack Developer", "Java Backend Developer", "Software Engineer"));
        s.setSkipKeywords(List.of("c++", "php", "ruby", ".net"));
        s.setTargetPlatforms(List.of("Indeed", "Naukri", "LinkedIn"));
        s.setExperienceLevel("Fresher");
        s.setLocationScope("Custom Cities & States");
        s.setPreferredLocations(List.of("Noida, Delhi NCR, India", "Bangalore, Karnataka, India"));
        s.setLocationType("All");
        s.setJobType("All");
        return s;
    }

    @Test
    void enforcesEnabledPlatformsAndExcludesUnselectedWebSearch() {
        SearchSettings settings = defaultFresherSettings();
        assertTrue(filterService.evaluateTitleAndCard("LinkedIn", "Java Backend Developer", "Java Backend Developer", "Noida", settings).allowed());
        assertFalse(filterService.evaluateTitleAndCard("Web Search", "Java Backend Developer", "Java Backend Developer", "Noida", settings).allowed());

        settings.setTargetPlatforms(List.of("Indeed", "Web Search"));
        assertTrue(filterService.evaluateTitleAndCard("Web Search", "Java Backend Developer", "Java Backend Developer", "Bangalore", settings).allowed());
        assertFalse(filterService.evaluateTitleAndCard("Naukri", "Java Backend Developer", "Java Backend Developer", "Noida", settings).allowed());
    }

    @Test
    void enforcesSkipKeywordsIncludingSpecialCharsAndRejectsOffTopicRoles() {
        SearchSettings settings = defaultFresherSettings();

        assertFalse(filterService.evaluateTitleAndCard("LinkedIn", "Full Stack Developer", "Accountant", "Noida", settings).allowed());
        assertFalse(filterService.evaluateTitleAndCard("Indeed", "Full Stack Developer", "C++ Embedded Engineer", "Bangalore", settings).allowed());
        assertFalse(filterService.evaluateFullListing(
                "Naukri", "Full Stack Developer", "Full Stack Developer", "Noida",
                "We need a .NET and PHP backend specialist with 1 year experience.", settings).allowed());
        assertTrue(filterService.evaluateFullListing(
                "LinkedIn", "Java Backend Developer", "Fullstack SDE-1 (Java/Spring Boot)", "Bengaluru",
                "Build microservices in Java 21, Spring Boot, PostgreSQL and React. 0-1 years.", settings).allowed());
    }

    @Test
    void enforcesFresherExperienceAndCustomLocationFiltersStrictly() {
        SearchSettings settings = defaultFresherSettings();

        assertFalse(filterService.evaluateTitleAndCard("LinkedIn", "Java Backend Developer", "Senior Java Backend Developer", "Bangalore", settings).allowed());
        assertFalse(filterService.evaluateTitleAndCard("Indeed", "Software Engineer", "Principal Software Engineer", "Noida", settings).allowed());
        assertFalse(filterService.evaluateTitleAndCard("Indeed", "Full Stack Developer", "Software Engineering Manager (Remote)", "Remote", settings).allowed());
        assertFalse(filterService.evaluateTitleAndCard("Indeed", "Full Stack Developer", "Full Stack Developer", "Nagercoil, Tamil Nadu", settings).allowed());
        assertFalse(filterService.evaluateFullListing(
                "Naukri", "Java Backend Developer", "Backend Developer", "Noida",
                "Minimum 5+ years of enterprise backend experience required.", settings).allowed());

        assertTrue(filterService.evaluateFullListing(
                "LinkedIn", "Java Backend Developer", "Associate Java Developer (Fresher)", "Noida, Uttar Pradesh",
                "Freshers welcome! Java, Spring Boot, SQL, REST APIs (0-1 years).", settings).allowed());
    }

    @Test
    void rejectsConsultantsAndCncOperatorsWhenQueriesTargetDeveloperRoles() {
        SearchSettings devSettings = defaultFresherSettings();
        devSettings.setQueries(List.of(
                "Full Stack Developer", "Software Engineer", "Java Backend Developer",
                "spring ai developer", "java developer with ai"));
        devSettings.setLocationScope("Entire Country");

        assertFalse(filterService.evaluateTitleAndCard(
                "Indeed", "spring ai developer", "AI Remediation Consultant_MAST", "India", devSettings).allowed(),
                "Non-developer AI Consultant role must not pass Target Queries filter");
        assertFalse(filterService.evaluateTitleAndCard(
                "Indeed", "Software Engineer", "CNC Programmer", "India", devSettings).allowed(),
                "Manufacturing CNC Programmer must not pass developer queries");
        assertFalse(filterService.evaluateTitleAndCard(
                "LinkedIn", "Full Stack Developer", "Business Development Manager", "Noida", devSettings).allowed(),
                "Business Development Manager must not pass developer queries");
        assertTrue(filterService.evaluateTitleAndCard(
                "Indeed", "spring ai developer", "Java Spring AI Developer", "India", devSettings).allowed());
        assertTrue(filterService.evaluateTitleAndCard(
                "Indeed", "Full Stack Developer", "Full Stack Development Internship", "Noida", devSettings).allowed());
    }
}
