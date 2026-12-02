package com.example.hallucinationdetector;

import com.example.hallucinationdetector.claim.ClaimExtractor;
import com.example.hallucinationdetector.llm.ApiKeyService;
import com.example.hallucinationdetector.llm.LLMClient;
import com.example.hallucinationdetector.llm.AnswerPrompt;
import com.example.hallucinationdetector.verification.WikipediaClient;
import com.example.hallucinationdetector.verification.ClaimVerifier;
import com.example.hallucinationdetector.factcheck.HybridVerificationService;
import org.springframework.test.util.ReflectionTestUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import static org.junit.jupiter.api.Assertions.*;

/** Explicitly enabled live diagnostic: real generated answers and real retrieval.
 * Never runs in ordinary builds, never falls back to prepared demo answers, and
 * does not claim accuracy just because API calls succeed. No database is modified.
 */
@EnabledIfEnvironmentVariable(named = "RUN_LIVE_FACTCHECK_TESTS", matches = "true")
class LiveFactCheckingTest {
    @Test
    void generatedAnswerIsCheckedAgainstLiveWikipedia() throws Exception {
        assertNotNull(System.getenv("GEMINI_API_KEY"), "Set GEMINI_API_KEY before the live test");
        var llm = new LLMClient(new ApiKeyService());
        var modelField = LLMClient.class.getDeclaredField("model");
        modelField.setAccessible(true);
        modelField.set(llm, System.getenv().getOrDefault("GEMINI_MODEL", "gemini-3.1-flash-lite"));
        var wikipedia = new WikipediaClient();
        var verifier = new ClaimVerifier(wikipedia, llm);
        ReflectionTestUtils.setField(verifier, "engine", "java");
        String question = System.getenv().getOrDefault("LIVE_TEST_QUESTION", "How many bits are in an IPv4 address?");
        System.out.println("LIVE QUESTION: " + question);
        if ("hybrid".equals(System.getenv("LIVE_TEST_ENGINE"))) {
            var result = new HybridVerificationService(llm, wikipedia).answer(question);
            System.out.println("LIVE HYBRID ANSWER: " + result.answer());
            for (var claim : result.claims()) {
                System.out.println("CLAIM: " + claim.getText());
                System.out.println("VERDICT: " + claim.getLabel() + " | " + claim.getExplanation());
                System.out.println("SOURCE: " + claim.getSource());
            }
            assertFalse(result.claims().isEmpty());
            return;
        }
        String answer = llm.askLLM(AnswerPrompt.forQuestion(question));
        assertNotNull(answer);
        assertFalse(answer.startsWith("Error:"), () -> answer.replace(System.getenv("GEMINI_API_KEY"), "[redacted]"));
        System.out.println("LIVE ANSWER: " + answer);
        var claims = new ClaimExtractor().extractClaims(answer);
        assertFalse(claims.isEmpty(), "No claims were extracted");
        // Exercise the exact ClaimVerifier service called by the website, not a separate pipeline.
        var results = verifier.verify(question, claims);
        assertTrue(results.stream().anyMatch(result -> result.getSource() != null),
                "Live Wikipedia retrieval returned no usable passages");
        int resolved = 0;
        for (var result : results) {
            System.out.println("CLAIM: " + result.getText());
            System.out.println("SOURCE: " + result.getSource());
            System.out.println("JAVA VERDICT: " + result.getLabel() + " | " + result.getExplanation());
            if ("Supported".equals(result.getLabel()) || "Contradicted".equals(result.getLabel())) resolved++;
        }
        System.out.println("LIVE COVERAGE: " + resolved + "/" + claims.size()
                + " (coverage only; requires human review to establish correctness)");
    }
}
