package com.example.hallucinationdetector;

import com.example.hallucinationdetector.factcheck.FactChecker;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Exercises unseen wording and failure cases, independently of prepared demo labels. */
class FactCheckerTest {
    private final FactChecker checker = new FactChecker();

    private void verdict(String expected, String claim, String... evidence) {
        var result = checker.verifyClaim(claim, Arrays.asList(evidence));
        assertEquals(expected, result.label(), claim);
        assertFalse(result.explanation.isBlank());
    }

    @Test void numericalValuesAreBoundToTheSameSubjectAndProperty() {
        verdict("contradicted", "Python was first released in 2000.", "Python was initially released in 1991.");
        verdict("unsupported", "Java was first released in 2000.", "Python was first released in 1991.");
        verdict("unsupported", "Java was first released in 2000.", "Java version 17 was released in 2021.");
    }

    @Test void creatorRelationshipsWorkAcrossNamesAndActivePassiveWording() {
        verdict("supported", "Guido van Rossum created Python.", "Python was created by Guido van Rossum.");
        verdict("supported", "Alice Smith created ExampleLang.", "ExampleLang is created by Alice Smith.");
        verdict("contradicted", "ExampleLang was not created by Alice Smith.", "Alice Smith created ExampleLang.");
        verdict("unsupported", "Bob Jones created ExampleLang.", "Alice Smith created ExampleLang.");
        verdict("unsupported", "Alice Smith created OtherLang.", "Alice Smith created ExampleLang.");
        verdict("unsupported", "Alice Smith created ExampleLang in a research lab.", "ExampleLang was created by Alice Smith.");
        verdict("unsupported", "Alice Smith created ExampleLang and OtherLang.", "ExampleLang was created by Alice Smith.");
    }

    @Test void simpleNegationChangesTheVerdict() {
        verdict("contradicted", "Java is not an object-oriented language.", "Java is an object oriented programming language.");
        verdict("contradicted", "Binary search doesn't require a sorted array.", "Binary search requires sorted input.");
        verdict("supported", "Java isn't a procedural language.", "Java is not a procedural language.");
    }

    @Test void differentParadigmsDoNotAutomaticallyContradict() {
        verdict("unsupported", "Java is a functional language.", "Java is an object-oriented language.");
    }

    @Test void paraphrasesAndOrderAreComparedAcrossAllEvidence() {
        verdict("supported", "A stack returns the last added element.",
                "A queue follows FIFO.", "A stack follows the last-in, first-out principle.");
        verdict("contradicted", "A queue follows LIFO.", "A queue removes the oldest item.");
    }

    @Test void negativeEvidenceDoesNotEstablishAnUnspecifiedValue() {
        verdict("unsupported", "An IPv4 address contains 32 bits.", "An IPv4 address does not contain 64 bits.");
        verdict("supported", "An IPv4 address does not contain 64 bits.", "An IPv4 address is 32 bits long.");
        verdict("contradicted", "An IPv4 address contains 32 bits.", "An IPv4 address does not contain 32 bits.");
    }

    @Test void missingEvidenceOrUnrecognizedClaimsRemainUnresolved() {
        verdict("unsupported", "A stack follows LIFO.");
        verdict("unsupported", "A stack always follows LIFO unless it is a queue.", "A stack follows LIFO.");
        verdict("unsupported", "IPv4 guarantees perfect security.", "An IPv4 address contains 32 bits.");
        verdict("unsupported", null, (String) null);
        assertEquals("unsupported", checker.verifyClaim("A stack follows LIFO.", null).label());
    }

    @Test void conflictingReferencesAreUnresolvedInEitherOrder() {
        verdict("unsupported", "A stack follows LIFO.", "A stack follows LIFO.", "A stack follows FIFO.");
        verdict("unsupported", "A stack follows LIFO.", "A stack follows FIFO.", "A stack follows LIFO.");
        verdict("unsupported", "An IPv4 address contains 64 bits.",
                "An IPv4 address contains 32 bits.", "An IPv4 address contains 128 bits.");
    }

    @Test void matchingEvidenceAndAnActualExplanationAreReturned() {
        var result = checker.verifyClaim("An IPv4 address contains 64 bits.",
                Arrays.asList(null, "A stack follows LIFO. An IPv4 address contains 32 bits."));
        assertEquals("contradicted", result.label());
        assertEquals("An IPv4 address contains 32 bits.", result.bestSource);
        assertTrue(result.explanation.contains("64 bits"));
        assertTrue(result.explanation.contains("32 bits"));
    }

    @Test void explicitFactsAreRecognizedInsideExplanatoryEvidence() {
        verdict("supported", "A stack follows a last-in, first-out access order.",
                "A stack removes the newest item.");
        verdict("supported", "An IPv4 address consists of 32 bits.",
                "IPv4 uses a 32-bit address space which provides many addresses.");
        verdict("supported", "A stack follows LIFO.",
                "The order in which elements are added to or removed from a stack is described as last in, first out, referred to by the acronym LIFO.[1]");
        verdict("unsupported", "An IPv4 address contains 32 bits.",
                "IPv4 usually uses a 32-bit address space.");
        verdict("unsupported", "An IPv4 address contains 32 bits.",
                "IPv4 uses 32-bit addresses except when another format is configured.");
    }

    @Test void comparisonSentencesBindAddressSizesToTheirOwnProtocols() {
        String evidence = "In contrast to IPv4, which defined an IP address as a 32-bit value, IPv6 addresses have a size of 128 bits.";
        verdict("supported", "An IPv6 address contains 128 bits.", evidence);
        verdict("contradicted", "An IPv6 address contains 32 bits.", evidence);
        verdict("unsupported", "An IPv6 address contains 128 bytes.", evidence);
        verdict("supported", "An IPv4 address contains 32 bits.", "IPv4 addresses have a length of 32 bits.");
        verdict("unsupported", "An IPv6 address contains 128 bits.",
                "IPv6 addresses usually have a size of 128 bits.");
        verdict("unsupported", "An IPv6 address contains 128 bits.", evidence.replace("128 bits.", "128 bits only in this example."));
    }
}
