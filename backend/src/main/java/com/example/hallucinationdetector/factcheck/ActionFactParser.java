package com.example.hallucinationdetector.factcheck;

import com.example.hallucinationdetector.factcheck.FactParser.Fact;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/** Recognizes explicit subject/action/object statements, not arbitrary descriptions.
 * Different objects do not contradict each other: a component can have many functions.
 */
public final class ActionFactParser {
    private static final String VERBS = "manages?|stores?|executes?|provides?|contains?";
    private static final Pattern STATEMENT = Pattern.compile(
            "(?:the |an? )?([a-z][a-z0-9+# ]*?) (?:does (not )?)?(" + VERBS + ") ([a-z][a-z0-9 ]*)");
    private static final Pattern PREDICATE = Pattern.compile("(" + VERBS + ") ([a-z][a-z0-9 ]*)");
    private static final Pattern UNSAFE = Pattern.compile(
            "\\b(if|unless|when|only|usually|typically|sometimes|often|can|may|might|not|never|without|but|because|all|every|always|necessarily|should|would|could|will|must)\\b");
    private static final Pattern ANOTHER_PREDICATE = Pattern.compile(
            "\\b(is|are|was|were|does|do|" + VERBS + ")\\b");
    private final FactParser parser = new FactParser();

    /** Whole-sentence matching preserves qualifications and additional assertions. */
    public Optional<Fact> parseClaim(String text) {
        var match = STATEMENT.matcher(parser.normalize(text));
        if (!match.matches() || UNSAFE.matcher(match.group(1)).find()
                || ANOTHER_PREDICATE.matcher(match.group(1)).find()
                || Pattern.compile("\\b(and|or|for|with|in|that|which)\\b").matcher(match.group(1)).find()
                || !validObject(match.group(4))) return Optional.empty();
        return Optional.of(new Fact(StructuredFactChecker.normalizeSubject(match.group(1)),
                canonicalVerb(match.group(3)), match.group(4), match.group(2) != null));
    }

    /** Metadata such as function="manage resources" must contain an explicit action. */
    public Optional<Fact> parsePredicate(String text) {
        var match = PREDICATE.matcher(parser.normalize(text));
        if (!match.matches() || !validObject(match.group(2))) return Optional.empty();
        return Optional.of(new Fact("", canonicalVerb(match.group(1)), match.group(2), false));
    }

    public static boolean supports(String property) {
        return List.of("manages", "stores", "executes", "provides", "contains").contains(property);
    }

    public static String canonicalVerb(String verb) {
        return switch (verb) {
            case "manage", "manages" -> "manages";
            case "store", "stores" -> "stores";
            case "execute", "executes" -> "executes";
            case "provide", "provides" -> "provides";
            case "contain", "contains" -> "contains";
            default -> verb;
        };
    }

    public static boolean validObject(String value) {
        return value != null && value.matches("[a-z][a-z0-9 ]{1,150}")
                && !UNSAFE.matcher(value).find() && !ANOTHER_PREDICATE.matcher(value).find()
                && !Pattern.compile("\\bor\\b").matcher(value).find();
    }

    /** Extracts only affirmative, unqualified defining clauses with an explicit subject.
     * 'Hardware and software' stays one object; 'and provides ...' starts another predicate.
     */
    public List<Fact> extractEvidence(String text) {
        String normalized = parser.normalize(text);
        // Explicit direct negation is handled by parseClaim. Conditional descriptions are not.
        var direct = parseClaim(normalized);
        if (direct.isPresent()) return List.of(direct.get());
        if (UNSAFE.matcher(normalized).find()) return List.of();
        String statement = normalized;
        String[] relative = normalized.split("\\s+(?:that|which)\\s+", 2);
        if (relative.length == 2) {
            var definition = parser.parseClassification(relative[0]);
            if (definition.isEmpty() || definition.get().negated()) return List.of();
            statement = definition.get().subject() + " " + relative[1];
        }
        String first = statement.split("\\s+and\\s+(?=(?:" + VERBS + ")\\b)", 2)[0];
        return parseClaim(first).map(List::of).orElseGet(List::of);
    }
}
