package com.example.hallucinationdetector;

import com.example.hallucinationdetector.factcheck.HybridVerificationService;
import com.example.hallucinationdetector.llm.LLMClient;
import com.example.hallucinationdetector.verification.WikipediaClient;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class HybridVerificationServiceTest {
    static String response(String text, String subject, String property, String value, boolean negated) {
        return new ObjectMapper().writeValueAsString(List.of(Map.of("text", text, "subject", subject,
                "property", property, "value", value, "negated", negated, "qualifiers", List.of())));
    }

    @Test void sourcedLocalFactsAreComparedAndExactlyTheCheckedTextIsDisplayed() {
        var llm = mock(LLMClient.class);
        var wiki = mock(WikipediaClient.class);
        when(llm.askLLM(anyString())).thenReturn(response("Python was created by Guido van Rossum.", "Python", "creator", "Guido van Rossum", false));
        var result = new HybridVerificationService(llm, wiki).answer("Who created Python?");
        assertEquals("Supported", result.claims().get(0).getLabel());
        assertEquals(result.answer(), result.claims().get(0).getText());
        assertTrue(result.claims().get(0).getExplanation().contains("Local reference"));
        assertTrue(result.claims().get(0).getSource().startsWith("https://docs.python.org/"));
        verify(llm, times(1)).askLLM(anyString());
        verifyNoInteractions(wiki);
    }

    @Test void incorrectValuesAreNotReplacedWithCorrectAnswers() {
        var llm = mock(LLMClient.class);
        when(llm.askLLM(anyString())).thenReturn(response("An IPv4 address contains 64 bits.", "IPv4 address", "address length", "64 bits", false));
        var result = new HybridVerificationService(llm, mock(WikipediaClient.class)).answer("How large is an IPv4 address?");
        assertEquals("Contradicted", result.claims().get(0).getLabel());
        assertTrue(result.answer().contains("64 bits"));
    }

    @Test void articlesAndLanguageAliasesDoNotChangeTheSubject() {
        var llm = mock(LLMClient.class);
        var wiki = mock(WikipediaClient.class);
        when(llm.askLLM(anyString())).thenReturn(response("Guido van Rossum created the Python programming language.",
                "Python", "creator", "Guido van Rossum", false));
        assertEquals("Supported", new HybridVerificationService(llm, wiki).answer("Who created Python?").claims().get(0).getLabel());
        verifyNoInteractions(wiki);
    }

    @Test void fieldsCannotSilentlyCertifyDifferentDisplayedFacts() {
        var llm = mock(LLMClient.class);
        var wiki = mock(WikipediaClient.class);
        when(llm.askLLM(anyString())).thenReturn(response("An IPv4 address contains 64 bits.", "IPv4 address", "address length", "32 bits", false));
        assertEquals("Insufficient evidence", new HybridVerificationService(llm, wiki).answer("Address size?").claims().get(0).getLabel());
        verifyNoInteractions(wiki);
    }

    @Test void unknownConceptualClaimsRemainVisibleAndUnresolved() {
        var llm = mock(LLMClient.class);
        var wiki = mock(WikipediaClient.class);
        String text = "A compiler translates a whole program before execution.";
        when(llm.askLLM(anyString())).thenReturn(response(text, "compiler", "translation process", "before execution", false));
        var result = new HybridVerificationService(llm, wiki).answer("What does a compiler do?");
        assertEquals(text, result.answer());
        assertEquals("Insufficient evidence", result.claims().get(0).getLabel());
        assertTrue(result.claims().get(0).getExplanation().contains("not supported"));
        verify(wiki).search("compiler");
    }

    @Test void uncataloguedFactsReachWikipediaAndKeepTheMatchedSource() {
        var llm = mock(LLMClient.class);
        var wiki = mock(WikipediaClient.class);
        when(llm.askLLM(anyString())).thenReturn(response("Alice Smith created ExampleLang.", "ExampleLang", "creator", "Alice Smith", false));
        when(wiki.search("examplelang")).thenReturn(List.of(new WikipediaClient.Passage("ExampleLang",
                "ExampleLang was created by Alice Smith.", "https://en.wikipedia.org/wiki/ExampleLang", 1)));
        var result = new HybridVerificationService(llm, wiki).answer("Who created ExampleLang?");
        assertEquals("Supported", result.claims().get(0).getLabel());
        assertTrue(result.claims().get(0).getExplanation().contains("Wikipedia fallback"));
        assertEquals("https://en.wikipedia.org/wiki/ExampleLang", result.claims().get(0).getSource());
    }

    @Test void providerErrorsAndInvalidSchemasHaveControlledFailures() {
        var llm = mock(LLMClient.class);
        var service = new HybridVerificationService(llm, mock(WikipediaClient.class));
        for (String invalid : List.of("Error: upstream unavailable", "not JSON", "[]", "[{\"text\":\"Missing fields\"}]")) {
            when(llm.askLLM(anyString())).thenReturn(invalid);
            assertThrows(IllegalArgumentException.class, () -> service.answer("A question"));
        }
    }
}
