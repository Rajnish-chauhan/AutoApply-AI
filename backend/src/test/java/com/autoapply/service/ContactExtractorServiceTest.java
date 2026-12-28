package com.autoapply.service;

import com.autoapply.domain.mysql.entity.RecruiterContact;
import com.autoapply.domain.mysql.repository.RecruiterContactRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ContactExtractorServiceTest {

    @Mock
    private RecruiterContactRepository contactRepository;

    @Mock
    private BotLogService botLogService;

    @InjectMocks
    private ContactExtractorService contactExtractorService;

    @Test
    void extractsEmailsPhonesAndHrNamesWhileFilteringDummyEmails() {
        String jd = """
                Hiring Manager: Priya Sharma
                Send resumes to careers@acme-tech.io or ignore test@example.com.
                WhatsApp: +91 9876543210 for urgent interviews.
                """;

        ContactExtractorService.ExtractedContacts res = contactExtractorService.extract(jd);

        assertEquals(1, res.emails().size());
        assertEquals("careers@acme-tech.io", res.emails().getFirst());
        assertTrue(res.phones().stream().anyMatch(p -> p.contains("9876543210")));
        assertTrue(res.hrNames().contains("Priya Sharma"));
    }

    @Test
    void buildsWhatsAppLinkAndDeduplicatesPersistence() {
        assertEquals("https://wa.me/919876543210", contactExtractorService.buildWhatsAppLink("9876543210"));
        assertEquals("https://wa.me/14155551234", contactExtractorService.buildWhatsAppLink("+1 (415) 555-1234"));

        when(contactRepository.existsByDedupHash(anyString())).thenReturn(false);
        when(contactRepository.save(any(RecruiterContact.class))).thenAnswer(inv -> inv.getArgument(0));

        Optional<RecruiterContact> saved = contactExtractorService.extractAndSave(
                "Acme Corp", "Java Developer", "LinkedIn", "https://linkedin.com/jobs/123",
                "Contact HR: Rahul Verma at rahul@acme.com");

        assertTrue(saved.isPresent());
        assertEquals("rahul@acme.com", saved.get().getEmail());
        verify(contactRepository, times(1)).save(any(RecruiterContact.class));
    }
}
