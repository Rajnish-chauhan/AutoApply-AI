package com.autoapply.service;

import org.springframework.stereotype.Service;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class LocationHierarchyService {

    private static final Map<String, Map<String, List<String>>> LOCATION_DATA = new LinkedHashMap<>();

    static {
        Map<String, List<String>> india = new LinkedHashMap<>();
        india.put("All States", List.of("All Cities"));
        india.put("Karnataka", List.of("All Cities", "Bangalore", "Mysore", "Hubli", "Mangalore"));
        india.put("Maharashtra", List.of("All Cities", "Mumbai", "Pune", "Nagpur", "Thane", "Navi Mumbai"));
        india.put("Tamil Nadu", List.of("All Cities", "Chennai", "Coimbatore", "Madurai", "Trichy"));
        india.put("Delhi NCR", List.of("All Cities", "Delhi", "New Delhi", "Noida", "Gurgaon"));
        india.put("Telangana", List.of("All Cities", "Hyderabad", "Warangal", "Secunderabad"));
        india.put("Gujarat", List.of("All Cities", "Ahmedabad", "Surat", "Vadodara", "Rajkot"));
        LOCATION_DATA.put("India", india);

        Map<String, List<String>> usa = new LinkedHashMap<>();
        usa.put("All States", List.of("All Cities"));
        usa.put("California", List.of("All Cities", "San Francisco", "Los Angeles", "San Jose", "San Diego"));
        usa.put("New York", List.of("All Cities", "New York City", "Buffalo", "Rochester"));
        usa.put("Texas", List.of("All Cities", "Austin", "Houston", "Dallas", "San Antonio"));
        usa.put("Washington", List.of("All Cities", "Seattle", "Bellevue", "Spokane"));
        LOCATION_DATA.put("United States", usa);
    }

    public Map<String, Map<String, List<String>>> getLocationHierarchy() {
        return LOCATION_DATA;
    }

    public String getLocationSearchTerm(String chipText) {
        if (chipText == null || chipText.isBlank()) {
            return "";
        }
        String[] parts = chipText.split(",");
        if (parts.length == 3) {
            String city = parts[0].trim();
            String state = parts[1].trim();
            String country = parts[2].trim();
            if (!"All Cities".equalsIgnoreCase(city)) {
                return city;
            }
            if (!"All States".equalsIgnoreCase(state)) {
                return state;
            }
            return country;
        }
        return chipText.trim();
    }

    public String encodeQueryForUrl(String query, String platform) {
        if (query == null) {
            return "";
        }
        String normalizedPlatform = platform == null ? "" : platform.toLowerCase();
        return switch (normalizedPlatform) {
            case "naukri" -> {
                String slug = query.trim().toLowerCase()
                        .replace("+", "plus")
                        .replace("#", "sharp")
                        .replace(".", "-dot-")
                        .replace(" ", "-");
                yield URLEncoder.encode(slug, StandardCharsets.UTF_8).replace("%2D", "-");
            }
            case "indeed" -> query.trim().replace(" ", "+");
            case "linkedin" -> URLEncoder.encode(query.trim(), StandardCharsets.UTF_8).replace("+", "%20");
            default -> URLEncoder.encode(query.trim(), StandardCharsets.UTF_8);
        };
    }
}
