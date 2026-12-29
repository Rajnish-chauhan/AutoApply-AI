package com.autoapply.automation;

import com.autoapply.domain.postgres.entity.SearchSettings;
import com.autoapply.service.BotLogService;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Rapid HTTP/Jsoup job scraper targeting public job search endpoints
 * (LinkedIn Guest Jobs API & Remotive/public career feeds) for Web Scanner and RAG live market search.
 */
@Service
public class JobScraperService {

    private static final String USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36";

    private final HttpClient httpClient;
    private final BotLogService botLogService;

    public JobScraperService(BotLogService botLogService) {
        this.botLogService = botLogService;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    public List<ScrapedJobResult> fastScrapeJobs(String query, String location, int limit) {
        return fastScrapeJobs(query, location, limit, 0);
    }

    public List<ScrapedJobResult> fastScrapeJobs(String query, String location, int limit, int startOffset) {
        return fastScrapeJobs(query, location, limit, startOffset, false);
    }

    public List<ScrapedJobResult> fastScrapeJobs(
            String query, String location, int limit, int startOffset, boolean easyApplyOnly) {
        return fastScrapeJobs(query, location, limit, startOffset, easyApplyOnly, null);
    }

    public List<ScrapedJobResult> fastScrapeJobs(
            String query,
            String location,
            int limit,
            int startOffset,
            boolean easyApplyOnly,
            SearchSettings settings) {
        String effectiveQuery = (query == null || query.isBlank()) ? "Software Engineer" : query.trim();
        String effectiveLocation = (location == null || location.isBlank()) ? "India" : location.trim();
        int maxResults = Math.max(1, Math.min(limit, 25));
        int offset = Math.max(0, startOffset);

        botLogService.info("SCRAPER", "Fast scraper: Searching '" + effectiveQuery + "' in '" + effectiveLocation + "' (offset " + offset + ")...");
        List<ScrapedJobResult> results = new ArrayList<>();

        // 1. LinkedIn Public Guest Job Postings API via Jsoup
        try {
            String qEnc = URLEncoder.encode(effectiveQuery, StandardCharsets.UTF_8);
            String locEnc = URLEncoder.encode(effectiveLocation, StandardCharsets.UTF_8);
            StringBuilder apiUrl = new StringBuilder("https://www.linkedin.com/jobs-guest/jobs/api/seeMoreJobPostings/search?keywords=")
                    .append(qEnc)
                    .append("&location=").append(locEnc)
                    .append("&f_TPR=r172800")
                    .append("&start=").append(offset);
            if (easyApplyOnly) {
                apiUrl.append("&f_AL=true");
            }
            if (settings != null) {
                if ("Fresher".equalsIgnoreCase(settings.getExperienceLevel())) apiUrl.append("&f_E=1%2C2");
                else if ("Mid".equalsIgnoreCase(settings.getExperienceLevel())) apiUrl.append("&f_E=3");
                else if ("Senior".equalsIgnoreCase(settings.getExperienceLevel())) apiUrl.append("&f_E=4%2C5");

                if ("Full-time".equalsIgnoreCase(settings.getJobType())) apiUrl.append("&f_JT=F");
                else if ("Internship".equalsIgnoreCase(settings.getJobType())) apiUrl.append("&f_JT=I");
                else if ("Contract".equalsIgnoreCase(settings.getJobType())) apiUrl.append("&f_JT=C");

                if ("Remote".equalsIgnoreCase(settings.getLocationType())) apiUrl.append("&f_WT=2");
                else if ("Hybrid".equalsIgnoreCase(settings.getLocationType())) apiUrl.append("&f_WT=3");
                else if ("On-site".equalsIgnoreCase(settings.getLocationType())) apiUrl.append("&f_WT=1");
            }

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(apiUrl.toString()))
                    .header("User-Agent", USER_AGENT)
                    .timeout(Duration.ofSeconds(12))
                    .GET()
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 200 && response.body() != null) {
                Document doc = Jsoup.parse(response.body());
                Elements cards = doc.select("div.base-card, li");
                for (Element card : cards) {
                    if (results.size() >= maxResults) {
                        break;
                    }
                    Element titleEl = card.selectFirst("h3.base-search-card__title");
                    Element companyEl = card.selectFirst("h4.base-search-card__subtitle a, h4.base-search-card__subtitle");
                    Element linkEl = card.selectFirst("a.base-card__full-link");
                    Element locEl = card.selectFirst("span.job-search-card__location");

                    if (titleEl != null && linkEl != null) {
                        String title = titleEl.text().trim();
                        String company = companyEl != null ? companyEl.text().trim() : "Tech Company";
                        String rawHref = linkEl.attr("href").trim();
                        String cleanUrl = com.autoapply.service.JobApplicationService.canonicalizeUrl(rawHref);
                        String jobLoc = locEl != null ? locEl.text().trim() : effectiveLocation;

                        if (!title.isBlank() && !cleanUrl.isBlank()) {
                            results.add(new ScrapedJobResult(
                                    title,
                                    company,
                                    jobLoc,
                                    "LinkedIn",
                                    cleanUrl,
                                    "Role: " + title + " at " + company + " (" + jobLoc + ")."
                            ));
                        }
                    }
                }
            }
            botLogService.info("SCRAPER", "Direct scraper: Found " + results.size() + " LinkedIn job listings.");
        } catch (Exception e) {
            botLogService.warn("SCRAPER", "Fast scraper notice: " + e.getMessage());
        }

        return results;
    }

    public record ScrapedJobResult(
            String title,
            String company,
            String location,
            String platform,
            String url,
            String description) {
    }
}
