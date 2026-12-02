package com.example.hallucinationdetector;

import com.example.hallucinationdetector.factcheck.StructuredFactChecker;
import com.example.hallucinationdetector.factcheck.StructuredFactChecker.Claim;
import com.example.hallucinationdetector.factcheck.HybridVerificationService;
import com.example.hallucinationdetector.llm.LLMClient;
import com.example.hallucinationdetector.verification.WikipediaClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Real Wikipedia, zero local references, no Gemini judgments. True/false controls
 * are evaluated separately from broad question coverage; reruns may fail on rate limits.
 */
@EnabledIfEnvironmentVariable(named = "RUN_LIVE_EVIDENCE_TESTS", matches = "true")
class LiveEvidenceExtractionTest {
    record Probe(String subject, String property, String value, String expected) { }

    @Test void displayedOperatingSystemClaimsUseLiveEvidenceThroughTheWebsiteService() {
        // Reuse the user's displayed answer, not a saved reference. Only generation is
        // simulated; production retrieval and comparison use current Wikipedia text.
        var llm = mock(LLMClient.class);
        when(llm.askLLM(anyString())).thenReturn("""
                [{"text":"An operating system is a system software.","subject":"operating system","property":"is a","value":"system software","negated":false,"qualifiers":[]},
                 {"text":"An operating system manages computer hardware and software resources.","subject":"operating system","property":"function","value":"manages computer hardware and software resources","negated":false,"qualifiers":[]}]
                """);
        var result = new HybridVerificationService(llm, new WikipediaClient()).answer("What is an Operating System?");
        assertEquals(2, result.claims().size());
        for (var claim : result.claims()) {
            System.out.println("DISPLAYED OS CLAIM: " + claim.getText() + " | " + claim.getLabel() + " | " + claim.getExplanation());
            assertEquals("Supported", claim.getLabel(), claim.getExplanation());
            assertTrue(claim.getExplanation().startsWith("Wikipedia fallback:"));
            assertEquals("https://en.wikipedia.org/wiki/Operating_system", claim.getSource());
        }
    }

    @Test void newFactTypesAreComparedAgainstRealRetrievedEvidence() throws Exception {
        var checker = new StructuredFactChecker(List.of(), new WikipediaClient());
        var probes = List.of(
                new Probe("CPU", "stands for", "Central Processing Unit", "supported"),
                new Probe("CPU", "stands for", "Central Printing Unit", "contradicted"),
                new Probe("RAM", "stands for", "Random Access Memory", "supported"),
                new Probe("RAM", "stands for", "Read Only Memory", "contradicted"),
                new Probe("SQL", "stands for", "Structured Query Language", "supported"),
                new Probe("SQL", "stands for", "Simple Query Language", "contradicted"),
                new Probe("algorithm", "is a", "finite sequence of instructions", "supported"),
                new Probe("binary number system", "is a", "positional numeral system", "supported"),
                new Probe("binary number system", "radix", "2", "supported"),
                new Probe("binary number system", "radix", "3", "contradicted"),
                new Probe("binary number system", "digit count", "2", "supported"),
                new Probe("binary number system", "digit count", "3", "contradicted"),
                new Probe("operating system", "is a", "system software", "supported"),
                new Probe("OS", "is a", "system software", "supported"),
                new Probe("operating system", "manages", "computer hardware and software resources", "supported"),
                new Probe("operating system", "manages", "network cables", "unsupported"));
        var report = new ArrayList<Map<String, Object>>();
        int resolved = 0, correct = 0, wrongDefinitive = 0;
        for (var probe : probes) {
            var outcome = checker.check(new Claim("Controlled claim", probe.subject(), probe.property(), probe.value(), false, List.of()));
            boolean agrees = probe.expected().equals(outcome.verdict());
            if (agrees) correct++;
            if (!outcome.verdict().equals("unsupported")) {
                resolved++;
                if (!agrees) wrongDefinitive++;
            }
            report.add(Map.of("probe", probe, "outcome", outcome));
            System.out.println("LIVE WIKIPEDIA ONLY: " + probe.subject() + " | " + probe.property() + " | " + probe.value()
                    + " | expected=" + probe.expected() + " | actual=" + outcome.verdict() + " | " + outcome.sources());
        }
        Files.writeString(Path.of("target", "live-evidence-extraction-report.json"), new ObjectMapper().writerWithDefaultPrettyPrinter()
                .writeValueAsString(Map.of("localFactCount", 0, "probes", report, "resolved", resolved, "correct", correct,
                        "wrongDefinitive", wrongDefinitive, "total", probes.size())));
        System.out.println("WIKIPEDIA-ONLY TOTAL: " + resolved + "/" + probes.size() + " resolved; " + correct + " correct; " + wrongDefinitive + " wrong definitive verdicts");
        assertEquals(0, wrongDefinitive, "A live definitive verdict contradicted the independent test expectation");
    }
}
