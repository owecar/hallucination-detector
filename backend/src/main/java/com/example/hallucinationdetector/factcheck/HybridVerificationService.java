package com.example.hallucinationdetector.factcheck;

import com.example.hallucinationdetector.factcheck.StructuredFactChecker.*;
import com.example.hallucinationdetector.llm.AnswerPrompt;
import com.example.hallucinationdetector.llm.LLMClient;
import com.example.hallucinationdetector.verification.VerifiedClaim;
import com.example.hallucinationdetector.verification.WikipediaClient;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Generates structured claims once and checks them against independent reference data.
 * References are a bundled, read-only file for local testing, not a PostgreSQL fact table.
 */
@Service
public class HybridVerificationService {
    public record Result(String answer, List<VerifiedClaim> claims) { }
    private record Entry(Reference fact, String summary) { }
    private final LLMClient llm;
    private final ObjectMapper mapper = new ObjectMapper();
    private final List<Entry> catalog;
    private final StructuredFactChecker checker;
    @Value("${app.verification.engine:${VERIFICATION_ENGINE:gemini}}")
    private String engine = "gemini";

    public HybridVerificationService(LLMClient llm, WikipediaClient wikipedia) {
        this.llm = llm;
        this.catalog = loadCatalog();
        this.checker = new StructuredFactChecker(catalog.stream().map(Entry::fact).toList(), wikipedia);
    }

    public boolean isEnabled() { return "hybrid".equalsIgnoreCase(engine); }

    /** Invalid provider output never silently becomes a prepared offline answer. */
    public Result answer(String question) {
        String response = llm.askLLM(AnswerPrompt.structured(question));
        if (response == null || response.isBlank() || response.startsWith("Error:"))
            throw new IllegalArgumentException("Gemini could not produce an answer. Please try again later or select offline mode.");
        List<Claim> claims = parseClaims(response);
        List<VerifiedClaim> verified = new ArrayList<>();
        for (Claim original : claims) {
            Claim claim = StructuredFactChecker.normalizeActionClaim(original);
            Outcome outcome = !StructuredFactChecker.supportsProperty(claim.property()) || fieldsAgreeWithText(claim) ? checker.check(claim)
                    : new Outcome("unsupported", "validation", "The wording or structured fields could not be validated. Wikipedia was not searched.", List.of());
            String label = switch (outcome.verdict()) {
                case "supported" -> "Supported";
                case "contradicted" -> "Contradicted";
                default -> "Insufficient evidence";
            };
            String source = outcome.sources().isEmpty() ? null : outcome.sources().get(0);
            String path = switch (outcome.path()) {
                case "local" -> "Local reference";
                case "wikipedia" -> "Wikipedia fallback";
                case "evidence-only" -> "Related evidence (unverified)";
                default -> "Unresolved claim";
            };
            String explanation = path + ": " + outcome.reason();
            if ("local".equals(outcome.path())) {
                String summaries = catalog.stream().filter(e -> outcome.sources().contains(e.fact().source())
                        && StructuredFactChecker.normalizeProperty(e.fact().property()).equals(StructuredFactChecker.normalizeProperty(claim.property()))
                        && StructuredFactChecker.normalizeSubject(e.fact().subject()).equals(StructuredFactChecker.normalizeSubject(claim.subject())))
                        .map(Entry::summary).distinct().reduce((a, b) -> a + " " + b).orElse("");
                explanation += " Reference summary: " + summaries;
            }
            verified.add(new VerifiedClaim(claim.text(), label, source, explanation, 0));
        }
        // Exactly the claim text checked above is displayed as the answer and saved to history.
        return new Result(String.join(" ", claims.stream().map(Claim::text).toList()), List.copyOf(verified));
    }

    private List<Claim> parseClaims(String response) {
        try {
            if (response.length() > 30_000) throw new IllegalArgumentException();
            String json = response.trim().replaceFirst("^```(?:json)?\\s*", "").replaceFirst("\\s*```$", "");
            JsonNode array = mapper.readTree(json);
            if (!array.isArray() || array.isEmpty() || array.size() > 5) throw new IllegalArgumentException();
            List<Claim> claims = new ArrayList<>();
            for (JsonNode node : array) {
                for (String field : List.of("text", "subject", "property", "value"))
                    if (!node.path(field).isTextual() || node.path(field).asText().isBlank()
                            || node.path(field).asText().length() > 1500) throw new IllegalArgumentException();
                if (!node.path("negated").isBoolean() || !node.path("qualifiers").isArray()) throw new IllegalArgumentException();
                List<String> qualifiers = new ArrayList<>();
                for (JsonNode qualifier : node.path("qualifiers")) {
                    if (!qualifier.isTextual()) throw new IllegalArgumentException();
                    qualifiers.add(qualifier.asText());
                }
                claims.add(new Claim(node.path("text").asText().trim(), node.path("subject").asText(),
                        node.path("property").asText(), node.path("value").asText(), node.path("negated").asBoolean(), qualifiers));
            }
            return claims;
        } catch (RuntimeException ex) {
            throw new IllegalArgumentException("Gemini returned an unusable answer format. Please try again; no result was saved.");
        }
    }

    /** Conservative lexical consistency checks, not a promise of semantic validation.
     * Unsupported compound assertions are never certified using just one structured field.
     */
    private boolean fieldsAgreeWithText(Claim claim) {
        var parser = new FactParser();
        String subject = StructuredFactChecker.normalizeSubject(claim.subject());
        String property = StructuredFactChecker.normalizeProperty(claim.property());
        String value = property.equals("is a") ? StructuredFactChecker.normalizeCategory(claim.value()) : StructuredFactChecker.normalize(claim.value());
        var parsed = property.equals("is a") ? parser.parseClassification(claim.text())
                : ActionFactParser.supports(property) ? new ActionFactParser().parseClaim(claim.text())
                : List.of("stands for", "radix", "digit count").contains(property) ? new EvidenceExtractor().parseAtomicClaim(claim.text()) : parser.parse(claim.text());
        if (ActionFactParser.supports(property) && parsed.isEmpty()) return false;
        if (List.of("stands for", "radix", "digit count").contains(property) && parsed.isEmpty()) return false;
        if (property.equals("is a") && parsed.isEmpty()) return false;
        if (parsed.isPresent()) {
            var fact = parsed.get();
            return StructuredFactChecker.normalizeSubject(fact.subject()).equals(subject)
                    && fact.property().equals(property) && fact.value().equals(value) && fact.negated() == claim.negated();
        }
        String text = parser.normalize(claim.text());
        String shortSubject = subject.replaceFirst(" address$", "");
        if (!Pattern.compile("\\b" + Pattern.quote(shortSubject) + "\\b").matcher(text).find()) return false;
        if (Pattern.compile("\\b(and|but|because|unless|although|if|with|usually|typically|generally|sometimes|often|necessarily|may|might|can)\\b|;").matcher(text).find()) return false;
        if (Pattern.compile("\\bnot (?:not|only|unlike)\\b").matcher(text).find()) return false;
        boolean negative = Pattern.compile("\\b(not|never|without|cannot)\\b").matcher(text).find();
        if (negative != claim.negated()) return false;
        return switch (property) {
            case "address length" -> value.matches("\\d+ bits") && Pattern.compile("\\b\\d+\\b").matcher(text).results().count() == 1
                    && Pattern.compile("\\b" + value.split(" ")[0] + " bits?\\b").matcher(text).find();
            case "creator" -> text.contains(value) && Pattern.compile("\\b(created|creator)\\b").matcher(text).find();
            case "first release year" -> text.contains(value) && text.contains("first") && text.contains("release");
            case "removal order" -> text.contains(value) && (value.equals("lifo") || value.equals("fifo"));
            case "object oriented language" -> text.contains("object oriented") && text.contains("language");
            case "requires sorted input" -> text.contains("sorted") && Pattern.compile("\\b(requires?|needs?|must)\\b").matcher(text).find();
            default -> false;
        };
    }

    private List<Entry> loadCatalog() {
        try (var input = getClass().getResourceAsStream("/cs-reference-facts.json")) {
            if (input == null) throw new IllegalStateException("Missing local CS reference file");
            List<Entry> entries = new ArrayList<>();
            for (JsonNode node : mapper.readTree(input)) {
                for (String field : List.of("subject", "property", "value", "source", "evidenceSummary"))
                    if (!node.path(field).isTextual() || node.path(field).asText().isBlank()) throw new IllegalStateException("Invalid reference entry");
                if (!node.path("exclusive").isBoolean() || !node.path("source").asText().startsWith("https://"))
                    throw new IllegalStateException("Invalid reference policy or source");
                entries.add(new Entry(new Reference(node.path("subject").asText(), node.path("property").asText(),
                        node.path("value").asText(), node.path("source").asText(), node.path("exclusive").asBoolean()),
                        node.path("evidenceSummary").asText()));
            }
            return List.copyOf(entries);
        } catch (Exception ex) {
            throw new IllegalStateException("Could not load the local CS reference file", ex);
        }
    }
}
