package com.example.hallucinationdetector.factcheck;

import com.example.hallucinationdetector.factcheck.FactParser.Fact;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/** Extracts bounded, explicit relationships from evidence, with source sentences retained.
 * Does not infer truth from article titles, word similarity, or acronym letters alone.
 */
public final class EvidenceExtractor {
    public record Extracted(Fact fact, String sentence) { }
    private final FactParser parser = new FactParser();
    private static final Pattern ABBREVIATION = Pattern.compile(
            "((?:[A-Za-z]+(?:-[A-Za-z]+)*\\s+){1,7}[A-Za-z]+(?:-[A-Za-z]+)*)\\s*\\(([A-Z][A-Z0-9]{1,7})\\s*(?:;\\s*)?\\)");
    private static final Pattern EXPANSION = Pattern.compile(
            "([a-z][a-z0-9]{1,7}) (?:stands for|does (not )?stand for|is (not )?(?:an? )?abbreviation for) ([a-z][a-z0-9 ]*)");
    private static final Pattern RADIX = Pattern.compile(
            "(?:the )?([a-z][a-z0-9 ]*?) (?:has|uses) (?:a )?(?:base|radix)(?: of)? (\\d+)(?: radix| numeral system)?");
    private static final Pattern DIGITS = Pattern.compile(
            "(?:the )?([a-z][a-z0-9 ]*?) (?:uses|has) (?:only )?(\\d+|two|three|four|eight|ten|sixteen) (?:digits|symbols)");
    private static final Pattern POSITIONAL = Pattern.compile(
            "(?:the )?([a-z][a-z0-9 ]*?) is (?:a )?(positional notation|positional numeral system) with (?:a )?radix of (\\d+)");

    /** Atomic claim parsing never removes extra clauses or specifications. */
    public Optional<Fact> parseAtomicClaim(String text) {
        String normalized = parser.normalize(text);
        var match = EXPANSION.matcher(normalized);
        if (match.matches() && noun(match.group(4))) return Optional.of(new Fact(
                StructuredFactChecker.normalizeSubject(match.group(1)), "stands for", match.group(4),
                match.group(2) != null || match.group(3) != null));
        match = RADIX.matcher(normalized);
        if (match.matches()) return Optional.of(new Fact(StructuredFactChecker.normalizeSubject(match.group(1)), "radix", match.group(2), false));
        match = DIGITS.matcher(normalized);
        if (match.matches()) return Optional.of(new Fact(StructuredFactChecker.normalizeSubject(match.group(1)), "digit count", number(match.group(2)), false));
        return Optional.empty();
    }

    /** Aliases are discovered only from explicit, internally consistent parentheses in this document. */
    public List<Extracted> extract(String document) {
        List<Extracted> results = new ArrayList<>();
        if (document == null) return results;
        String[] sentences = document.split("(?<=[.!?])\\s+|\\R+");
        Map<String, String> aliases = new LinkedHashMap<>();
        for (String sentence : sentences) {
            var acronym = ABBREVIATION.matcher(sentence);
            while (acronym.find()) {
                if (Pattern.compile("(?i)\\b(not|never|incorrect|incorrectly|mistakenly|wrong)\\b").matcher(sentence).find()) continue;
                String shortName = acronym.group(2).toLowerCase(java.util.Locale.ROOT);
                String[] words = acronym.group(1).replace('-', ' ').split("\\s+");
                for (int start = words.length - 2; start >= 0; start--) {
                    String longName = String.join(" ", java.util.Arrays.copyOfRange(words, start, words.length));
                    String initials = initials(longName);
                    if (initials.equalsIgnoreCase(shortName)) {
                        String expansion = parser.normalize(longName);
                        aliases.put(StructuredFactChecker.normalizeSubject(expansion), shortName);
                        results.add(new Extracted(new Fact(shortName, "stands for", expansion, false), sentence));
                        break;
                    }
                }
            }
        }
        for (String sentence : sentences) {
            String definition = definitionHead(sentence, aliases);
            parser.parseEvidence(definition).ifPresent(f -> addFact(results, f, aliases, sentence));
            parser.parseClassificationEvidence(definition).ifPresent(f -> addFact(results, f, aliases, sentence));
            parseAtomicClaim(definition).ifPresent(f -> addFact(results, f, aliases, sentence));
            new ActionFactParser().extractEvidence(definition).forEach(f -> addFact(results, f, aliases, sentence));
            var positional = POSITIONAL.matcher(parser.normalize(definition));
            if (positional.matches()) {
                String subject = StructuredFactChecker.normalizeSubject(positional.group(1));
                results.add(new Extracted(new Fact(subject, "is a", "positional numeral system", false), sentence));
                results.add(new Extracted(new Fact(subject, "radix", positional.group(3), false), sentence));
                // Ordinary positional systems with radix b use b distinct digits. Require both
                // an explicit positional-system assertion and radix, not a bare unrelated number.
                if (positional.group(3).length() <= 2 && Integer.parseInt(positional.group(3)) >= 2
                        && Integer.parseInt(positional.group(3)) <= 36)
                    results.add(new Extracted(new Fact(subject, "digit count", positional.group(3), false), sentence));
            }
        }
        return results;
    }

    private String definitionHead(String sentence, Map<String, String> aliases) {
        String clean = sentence;
        for (String abbreviation : aliases.values())
            clean = clean.replaceAll("(?i)\\(" + Pattern.quote(abbreviation) + "\\s*(?:;\\s*)?\\)", "");
        return clean.replaceFirst("(?i)^in (?:mathematics and computer science|computer science|computing|mathematics|programming),\\s*", "")
                .replaceAll("\\[\\d+\\]", "").replaceAll("\\(\\s*\\)", "")
                .replaceAll("(?i)\\(pronounced[^)]*\\)", "")
                .replaceFirst("(?i),\\s*also (?:known as|called) [^.]+?,\\s*(?=is\\b)", " ")
                .split("(?i),\\s*(?:typically|usually) used\\b", 2)[0];
    }

    private void addFact(List<Extracted> results, Fact fact, Map<String, String> aliases, String sentence) {
        // Keep the long subject as well as its document-local abbreviation. Replacing
        // it with the abbreviation loses valid matches for the original full name.
        var subjects = new java.util.LinkedHashSet<String>();
        subjects.add(fact.subject());
        for (var entry : aliases.entrySet()) {
            if (aliases.values().stream().filter(entry.getValue()::equals).count() != 1) continue;
            if (entry.getKey().equals(fact.subject())) subjects.add(StructuredFactChecker.normalizeSubject(entry.getValue()));
            if (StructuredFactChecker.normalizeSubject(entry.getValue()).equals(fact.subject())) subjects.add(entry.getKey());
        }
        for (String subject : subjects)
            results.add(new Extracted(new Fact(subject, fact.property(), fact.value(), fact.negated()), sentence));
    }

    private String initials(String phrase) {
        // Hypertext conventionally contributes H and T to HTTP/HTTPS.
        String words = phrase.replaceAll("(?i)hypertext", "hyper text");
        StringBuilder letters = new StringBuilder();
        for (String word : words.split("\\s+")) if (!word.isEmpty()) letters.append(word.charAt(0));
        return letters.toString();
    }

    private boolean noun(String value) {
        return !Pattern.compile("\\b(not|and|or|if|unless|usually|sometimes|only|because)\\b").matcher(value).find();
    }

    private String number(String value) {
        return switch (value) {
            case "two" -> "2"; case "three" -> "3"; case "four" -> "4";
            case "eight" -> "8"; case "ten" -> "10"; case "sixteen" -> "16";
            default -> value;
        };
    }
}
