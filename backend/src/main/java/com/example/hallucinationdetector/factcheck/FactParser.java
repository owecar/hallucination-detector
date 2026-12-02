package com.example.hallucinationdetector.factcheck;

import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Recognizes a limited set of single-fact CS sentences; other wording stays unresolved. */
public final class FactParser {
    /** Numbers and negation belong to a specific subject and property. */
    public record Fact(String subject, String property, String value, boolean negated) { }
    private static final Pattern RELEASE = Pattern.compile(
            "([a-z][a-z0-9+# ]*?) (was |is )?(not )?(?:first released|initially released) in (\\d{4})");
    private static final Pattern CREATOR_PASSIVE = Pattern.compile(
            "([a-z][a-z0-9+# ]*?) (?:was|is) (not )?created by ([a-z][a-z .]*)");
    private static final Pattern CREATOR_ACTIVE = Pattern.compile(
            "([a-z][a-z .]*?) created ([a-z][a-z0-9+# ]*)");
    private static final Pattern CREATOR_ROLE = Pattern.compile(
            "([a-z][a-z .]*?) is (not )?(?:the )?creator of ([a-z][a-z0-9+# ]*)");
    private static final Pattern CREATOR_OF = Pattern.compile(
            "(?:the )?creator of ([a-z][a-z0-9+# ]*?) is (not )?([a-z][a-z .]*)");
    private static final Pattern CATEGORY = Pattern.compile(
            "(?:the |an? )?([a-z][a-z0-9+# ]*?) (?:is|are) (not )?(?:an? |the )?([a-z][a-z0-9 ]*)");
    private static final Pattern ADDRESS = Pattern.compile(
            "(?:an? )?(ipv[46]) address (?:does (not )?contain |contains? |consists of |is (not )?)(\\d+)(?: bits| bits? long| bits? in length)");
    private static final Pattern CLASSIFICATION = Pattern.compile(
            "([a-z][a-z0-9+# ]*?) is (not )?(?:an? )?(?:(?:high level|general purpose|memory safe) )*(object oriented|functional|procedural) (?:programming )?language");
    private static final Pattern ORDER = Pattern.compile(
            "(?:an? )?(stack|queue) (?:does (not )?follow|follows?|uses?|operates (?:on|according to)) (?:(?:the|a) )?(lifo|fifo|last in first out|first in first out)(?: principle|(?: access)? order)?");
    private static final Pattern REMOVAL = Pattern.compile(
            "(?:an? )?(stack|queue)(?: pop| dequeue)?(?: operation)? (?:does (not )?remove|removes?|returns?) (?:the )?(newest|oldest|most recently added|least recently added|last added|first added) (?:item|element)");
    private static final Pattern SORTED = Pattern.compile(
            "binary search (?:does (not )?require|requires?|needs?) (?:an? )?sorted (?:list|array|input)");
    private static final Pattern ADDRESS_USES = Pattern.compile(
            "(ipv[46]) uses (\\d+) bit addresses");
    private static final Pattern ADDRESS_PLURAL = Pattern.compile(
            "(ipv[46]) addresses are (not )?(\\d+) bits(?: long| in length)?");
    private static final Pattern ADDRESS_SIZE = Pattern.compile(
            "(ipv[46]) addresses have (?:a size|a length) of (\\d+) bits");
    private static final Pattern CONTRASTED_ADDRESS_SIZE = Pattern.compile(
            "in contrast to (ipv[46]) which defined an ip address as a (\\d+) bit value (ipv[46]) addresses have (?:a size|a length) of (\\d+) bits");
    private static final Pattern DESCRIBED_ORDER = Pattern.compile(
            "the order in which elements are added to or removed from a (stack|queue) is described as (last in first out|first in first out)");
    private static final Pattern STRUCTURE_ORDER = Pattern.compile(
            "the operations of a (stack|queue) make it a (last in first out|first in first out)(?: \\((lifo|fifo)\\))? data structure");
    private static final Pattern PASSIVE_SORTED = Pattern.compile(
            "(?:however )?the (?:array|list) must be sorted first to be able to apply binary search|sorted (?:input|data|arrays?|lists?) (?:is|are) required (?:by|for) binary search");
    private static final Pattern POP = Pattern.compile(
            "(?:an? )?pop operation on (?:an? )?stack (?:does (not )?remove|removes?) (?:the )?(newest|oldest|most recently added|least recently added|last added|first added) (?:item|element)");
    private static final Pattern ADDRESS_DESCRIPTION = Pattern.compile(
            "(ipv[46]) uses (?:a )?(\\d+) bit (?:addresses|address space)(?: which (?:provides|limits) [a-z0-9 ()^ ]+)?");
    private static final Pattern ORDER_DESCRIPTION = Pattern.compile(
            "the order in which elements are added to or removed from a (stack|queue) is described as (last in first out|first in first out) referred to by the acronym (lifo|fifo)");
    private static final Pattern QUEUE_DESCRIPTION = Pattern.compile(
            "the operations of a (stack|queue) make it a (last in first out|first in first out) \\((lifo|fifo)\\) data structure as the first element added to the (?:stack|queue) is the first one removed");

    /** Only known spelling variants are normalized; negation and units remain intact. */
    public String normalize(String text) {
        if (text == null) return "";
        return text.toLowerCase(Locale.ROOT).replace('\u2019', '\'')
                .replace("doesn't", "does not").replace("isn't", "is not").replace("wasn't", "was not")
                .replaceAll("[-,\u2010-\u2015]", " ").trim()
                .replaceAll("[.!?]+$", "").replaceAll("\\s+", " ").trim();
    }

    /** Full matches avoid silently discarding qualifiers or additional clauses. */
    public Optional<Fact> parse(String text) {
        String normalized = normalize(text);
        Matcher role = CREATOR_ROLE.matcher(normalized);
        if (role.matches() && simpleEntity(role.group(1)) && simpleEntity(role.group(3)))
            return fact(role.group(3), "creator", role.group(1), role.group(2));
        role = CREATOR_OF.matcher(normalized);
        if (role.matches() && simpleEntity(role.group(1)) && simpleEntity(role.group(3)))
            return fact(role.group(1), "creator", role.group(3), role.group(2));
        Matcher creator = CREATOR_PASSIVE.matcher(normalized);
        if (creator.matches() && simpleEntity(creator.group(1)) && simpleEntity(creator.group(3)))
            return fact(creator.group(1), "creator", creator.group(3), creator.group(2));
        creator = CREATOR_ACTIVE.matcher(normalized);
        if (creator.matches() && simpleEntity(creator.group(1)) && simpleEntity(creator.group(2)))
            return fact(creator.group(2), "creator", creator.group(1), null);
        Matcher match = RELEASE.matcher(normalized);
        if (match.matches()) return fact(match.group(1), "first release year", match.group(4), match.group(3));
        match = ADDRESS.matcher(normalized);
        if (match.matches()) return fact(match.group(1) + " address", "address length", match.group(4) + " bits",
                match.group(2) != null ? match.group(2) : match.group(3));
        match = CLASSIFICATION.matcher(normalized);
        // Each paradigm is a separate boolean property; languages can support several.
        if (match.matches()) return fact(match.group(1), match.group(3) + " language", "true", match.group(2));
        match = ORDER.matcher(normalized);
        if (match.matches()) return fact(match.group(1), "removal order",
                match.group(3).equals("lifo") || match.group(3).equals("last in first out") ? "lifo" : "fifo", match.group(2));
        match = REMOVAL.matcher(normalized);
        if (match.matches()) {
            String order = switch (match.group(3)) {
                case "newest", "most recently added", "last added" -> "lifo";
                default -> "fifo";
            };
            return fact(match.group(1), "removal order", order, match.group(2));
        }
        match = SORTED.matcher(normalized);
        if (match.matches()) return fact("binary search", "requires sorted input", "true", match.group(1));
        match = ADDRESS_USES.matcher(normalized);
        if (match.matches()) return fact(match.group(1) + " address", "address length", match.group(2) + " bits", null);
        match = ADDRESS_PLURAL.matcher(normalized);
        if (match.matches()) return fact(match.group(1) + " address", "address length", match.group(3) + " bits", match.group(2));
        match = ADDRESS_SIZE.matcher(normalized);
        if (match.matches()) return fact(match.group(1) + " address", "address length", match.group(2) + " bits", null);
        match = DESCRIBED_ORDER.matcher(normalized);
        if (match.matches()) return fact(match.group(1), "removal order", canonicalOrder(match.group(2)), null);
        match = STRUCTURE_ORDER.matcher(normalized);
        if (match.matches()) {
            String order = canonicalOrder(match.group(2));
            // An inconsistent acronym is not trustworthy evidence of either order.
            if (match.group(3) != null && !order.equals(match.group(3))) return Optional.empty();
            return fact(match.group(1), "removal order", order, null);
        }
        if (PASSIVE_SORTED.matcher(normalized).matches())
            return fact("binary search", "requires sorted input", "true", null);
        match = POP.matcher(normalized);
        if (match.matches()) {
            String order = switch (match.group(2)) {
                case "newest", "most recently added", "last added" -> "lifo";
                default -> "fifo";
            };
            return fact("stack", "removal order", order, match.group(1));
        }
        return parseClassification(text);
    }

    /** Parses the subject before checking grammar words, so AND/OR/NOT can be names. */
    Optional<Fact> parseClassification(String text) {
        Matcher category = CATEGORY.matcher(normalize(text));
        if (!category.matches()) return Optional.empty();
        String subject = StructuredFactChecker.normalizeSubject(category.group(1));
        String value = category.group(3);
        if (!nounPhrase(value) || !nounPhrase(subject.replaceFirst("^(and|or|not)(?: operator)?$", "operator")))
            return Optional.empty();
        return fact(StructuredFactChecker.normalizeSubject(subject), "is a",
                StructuredFactChecker.normalizeCategory(value), category.group(2));
    }

    Optional<Fact> parseClassificationEvidence(String text) {
        if (text == null) return Optional.empty();
        String clean = text.replaceAll("\\[(?:\\d+|nb \\d+)\\]", "");
        // Defining relative clauses describe the category further; the head assertion remains explicit.
        String head = clean.split("(?i)\\s+(?:that|which)\\s+", 2)[0];
        return parseClassification(head);
    }

    private boolean nounPhrase(String text) {
        return !Pattern.compile("\\b(and|or|not|only|unless|if|usually|typically|sometimes|can|may|might|because|without|in|with|always|never|necessarily|unlike|that|which|is|are|was|were)\\b")
                .matcher(text).find();
    }

    /** Evidence may have citation markers and explanatory clauses. Recognize only
     * explicit assertion forms; never strip arbitrary trailing text or guess pronoun subjects.
     */
    public Optional<Fact> parseEvidence(String text) {
        if (text == null) return Optional.empty();
        String normalized = normalize(text.replaceAll("\\[(?:\\d+|nb \\d+)\\]", ""));
        var direct = parse(normalized);
        if (direct.isPresent()) return direct;
        // Each number is bound to its explicitly named protocol; never choose a number by proximity alone.
        Matcher contrast = CONTRASTED_ADDRESS_SIZE.matcher(normalized);
        if (contrast.matches()) return fact(contrast.group(3) + " address", "address length", contrast.group(4) + " bits", null);
        Matcher match = ADDRESS_DESCRIPTION.matcher(normalized);
        if (match.matches()) return fact(match.group(1) + " address", "address length", match.group(2) + " bits", null);
        match = ORDER_DESCRIPTION.matcher(normalized);
        if (match.matches()) {
            String order = canonicalOrder(match.group(2));
            if (order.equals(match.group(3))) return fact(match.group(1), "removal order", order, null);
        }
        match = QUEUE_DESCRIPTION.matcher(normalized);
        if (match.matches() && match.group(1).equals("queue") && match.group(3).equals("fifo")
                && canonicalOrder(match.group(2)).equals("fifo"))
            return fact("queue", "removal order", "fifo", null);
        return Optional.empty();
    }

    private String canonicalOrder(String value) {
        return value.equals("last in first out") ? "lifo" : "fifo";
    }

    private boolean simpleEntity(String entity) {
        // A single entity only: do not absorb conditions, negation, or a second assertion into a name.
        return !Pattern.compile("\\b(and|or|if|unless|not|only|in|for|with|because|by|is|was|were)\\b")
                .matcher(entity).find();
    }

    private Optional<Fact> fact(String subject, String property, String value, String negation) {
        subject = StructuredFactChecker.normalizeSubject(subject);
        subject = switch (subject) {
            case "python language", "python programming language" -> "python";
            case "java language", "java programming language" -> "java";
            default -> subject;
        };
        return Optional.of(new Fact(subject, property, value, negation != null));
    }
}
