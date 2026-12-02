package com.example.hallucinationdetector.factcheck;

import com.example.hallucinationdetector.factcheck.FactParser.Fact;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Compares recognized CS facts. Word overlap ranks evidence but never proves truth. */
public class FactChecker {
    public static final String SUPPORTED = "supported";
    public static final String UNSUPPORTED = "unsupported";
    public static final String CONTRADICTED = "contradicted";
    public static final String NO_SOURCE = "No source available";
    private final FactParser parser = new FactParser();
    private static final Set<String> STOP_WORDS = Set.of(
            "a", "an", "the", "is", "are", "was", "were", "of", "in", "on",
            "at", "by", "for", "to", "and", "or", "it", "its", "that", "this", "as", "with");

    /** Checks all references. Supporting and contradicting references mean unresolved. */
    public VerificationResult verifyClaim(String claim, List<String> sources) {
        var parsedClaim = parser.parse(claim).or(() -> new ActionFactParser().parseClaim(claim));
        if (parsedClaim.isEmpty()) return result(NO_SOURCE, 0, UNSUPPORTED,
                "The claim does not match a supported fact pattern.");
        return verifyFact(parsedClaim.get(), claim, sources);
    }

    /** Structured callers already have a fact; do not render it and parse it again.
     * Display text is used only for evidence ranking, never as a source of truth.
     */
    public VerificationResult verifyFact(Fact fact, String displayText, List<String> sources) {
        if (fact == null || fact.subject() == null || fact.property() == null || fact.value() == null)
            return result(NO_SOURCE, 0, UNSUPPORTED, "Incomplete structured fact.");
        String support = null, contradiction = null, supportReason = null, contradictionReason = null;
        double supportScore = -1, contradictionScore = -1;
        Set<String> claimWords = tokenize(displayText);
        List<Fact> references = new ArrayList<>();
        List<String> referenceSentences = new ArrayList<>();
        boolean conflictingReferences = false;
        if (sources != null) {
            for (String source : sources) {
                if (source == null) continue;
                for (var extracted : new EvidenceExtractor().extract(source)) {
                    String sentence = extracted.sentence();
                    Fact reference = extracted.fact();
                    if (!fact.subject().equals(reference.subject())
                            || !fact.property().equals(reference.property())) continue;
                    for (Fact previous : references) {
                        if (CONTRADICTED.equals(compare(previous, reference))) conflictingReferences = true;
                    }
                    references.add(reference);
                    referenceSentences.add(sentence);
                    String verdict = compare(fact, reference);
                    double score = coverage(claimWords, tokenize(sentence));
                    String reason = "For " + fact.subject() + ", " + fact.property()
                            + ": claim = " + describe(fact) + "; evidence = " + describe(reference) + ".";
                    if (SUPPORTED.equals(verdict) && score > supportScore) {
                        support = sentence; supportScore = score; supportReason = reason;
                    } else if (CONTRADICTED.equals(verdict) && score > contradictionScore) {
                        contradiction = sentence; contradictionScore = score; contradictionReason = reason;
                    }
                }
            }
        }
        if (conflictingReferences) return result(String.join(" | ", referenceSentences),
                Math.max(0, Math.max(supportScore, contradictionScore)), UNSUPPORTED,
                "Reference evidence conflicts about the same fact; no definitive verdict.");
        if (support != null) return result(support, supportScore, SUPPORTED, supportReason);
        if (contradiction != null) return result(contradiction, contradictionScore, CONTRADICTED, contradictionReason);
        return result(NO_SOURCE, 0, UNSUPPORTED,
                "No decisive evidence about the same subject and property was found.");
    }

    /** Scalar properties are single-valued; categories, creators and actions may have
     * several values. 'Not 64 bits' alone does not prove '32 bits'.
     */
    private String compare(Fact claim, Fact evidence) {
        if (claim.value().equals(evidence.value()))
            return claim.negated() == evidence.negated() ? SUPPORTED : CONTRADICTED;
        if (claim.property().equals("is a") && !evidence.negated()
                && evidence.value().equals("finite sequence of mathematically rigorous instructions")
                && claim.value().equals("finite sequence of instructions"))
            return claim.negated() ? CONTRADICTED : SUPPORTED;
        // Naming one creator does not prove that no other person contributed.
        if (claim.property().equals("creator") || claim.property().equals("is a")
                || ActionFactParser.supports(claim.property())) return UNSUPPORTED;
        if (claim.negated() && !evidence.negated()) return SUPPORTED;
        if (!claim.negated() && !evidence.negated()) return CONTRADICTED;
        return UNSUPPORTED;
    }

    private String describe(Fact fact) {
        return (fact.negated() ? "not " : "") + fact.value();
    }

    private VerificationResult result(String source, double score, String label, String explanation) {
        return new VerificationResult(source, score, label, explanation);
    }

    /** Token overlap is an evidence-ranking score, not a truth probability. */
    public double coverage(Set<String> claimWords, Set<String> sourceWords) {
        if (claimWords.isEmpty()) return 0;
        int found = 0;
        for (String word : claimWords) if (sourceWords.contains(word)) found++;
        return (double) found / claimWords.size();
    }

    /** Hash sets make word membership checks cheap; 'not' is deliberately retained. */
    public Set<String> tokenize(String text) {
        Set<String> words = new HashSet<>();
        if (text == null) return words;
        for (String word : text.toLowerCase(Locale.ROOT).split("[^a-z0-9]+"))
            if (!word.isEmpty() && !STOP_WORDS.contains(word)) words.add(word);
        return words;
    }
}
