package com.autoapply.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class LocationHierarchyServiceTest {

    private final LocationHierarchyService service = new LocationHierarchyService();

    @Test
    void resolvesHierarchicalLocationSearchTerms() {
        assertEquals("Mumbai", service.getLocationSearchTerm("Mumbai, Maharashtra, India"));
        assertEquals("Karnataka", service.getLocationSearchTerm("All Cities, Karnataka, India"));
        assertEquals("India", service.getLocationSearchTerm("All Cities, All States, India"));
    }

    @Test
    void encodesQueriesPerPlatformRules() {
        assertEquals("java-plusplus-spring", service.encodeQueryForUrl("Java ++ Spring", "naukri").replace("--", "-"));
        assertEquals("csharp-dot-net", service.encodeQueryForUrl("C#.NET", "naukri").replace("--", "-"));
        assertEquals("Spring+Boot+Developer", service.encodeQueryForUrl("Spring Boot Developer", "indeed"));
        assertEquals("Full%20Stack%20Engineer", service.encodeQueryForUrl("Full Stack Engineer", "linkedin"));
    }
}
