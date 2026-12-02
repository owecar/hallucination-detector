package com.example.hallucinationdetector.factcheck;

import com.example.hallucinationdetector.factcheck.FactParser.Fact;
import com.example.hallucinationdetector.verification.WikipediaClient;
import java.util.List;
import java.util.Locale;

/** Compares structured CS claims with caller-supplied reference facts, then live evidence.
 * No AI calls or reference mutations occur here. Callers must validate that structured fields
 * faithfully represent displayed claim text; this class is not a natural-language interpreter.
 */
public final class StructuredFactChecker {
    public record Claim(String text, String subject, String property, String value, boolean negated, List<String> qualifiers) {
        public Claim { if (qualifiers != null) qualifiers = List.copyOf(qualifiers); }
    }
    public record Reference(String subject, String property, String value, String source, boolean exclusive) { }
    public record Outcome(String verdict, String path, String reason, List<String> sources) { }
    private final List<Reference> references;
    private final WikipediaClient wikipedia;
    private final FactChecker checker = new FactChecker();

    public StructuredFactChecker(List<Reference> references, WikipediaClient wikipedia) {
        this.references = List.copyOf(references);
        this.wikipedia = wikipedia;
    }

    public Outcome check(Claim claim) {
        if (claim == null || claim.text() == null || claim.text().isBlank() || claim.qualifiers() == null)
            return unresolved("validation", "Missing claim text or qualifier metadata");
        claim = normalizeActionClaim(claim);
        String subject = normalizeSubject(claim.subject());
        String property = normalizeProperty(claim.property());
        String value = property.equals("is a") ? normalizeCategory(claim.value()) : normalize(claim.value());
        if (subject.isBlank()) return unresolved("validation", "Missing subject. Wikipedia was not searched.");
        if (!supportsProperty(property)) return findEvidence(subject,
                "This relationship ('" + property + "') is not supported by the comparator.");
        if (!qualifiersSupported(property, claim.qualifiers()))
            return findEvidence(subject, "The condition in this claim is not supported by the comparator.");
        if (!validValue(property, value)) return unresolved("validation", "Invalid value format for '" + property + "'. Wikipedia was not searched.");
        var matching = references.stream().filter(r -> normalizeSubject(r.subject()).equals(subject)
                && normalizeProperty(r.property()).equals(property) && validValue(property, referenceValue(r))
                && r.source() != null && r.source().matches("https?://.+")).toList();
        var exclusive = matching.stream().filter(Reference::exclusive).toList();
        if (exclusive.stream().anyMatch(r -> matching.stream().anyMatch(other ->
                !referenceValue(r).equals(referenceValue(other))))) {
            return new Outcome("unsupported", "local", "Local reference facts conflict; no definitive verdict.",
                    matching.stream().map(Reference::source).distinct().toList());
        }
        var same = matching.stream().filter(r -> referenceValue(r).equals(value)).toList();
        if (!same.isEmpty() || !exclusive.isEmpty()) {
            boolean agrees = (!same.isEmpty()) != claim.negated();
            var used = same.isEmpty() ? exclusive : same;
            return new Outcome(agrees ? "supported" : "contradicted", "local",
                    "For " + subject + ", " + property + ": claim = " + (claim.negated() ? "not " : "") + value
                    + "; reference = " + used.get(0).value() + ".",
                    used.stream().map(Reference::source).distinct().toList());
        }
        // Search by topic once, rather than a different full sentence for every claim.
        var passages = wikipedia.search(subject);
        if (passages.isEmpty()) return unresolved("wikipedia", "No live passages returned; retrieval failure and missing evidence are not false claims");
        var result = checker.verifyFact(new Fact(subject, property, value, claim.negated()), claim.text(),
                passages.stream().map(WikipediaClient.Passage::getText).toList());
        var sourceUrls = passages.stream().filter(p -> p.getText().contains(result.bestSource))
                .map(WikipediaClient.Passage::getUrl).distinct().toList();
        if (sourceUrls.isEmpty() && !FactChecker.NO_SOURCE.equals(result.bestSource))
            sourceUrls = passages.stream().map(WikipediaClient.Passage::getUrl).distinct().toList();
        if (sourceUrls.isEmpty()) return new Outcome("unsupported", "evidence-only",
                "Wikipedia was searched, but the retrieved text did not establish a comparable fact. Linked pages are context only.",
                passages.stream().map(WikipediaClient.Passage::getUrl).distinct().limit(3).toList());
        return new Outcome(result.label(), "wikipedia", result.explanation, sourceUrls);
    }

    /** Retrieval may provide context even when no safe verdict rule exists. */
    private Outcome findEvidence(String subject, String reason) {
        var passages = wikipedia.search(subject);
        return new Outcome("unsupported", "evidence-only", reason + (passages.isEmpty()
                ? " Wikipedia was searched but returned no usable passages."
                : " Wikipedia was searched; linked pages are context, not verified support."),
                passages.stream().map(WikipediaClient.Passage::getUrl).distinct().limit(3).toList());
    }

    private String referenceValue(Reference reference) {
        return normalizeProperty(reference.property()).equals("is a") ? normalizeCategory(reference.value()) : normalize(reference.value());
    }

    public static boolean supportsProperty(String property) {
        return List.of("is a", "address length", "removal order", "first release year", "requires sorted input",
                "object oriented language", "creator", "stands for", "radix", "digit count").contains(normalizeProperty(property))
                || ActionFactParser.supports(normalizeProperty(property));
    }

    /** Turn explicit action metadata into a typed relation without inventing a meaning
     * for generic function descriptions. The caller still validates the displayed text.
     */
    static Claim normalizeActionClaim(Claim claim) {
        if (!List.of("function", "purpose", "primary function").contains(normalize(claim.property()))) return claim;
        var predicate = new ActionFactParser().parsePredicate(claim.value());
        return predicate.map(f -> new Claim(claim.text(), claim.subject(), f.property(), f.value(), claim.negated(), claim.qualifiers())).orElse(claim);
    }

    static String normalizeProperty(String value) {
        String property = normalize(value);
        return switch (property) {
            case "type", "category", "classification", "is an", "operator type" -> "is a";
            case "acronym expansion", "full form", "abbreviation expansion" -> "stands for";
            case "base", "number base" -> "radix";
            case "number of digits", "number of symbols" -> "digit count";
            default -> ActionFactParser.canonicalVerb(property);
        };
    }

    static String normalizeCategory(String value) {
        String category = normalize(value).replaceFirst("^(?:the|an?) ", "");
        return switch (category) {
            case "boolean logic operator", "boolean operators" -> "boolean operator";
            case "basic boolean logic operator", "basic boolean operators" -> "basic boolean operator";
            case "logical operators" -> "logical operator";
            case "programming languages" -> "programming language";
            case "transport layer protocol" -> "transport protocol";
            case "application level protocol" -> "application layer protocol";
            case "positional notation" -> "positional numeral system";
            default -> category;
        };
    }

    private Outcome unresolved(String path, String reason) {
        return new Outcome("unsupported", path, reason, List.of());
    }

    private boolean qualifiersSupported(String property, List<String> qualifiers) {
        // A requirement already describes correct operation. Do not generalize this
        // exception to performance claims, probabilities, sizes, or other conditions.
        return qualifiers.stream().allMatch(q -> property.equals("requires sorted input") &&
                List.of("to function correctly", "to work correctly", "for correct operation").contains(normalize(q)));
    }

    static String normalize(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT).replace('_', ' ').replace('-', ' ')
                .replaceAll("\\s+", " ").trim();
    }

    public static String normalizeSubject(String value) {
        String subject = normalize(value).replaceFirst("^(?:the|an?) ", "");
        return switch (subject) {
            case "ipv4", "ipv4 addresses" -> "ipv4 address";
            case "ipv6", "ipv6 addresses" -> "ipv6 address";
            case "python programming language", "python language" -> "python";
            case "java programming language", "java language" -> "java";
            case "and operator", "logical and", "logical and operator", "boolean and operator" -> "and";
            case "or operator", "logical or", "logical or operator", "boolean or operator" -> "or";
            case "not operator", "logical not", "logical not operator", "boolean not operator" -> "not";
            case "transmission control protocol" -> "tcp";
            case "user datagram protocol" -> "udp";
            case "hypertext transfer protocol" -> "http";
            case "binary number system", "binary numeral system", "binary system" -> "base 2 numeral system";
            case "decimal number system", "decimal numeral system", "decimal system" -> "base 10 numeral system";
            case "octal number system", "octal numeral system", "octal system" -> "base 8 numeral system";
            case "hexadecimal number system", "hexadecimal numeral system", "hexadecimal system" -> "base 16 numeral system";
            case "central processing unit" -> "cpu";
            case "random access memory" -> "ram";
            case "structured query language" -> "sql";
            default -> subject;
        };
    }

    private boolean validValue(String property, String value) {
        return switch (property) {
            case "is a" -> value.matches("[a-z][a-z0-9 ]{1,100}");
            case "stands for" -> value.matches("[a-z][a-z0-9 ]{1,100}");
            case "radix", "digit count" -> value.matches("[1-9]\\d{0,5}");
            case "address length" -> value.matches("\\d+ bits");
            case "removal order" -> value.equals("lifo") || value.equals("fifo");
            case "first release year" -> value.matches("\\d{4}");
            case "requires sorted input", "object oriented language" -> value.equals("true");
            case "creator" -> value.matches("[a-z][a-z .]+") && value.length() < 100;
            default -> ActionFactParser.supports(property) && ActionFactParser.validObject(value);
        };
    }

}

