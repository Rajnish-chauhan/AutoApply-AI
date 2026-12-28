package com.autoapply.service;

import com.autoapply.ai.AiOutreachGeneratorService;
import com.autoapply.domain.mongo.document.ResumeDocument;
import com.autoapply.domain.mongo.repository.ResumeDocumentRepository;
import com.autoapply.domain.postgres.entity.CandidateProfile;
import org.openpdf.text.*;
import org.openpdf.text.pdf.PdfWriter;
import org.openpdf.text.pdf.draw.LineSeparator;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.awt.Color;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Generates AI-tailored professional PDF resumes using Spring AI + OpenPDF 4
 * and records snapshot metadata inside MongoDB ResumeDocument.
 */
@Service
public class TailoredResumePdfService {

    private static final DateTimeFormatter FILE_TS = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss");

    private final AiOutreachGeneratorService outreachGeneratorService;
    private final ConfigurationService configurationService;
    private final ResumeDocumentRepository resumeDocumentRepository;
    private final BotLogService botLogService;
    private final Path resumesOutputDir;

    public TailoredResumePdfService(
            AiOutreachGeneratorService outreachGeneratorService,
            ConfigurationService configurationService,
            ResumeDocumentRepository resumeDocumentRepository,
            BotLogService botLogService,
            @Value("${autoapply.storage.resumes-dir:./tailored_resumes}") String resumesDir) {
        this.outreachGeneratorService = outreachGeneratorService;
        this.configurationService = configurationService;
        this.resumeDocumentRepository = resumeDocumentRepository;
        this.botLogService = botLogService;
        this.resumesOutputDir = Paths.get(resumesDir).toAbsolutePath().normalize();
    }

    public GeneratedPdfResult generateTailoredResumePdf(String jobTitle, String companyName, String jobDescription) {
        String safeTitleArg = (jobTitle == null || jobTitle.isBlank()) ? "Software Engineer" : jobTitle.trim();
        String safeCompanyArg = (companyName == null || companyName.isBlank()) ? "Target Company" : companyName.trim();

        botLogService.info("PDF", "PDF RESUME GENERATOR: Tailoring resume for " + safeTitleArg + " at " + safeCompanyArg + "...");

        CandidateProfile cand = configurationService.getOrCreateProfile();
        AiOutreachGeneratorService.TailoredResumeContent content =
                outreachGeneratorService.generateTailoredResumeContent(safeTitleArg, safeCompanyArg, jobDescription);

        try {
            Files.createDirectories(resumesOutputDir);
            String cleanCompany = safeCompanyArg.replaceAll("[^a-zA-Z0-9_ ]", "").trim().replace(" ", "_");
            if (cleanCompany.isBlank()) {
                cleanCompany = "Company";
            }
            String cleanTitle = safeTitleArg.replaceAll("[^a-zA-Z0-9_ ]", "").trim().replace(" ", "_");
            if (cleanTitle.isBlank()) {
                cleanTitle = "Role";
            }
            String fileName = "Resume_" + cleanCompany + "_" + cleanTitle + "_" + LocalDateTime.now().format(FILE_TS) + ".pdf";
            Path pdfPath = resumesOutputDir.resolve(fileName);

            Document document = new Document(PageSize.LETTER, 36, 36, 36, 36);
            try (FileOutputStream fos = new FileOutputStream(pdfPath.toFile())) {
                PdfWriter.getInstance(document, fos);
                document.open();

                Font nameFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 20, new Color(15, 23, 42));
                Font contactFont = FontFactory.getFont(FontFactory.HELVETICA, 9, new Color(71, 85, 105));
                Font headingFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 12, new Color(37, 99, 235));
                Font bodyFont = FontFactory.getFont(FontFactory.HELVETICA, 10, new Color(30, 41, 59));
                Font bulletFont = FontFactory.getFont(FontFactory.HELVETICA, 10, new Color(51, 65, 85));

                String headerName = (cand.getFullName() != null && !cand.getFullName().isBlank())
                        ? cand.getFullName().trim()
                        : "Candidate Resume";
                Paragraph namePara = new Paragraph(headerName, nameFont);
                namePara.setSpacingAfter(4f);
                document.add(namePara);

                java.util.List<String> contactParts = new java.util.ArrayList<>();
                if (cand.getEmail() != null && !cand.getEmail().isBlank()) {
                    contactParts.add("Email: " + cand.getEmail().trim());
                }
                if (cand.getPhone() != null && !cand.getPhone().isBlank()) {
                    String cc = cand.getCountryCode() != null ? cand.getCountryCode().trim() : "";
                    contactParts.add("Phone: " + (cc.isBlank() ? "" : cc + " ") + cand.getPhone().trim());
                }
                if (cand.getLinkedinUrl() != null && !cand.getLinkedinUrl().isBlank()) {
                    contactParts.add("LinkedIn: " + cand.getLinkedinUrl().trim());
                }
                if (cand.getGithubUrl() != null && !cand.getGithubUrl().isBlank()) {
                    contactParts.add("GitHub: " + cand.getGithubUrl().trim());
                }
                if (!contactParts.isEmpty()) {
                    Paragraph contactPara = new Paragraph(String.join("  |  ", contactParts), contactFont);
                    contactPara.setSpacingAfter(8f);
                    document.add(contactPara);
                }

                LineSeparator divider = new LineSeparator(1.5f, 100f, new Color(37, 99, 235), Element.ALIGN_CENTER, -2);
                document.add(new Chunk(divider));
                document.add(Chunk.NEWLINE);

                Paragraph summaryHeading = new Paragraph("PROFESSIONAL SUMMARY", headingFont);
                summaryHeading.setSpacingBefore(10f);
                summaryHeading.setSpacingAfter(4f);
                document.add(summaryHeading);

                Paragraph summaryPara = new Paragraph(content.summary(), bodyFont);
                summaryPara.setLeading(14f);
                summaryPara.setSpacingAfter(8f);
                document.add(summaryPara);

                Paragraph skillsHeading = new Paragraph("TECHNICAL SKILLS", headingFont);
                skillsHeading.setSpacingBefore(8f);
                skillsHeading.setSpacingAfter(4f);
                document.add(skillsHeading);

                Paragraph skillsPara = new Paragraph(String.join(", ", content.tailoredSkills()), bodyFont);
                skillsPara.setLeading(14f);
                skillsPara.setSpacingAfter(8f);
                document.add(skillsPara);

                Paragraph highlightsHeading = new Paragraph("KEY HIGHLIGHTS (" + safeTitleArg.toUpperCase() + ")", headingFont);
                highlightsHeading.setSpacingBefore(8f);
                highlightsHeading.setSpacingAfter(4f);
                document.add(highlightsHeading);

                for (String bullet : content.bulletPoints()) {
                    Paragraph bp = new Paragraph("\u2022  " + bullet, bulletFont);
                    bp.setIndentationLeft(12f);
                    bp.setFirstLineIndent(-8f);
                    bp.setLeading(14f);
                    bp.setSpacingAfter(4f);
                    document.add(bp);
                }

                document.close();
            }

            persistTailoredSnapshot(cand.getId(), safeTitleArg, safeCompanyArg, content, pdfPath.toString());
            botLogService.info("PDF", "Tailored resume generated: " + pdfPath);
            return new GeneratedPdfResult(fileName, pdfPath.toString(), content);
        } catch (Exception e) {
            botLogService.error("PDF", "Failed to build tailored resume PDF: " + e.getMessage());
            throw new IllegalStateException("Could not generate tailored resume PDF: " + e.getMessage(), e);
        }
    }

    public Path resolveResumeFile(String fileName) {
        Path resolved = resumesOutputDir.resolve(fileName).normalize();
        if (!resolved.startsWith(resumesOutputDir)) {
            throw new IllegalArgumentException("Invalid resume file path");
        }
        return resolved;
    }

    private void persistTailoredSnapshot(
            Long candidateId,
            String jobTitle,
            String companyName,
            AiOutreachGeneratorService.TailoredResumeContent content,
            String pdfPath) {
        try {
            ResumeDocument doc = resumeDocumentRepository
                    .findTopByCandidateIdOrderByParsedAtDesc(candidateId)
                    .orElseGet(() -> {
                        ResumeDocument r = new ResumeDocument();
                        r.setCandidateId(candidateId);
                        return r;
                    });
            ResumeDocument.TailoredResumeSnapshot snap = new ResumeDocument.TailoredResumeSnapshot();
            snap.setJobTitle(jobTitle);
            snap.setCompanyName(companyName);
            snap.setSummary(content.summary());
            snap.setTailoredSkills(content.tailoredSkills());
            snap.setBulletPoints(content.bulletPoints());
            snap.setPdfFilePath(pdfPath);
            snap.setCreatedAt(Instant.now());
            doc.getTailoredSnapshots().add(snap);
            resumeDocumentRepository.save(doc);
        } catch (Exception ignored) {
        }
    }

    public record GeneratedPdfResult(
            String fileName,
            String filePath,
            AiOutreachGeneratorService.TailoredResumeContent content) {
    }
}
