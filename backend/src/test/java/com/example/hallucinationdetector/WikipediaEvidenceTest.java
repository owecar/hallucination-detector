package com.example.hallucinationdetector;

import com.example.hallucinationdetector.factcheck.FactChecker;
import java.io.IOException;
import java.util.List;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Saved excerpt tests require neither internet nor Gemini. These are bounded parser
 * regression cases, not a representative benchmark of arbitrary Wikipedia passages.
 */
class WikipediaEvidenceTest {
    private final FactChecker checker = new FactChecker();
    private final Properties excerpts = loadExcerpts();

    private static Properties loadExcerpts() {
        Properties data = new Properties();
        try (var input = WikipediaEvidenceTest.class.getResourceAsStream("/wikipedia-excerpts.properties")) {
            if (input == null) throw new IllegalStateException("Missing evidence fixtures");
            data.load(input);
        } catch (IOException ex) {
            throw new IllegalStateException("Cannot load evidence fixtures", ex);
        }
        return data;
    }

    private void check(String topic, String expected, String claim) {
        String evidence = excerpts.getProperty(topic + ".text");
        assertNotNull(evidence);
        assertTrue(excerpts.getProperty(topic + ".url").startsWith("https://en.wikipedia.org/"));
        var result = checker.verifyClaim(claim, List.of(evidence));
        assertEquals(expected, result.label(), claim);
        if (!"unsupported".equals(expected)) assertEquals(evidence, result.bestSource);
    }

    @Test void javaDescriptionSupportsClassificationButNotDatesOrEveryParadigm() {
        check("java", "supported", "Java is an object-oriented language.");
        check("java", "contradicted", "Java is not an object oriented programming language.");
        check("java", "unsupported", "Java is a functional language.");
        check("java", "unsupported", "Java was first released in 1995.");
    }

    @Test void addressWordingPreservesTheUnitsAndProtocol() {
        check("ipv4", "supported", "IPv4 addresses are 32 bits long.");
        check("ipv4", "contradicted", "An IPv4 address contains 64 bits.");
        check("ipv4", "unsupported", "An IPv6 address contains 128 bits.");
        check("ipv4", "unsupported", "An IPv4 address contains 32 bytes.");
    }

    @Test void stackOrderCanSupportDifferentDescriptionsOfPop() {
        check("stack", "supported", "A pop operation on a stack removes the most recently added element.");
        check("stack", "contradicted", "A stack removes the oldest item.");
        check("stack", "unsupported", "A stack sometimes follows FIFO.");
    }

    @Test void queueExcerptSupportsFifoAndContradictsLifo() {
        check("queue", "supported", "A queue returns the first added element.");
        check("queue", "contradicted", "A queue follows LIFO.");
    }

    @Test void binarySearchRequirementSupportsPassiveAndActiveWording() {
        check("binary", "supported", "Sorted input is required by binary search.");
        check("binary", "supported", "Binary search needs a sorted array.");
        check("binary", "contradicted", "Binary search doesn't require sorted input.");
        check("binary", "unsupported", "Binary search is always faster than linear search.");
    }

    @Test void qualifiersAndAmbiguousStatementsMustNotBecomeDefinitiveFacts() {
        check("stack", "unsupported", "A stack follows LIFO unless a special removal operation is used.");
        check("binary", "unsupported", "Binary search usually requires sorted input.");
        check("java", "unsupported", "Java is not only an object-oriented language.");
        assertEquals("unsupported", checker.verifyClaim("A stack follows LIFO.", List.of(
                "The operations of a stack make it a first-in-first-out (LIFO) data structure")).label());
        // Merely working on sorted data does not explicitly establish a requirement.
        assertEquals("unsupported", checker.verifyClaim("Binary search requires sorted input.",
                List.of("Binary search works on sorted arrays.")).label());
    }
}
