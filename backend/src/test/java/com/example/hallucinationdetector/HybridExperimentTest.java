package com.example.hallucinationdetector;

import com.example.hallucinationdetector.factcheck.StructuredFactChecker;
import com.example.hallucinationdetector.factcheck.StructuredFactChecker.*;
import com.example.hallucinationdetector.llm.ApiKeyService;
import com.example.hallucinationdetector.llm.LLMClient;
import com.example.hallucinationdetector.verification.WikipediaClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;

/** Small live feasibility study, not a success/accuracy benchmark or production implementation.
 * Local references are deliberately disjoint from the held-out Wikipedia probe topics.
 */
@EnabledIfEnvironmentVariable(named = "RUN_HYBRID_EXPERIMENT", matches = "true")
class HybridExperimentTest {
    private static final List<Reference> LOCAL = List.of(
            new Reference("IPv4 address", "address length", "32 bits", "https://www.rfc-editor.org/rfc/rfc791", true),
            new Reference("stack", "removal order", "LIFO", "https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/util/Deque.html", true),
            new Reference("Python", "creator", "Guido van Rossum", "https://docs.python.org/3/faq/general.html#why-was-python-created-in-the-first-place", false));

    private record Probe(String name, Claim claim, String expected) { }
    private Claim claim(String text, String subject, String property, String value, boolean negated) {
        return new Claim(text, subject, property, value, negated, List.of());
    }

    @Test void localFactsAndHeldOutWikipediaEvidenceAreEvaluatedSeparately() throws Exception {
        assertNotNull(System.getenv("GEMINI_API_KEY"), "No Gemini key configured");
        var llm = new LLMClient(new ApiKeyService());
        ReflectionTestUtils.setField(llm, "model", System.getenv().getOrDefault("GEMINI_MODEL", "gemini-3.1-flash-lite"));
        var hybrid = new StructuredFactChecker(LOCAL, new WikipediaClient());
        var mapper = new ObjectMapper();
        List<Map<String, Object>> generated = new ArrayList<>();
        List<Map<String, Object>> controls = new ArrayList<>();
        List<Map<String, Object>> replayed = new ArrayList<>();
        int replayResolved = 0;
        String baselinePath = System.getenv("HYBRID_BASELINE_REPORT");
        if (baselinePath != null) {
            var baseline = mapper.readTree(Files.readString(Path.of(baselinePath)));
            for (var question : baseline.path("generatedAnswers")) {
                for (var item : question.path("claims")) {
                    var node = item.path("claim");
                    List<String> qualifiers = new ArrayList<>();
                    node.path("qualifiers").forEach(q -> qualifiers.add(q.asText()));
                    Claim claim = new Claim(node.path("text").asText(), node.path("subject").asText(),
                            node.path("property").asText(), node.path("value").asText(), node.path("negated").asBoolean(), qualifiers);
                    var outcome = hybrid.check(claim);
                    if (!outcome.verdict().equals("unsupported")) replayResolved++;
                    replayed.add(Map.of("claim", claim, "before", item.path("outcome").path("verdict").asText(), "after", outcome));
                }
            }
            System.out.println("SAME-CLAIM REPLAY: " + replayResolved + "/" + replayed.size() + " resolved");
        }
        int resolved = 0, count = 0, invalidResponses = 0;
        List<String> questions = new ArrayList<>(List.of("Who created Python?", "How many bits are in an IPv4 address?",
                "Which item does a queue remove first?", "How many bits are in an IPv6 address?",
                "Why does binary search require a sorted list?", "What is the difference between a compiler and an interpreter?"));
        questions.addAll(List.of("Is Java an object-oriented programming language?",
                "Does a queue remove the most recently added item first?"));
        for (String question : questions) {
            String response = llm.askLLM("""
                    Answer the introductory CS question using one to three independently checkable claims.
                    Return ONLY a JSON array. Each item must have:
                    text (the complete standalone claim), subject, property, value (string), negated (boolean), qualifiers (array of strings).
                    Organize your claims; do NOT verify them or provide verdicts. Preserve all conditions and uncertainty.
                    For conditional/qualified claims put the condition in qualifiers. Do not force a broad comparison into an absolute fact.
                    Use these property names when applicable: address length (value includes bits), removal order (LIFO or FIFO),
                    first release year (four digits), creator (person), requires sorted input (value true, negated if not required),
                    object oriented language (value true). Other properties are allowed but may not be verifiable.
                    Subject should be the technology or data structure, e.g. IPv4 address, Python, stack, queue, binary search.
                    Repeat the subject in the text. No prose outside the JSON array.
                    Question: %s
                    """.formatted(question));
            Map<String, Object> questionReport = new LinkedHashMap<>();
            questionReport.put("question", question);
            List<Map<String, Object>> items = new ArrayList<>();
            try {
                String json = response.trim().replaceFirst("^```(?:json)?\\s*", "").replaceFirst("\\s*```$", "");
                JsonNode root = mapper.readTree(json);
                if (!root.isArray() || root.isEmpty() || root.size() > 5) throw new IllegalArgumentException("Expected a short claim array");
                for (JsonNode node : root) {
                    for (String field : List.of("text", "subject", "property", "value"))
                        if (!node.path(field).isTextual() || node.path(field).asText().isBlank()) throw new IllegalArgumentException("Missing text field");
                    if (!node.path("negated").isBoolean() || !node.path("qualifiers").isArray()) throw new IllegalArgumentException("Missing polarity/conditions");
                    List<String> qualifiers = new ArrayList<>();
                    for (var qualifier : node.path("qualifiers")) {
                        if (!qualifier.isTextual()) throw new IllegalArgumentException("Invalid qualifier");
                        qualifiers.add(qualifier.asText());
                    }
                    Claim claim = new Claim(node.path("text").asText(), node.path("subject").asText(),
                            node.path("property").asText(), node.path("value").asText(), node.path("negated").asBoolean(), qualifiers);
                    Outcome outcome = hybrid.check(claim);
                    count++;
                    if (!outcome.verdict().equals("unsupported")) resolved++;
                    items.add(Map.of("claim", claim, "outcome", outcome));
                    System.out.println(question + " | " + claim.text() + " | " + outcome.path() + " | " + outcome.verdict() + " | " + outcome.reason());
                }
            } catch (Exception ex) {
                invalidResponses++;
                // Do not print provider response bodies or keys on errors.
                questionReport.put("error", "Response could not be processed: " + ex.getClass().getSimpleName());
                questionReport.put("errorKind", response != null && response.startsWith("Error:")
                        ? "provider-call-failed" : "structured-response-invalid");
                System.out.println(question + " | RESPONSE ERROR: " + ex.getClass().getSimpleName());
            }
            questionReport.put("claims", items);
            generated.add(questionReport);
        }
        // Grader labels appear only here; they are never passed to the verifier.
        List<Probe> probes = List.of(
                new Probe("local true", claim("An IPv4 address has 32 bits.", "IPv4 address", "address length", "32 bits", false), "supported"),
                new Probe("local false", claim("An IPv4 address has 64 bits.", "IPv4 address", "address length", "64 bits", false), "contradicted"),
                new Probe("local negation", claim("A stack does not use LIFO.", "stack", "removal order", "LIFO", true), "contradicted"),
                new Probe("held-out queue true", claim("A queue follows FIFO.", "queue", "removal order", "FIFO", false), "supported"),
                new Probe("held-out queue false", claim("A queue follows LIFO.", "queue", "removal order", "LIFO", false), "contradicted"),
                new Probe("held-out IPv6 true", claim("An IPv6 address has 128 bits.", "IPv6 address", "address length", "128 bits", false), "supported"),
                new Probe("held-out IPv6 false", claim("An IPv6 address has 64 bits.", "IPv6 address", "address length", "64 bits", false), "contradicted"),
                new Probe("held-out binary true", claim("Binary search requires sorted input.", "binary search", "requires sorted input", "true", false), "supported"),
                new Probe("held-out binary false", claim("Binary search does not require sorted input.", "binary search", "requires sorted input", "true", true), "contradicted"),
                new Probe("unsupported speed comparison", new Claim("Compiled programs are typically faster.", "compiled program", "execution speed", "faster", false, List.of("typically")), "unsupported"));
        int controlResolved = 0, controlCorrect = 0, wrongDefinitive = 0;
        for (Probe probe : probes) {
            Outcome outcome = hybrid.check(probe.claim());
            boolean correct = outcome.verdict().equals(probe.expected());
            if (correct) controlCorrect++;
            if (!outcome.verdict().equals("unsupported")) {
                controlResolved++;
                if (!correct) wrongDefinitive++;
            }
            controls.add(Map.of("name", probe.name(), "claim", probe.claim(), "expected", probe.expected(), "outcome", outcome));
            System.out.println("CONTROL " + probe.name() + " | expected=" + probe.expected() + " actual=" + outcome.verdict());
        }
        Map<String, Object> report = Map.of("localReferences", LOCAL, "generatedAnswers", generated, "controls", controls,
                "baselineReplay", replayed, "baselineReplayResolved", replayResolved,
                "metrics", Map.of("generatedClaims", count, "generatedResolved", resolved, "invalidResponses", invalidResponses,
                        "controlCases", probes.size(), "controlResolved", controlResolved, "controlCorrectIncludingUnresolved", controlCorrect,
                        "wrongDefinitiveControls", wrongDefinitive),
                "limitations", List.of("Small selected sample, not an estimate of general CS accuracy", "Generated claim text and fields require human consistency review",
                        "Reference store is an in-memory stand-in, no production database changes", "Expected control labels never used by verification", "Qualified and unsupported properties remain unresolved"));
        Path reportPath = Path.of("target", "hybrid-experiment-report.json");
        Files.writeString(reportPath, mapper.writerWithDefaultPrettyPrinter().writeValueAsString(report));
        System.out.println("EXPERIMENT METRICS: " + report.get("metrics"));
        System.out.println("REPORT: " + reportPath.toAbsolutePath());
    }
}

