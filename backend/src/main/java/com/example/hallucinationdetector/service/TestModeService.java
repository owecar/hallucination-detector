package com.example.hallucinationdetector.service;

import com.example.hallucinationdetector.factcheck.FactChecker;
import com.example.hallucinationdetector.factcheck.VerificationResult;
import com.example.hallucinationdetector.verification.VerifiedClaim;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class TestModeService {

    private volatile boolean enabled;

    private final FactChecker factChecker = new FactChecker();

    private record DemoCase(String answer, List<String> evidence) {
    }

    private static final Map<String, DemoCase> DEMO_CASES = Map.of(

        "what is java",
        new DemoCase(
            "Java is an object-oriented programming language. "
            + "Java was first released in 2010. "
            + "Java runs on every computer in the world.",

            List.of(
                "Java is an object-oriented programming language.",
                "Java was first released in 1995."
            )
        ),

        "what is an ipv4 address",
        new DemoCase(
            "An IPv4 address contains 32 bits. "
            + "An IPv4 address contains 64 bits. "
            + "IPv4 guarantees perfect security for every network.",

            List.of(
                "An IPv4 address contains 32 bits."
            )
        ),
        "how does a stack work",
        new DemoCase(
            "A stack follows LIFO. A stack removes the oldest item. A stack stores unlimited items.",
            List.of("A stack removes the most recently added item.")
        ),
        "how does a queue work",
        new DemoCase(
            "A queue follows FIFO. A queue removes the newest item. A queue always uses less memory than a stack.",
            List.of("A queue removes the least recently added item.")
        ),
        "what does binary search require",
        new DemoCase(
            "Binary search requires a sorted list. Binary search does not require sorted input. "
            + "Binary search is always faster than every other algorithm.",
            List.of("Binary search requires a sorted array.")
        )
    );

    public TestModeService(
            @Value("${app.test-mode:false}") boolean enabled) {

        this.enabled = enabled;
    }

    public boolean isEnabled() {

        return enabled;
    }

    public void setEnabled(boolean enabled) {

        this.enabled = enabled;
    }

    public List<String> getExampleQuestions() {

        return List.of(
            "What is Java?",
            "What is an IPv4 address?",
            "How does a stack work?",
            "How does a queue work?",
            "What does binary search require?"
        );
    }

    public String generateAnswer(String question) {

        DemoCase demo = DEMO_CASES.get(
                normalizeQuestion(question));

        if (demo == null) {
            return null;
        }

        return demo.answer();
    }

    public List<VerifiedClaim> verifyClaims(
            String question, List<String> claims) {

        List<VerifiedClaim> results = new ArrayList<>();

        DemoCase demo = DEMO_CASES.get(
                normalizeQuestion(question));

        if (demo == null || claims == null) {
            return results;
        }

        for (String claim : claims) {

            VerificationResult result =
                    factChecker.verifyClaim(
                            claim, demo.evidence());

            String verdict = switch (result.label()) {

                case FactChecker.SUPPORTED -> "Supported";

                case FactChecker.CONTRADICTED -> "Contradicted";

                default -> "Insufficient evidence";
            };

            String explanation =
                    "Offline test mode: compared the subject, property, value, and negation. "
                    + result.explanation + " "
                    + "Matching evidence: " + result.bestSource;

            results.add(new VerifiedClaim(
                    claim,
                    verdict,
                    null,
                    explanation,
                    result.score
            ));
        }

        return results;
    }

    private String normalizeQuestion(String question) {

        if (question == null) {
            return "";
        }

        return question.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9\\s]", "")
                .replaceAll("\\s+", " ")
                .trim();
    }
}
