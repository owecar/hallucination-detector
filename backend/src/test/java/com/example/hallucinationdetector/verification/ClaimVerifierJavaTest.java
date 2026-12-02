package com.example.hallucinationdetector.verification;

import com.example.hallucinationdetector.llm.LLMClient;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Checks the service the website actually calls, including its existing retrieval path. */
class ClaimVerifierJavaTest {
    @Test void javaModeUsesLiveRetrievalInterfaceButNeverAsksGeminiForJudgment() {
        var wikipedia = mock(WikipediaClient.class);
        var llm = mock(LLMClient.class);
        var verifier = new ClaimVerifier(wikipedia, llm);
        ReflectionTestUtils.setField(verifier, "engine", "java");
        String claim = "An IPv4 address contains 64 bits.";
        String url = "https://en.wikipedia.org/wiki/IPv4";
        when(wikipedia.search(claim)).thenReturn(List.of(new WikipediaClient.Passage(
                "IPv4", "IPv4 uses 32-bit addresses.", url, 1)));
        var results = verifier.verify("How many bits are in an IPv4 address?", List.of(claim));
        assertEquals("Contradicted", results.get(0).getLabel());
        assertEquals(url, results.get(0).getSource());
        assertTrue(results.get(0).getExplanation().contains("Java fact check"));
        verifyNoInteractions(llm);
    }

    @Test void unrecognizedClaimRemainsUnresolvedInJavaMode() {
        var wikipedia = mock(WikipediaClient.class);
        var llm = mock(LLMClient.class);
        var verifier = new ClaimVerifier(wikipedia, llm);
        ReflectionTestUtils.setField(verifier, "engine", "java");
        var passage = new WikipediaClient.Passage("IPv4", "IPv4 uses 32-bit addresses.", "https://en.wikipedia.org/wiki/IPv4", 1);
        assertEquals("Insufficient evidence", verifier.checkAgainstPassage(
                "IPv4 makes every computer secure.", passage).getLabel());
        verifyNoInteractions(llm);
    }

    @Test void defaultModeRetainsGeminiJudgmentForEasyComparison() {
        var llm = mock(LLMClient.class);
        when(llm.askLLM(anyString())).thenReturn("SUPPORTED | The evidence agrees.");
        var verifier = new ClaimVerifier(mock(WikipediaClient.class), llm);
        var passage = new WikipediaClient.Passage("IPv4", "IPv4 uses 32-bit addresses.", "https://en.wikipedia.org/wiki/IPv4", 1);
        assertEquals("Supported", verifier.checkAgainstPassage("An IPv4 address contains 32 bits.", passage).getLabel());
        verify(llm).askLLM(anyString());
    }
}
