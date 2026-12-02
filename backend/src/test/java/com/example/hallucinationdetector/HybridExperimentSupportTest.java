package com.example.hallucinationdetector;

import com.example.hallucinationdetector.factcheck.StructuredFactChecker;
import com.example.hallucinationdetector.factcheck.StructuredFactChecker.*;
import com.example.hallucinationdetector.verification.WikipediaClient;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Contract checks for the isolated prototype, without live APIs or expected-label leakage. */
class HybridExperimentSupportTest {
    private static final Reference IPV4 = new Reference("IPv4 address", "address length", "32 bits", "https://www.rfc-editor.org/rfc/rfc791", true);
    private Claim claim(String value, boolean negated) {
        return new Claim("An IPv4 address contains " + value + ".", "IPv4", "address_length", value, negated, List.of());
    }

    @Test void localLookupHandlesAliasesNumbersAndNegationWithoutNetwork() {
        var wiki = mock(WikipediaClient.class);
        var hybrid = new StructuredFactChecker(List.of(IPV4), wiki);
        assertEquals("supported", hybrid.check(claim("32 bits", false)).verdict());
        assertEquals("contradicted", hybrid.check(claim("64 bits", false)).verdict());
        assertEquals("contradicted", hybrid.check(claim("32 bits", true)).verdict());
        assertEquals("supported", hybrid.check(claim("64 bits", true)).verdict());
        verifyNoInteractions(wiki);
    }

    @Test void qualifiersAndUnitsAreNotDiscardedToForceAVerdict() {
        var wiki = mock(WikipediaClient.class);
        var hybrid = new StructuredFactChecker(List.of(IPV4), wiki);
        assertEquals("unsupported", hybrid.check(claim("32 bytes", false)).verdict());
        assertEquals("unsupported", hybrid.check(new Claim("IPv4 usually contains 32 bits.",
                "IPv4", "address length", "32 bits", false, List.of("usually"))).verdict());
        verify(wiki).search("ipv4 address");
    }

    @Test void heldOutFactUsesIndependentRetrievedEvidenceAndRetainsSource() {
        var wiki = mock(WikipediaClient.class);
        var hybrid = new StructuredFactChecker(List.of(IPV4), wiki);
        String url = "https://en.wikipedia.org/wiki/IPv6";
        when(wiki.search("ipv6 address")).thenReturn(List.of(new WikipediaClient.Passage(
                "IPv6", "An IPv6 address contains 128 bits.", url, 1)));
        var result = hybrid.check(new Claim("An IPv6 address contains 64 bits.", "IPv6 address",
                "address length", "64 bits", false, List.of()));
        assertEquals("contradicted", result.verdict());
        assertEquals("wikipedia", result.path());
        assertEquals(List.of(url), result.sources());
    }

    @Test void failedRetrievalRemainsUnresolved() {
        var wiki = mock(WikipediaClient.class);
        when(wiki.search(anyString())).thenReturn(List.of());
        var hybrid = new StructuredFactChecker(List.of(), wiki);
        assertEquals("unsupported", hybrid.check(claim("32 bits", false)).verdict());
    }

    @Test void correctnessPhrasingDoesNotEraseMeaningfulRestrictions() {
        var wiki = mock(WikipediaClient.class);
        when(wiki.search("binary search")).thenReturn(List.of(new WikipediaClient.Passage("Binary search",
                "Binary search requires sorted input.", "https://en.wikipedia.org/wiki/Binary_search", 1)));
        var hybrid = new StructuredFactChecker(List.of(), wiki);
        assertEquals("supported", hybrid.check(new Claim("Binary search requires sorted input to function correctly.",
                "binary search", "requires sorted input", "true", false, List.of("to function correctly"))).verdict());
        assertEquals("unsupported", hybrid.check(new Claim("Binary search requires sorted input only for small arrays.",
                "binary search", "requires sorted input", "true", false, List.of("only for small arrays"))).verdict());
        assertEquals("unsupported", hybrid.check(new Claim("IPv4 has 32 bits to function correctly.",
                "IPv4", "address length", "32 bits", false, List.of("to function correctly"))).verdict());
    }

    @Test void conflictingReferenceValuesNeverDependOnListOrder() {
        var wiki = mock(WikipediaClient.class);
        var wrong = new Reference("IPv4 address", "address length", "64 bits", "https://example.org/conflicting-reference", true);
        for (var refs : List.of(List.of(IPV4, wrong), List.of(wrong, IPV4))) {
            var result = new StructuredFactChecker(refs, wiki).check(claim("32 bits", false));
            assertEquals("unsupported", result.verdict());
            assertTrue(result.reason().contains("conflict"));
        }
        verifyNoInteractions(wiki);
    }

    @Test void multipleCreatorsAreNotTreatedAsExclusiveWithoutExplicitReferencePolicy() {
        var wiki = mock(WikipediaClient.class);
        when(wiki.search(anyString())).thenReturn(List.of());
        var ref = new Reference("ExampleLang", "creator", "Alice Smith", "https://example.org/history", false);
        var hybrid = new StructuredFactChecker(List.of(ref), wiki);
        assertEquals("supported", hybrid.check(new Claim("Alice Smith created ExampleLang.", "ExampleLang", "creator", "Alice Smith", false, List.of())).verdict());
        assertEquals("unsupported", hybrid.check(new Claim("Bob Jones created ExampleLang.", "ExampleLang", "creator", "Bob Jones", false, List.of())).verdict());
    }

    @Test void structuredFactsDoNotNeedToBeRenderedAndParsedAgain() {
        var wiki = mock(WikipediaClient.class);
        when(wiki.search("examplelang")).thenReturn(List.of(new WikipediaClient.Passage("ExampleLang",
                "Alice Smith created ExampleLang.", "https://example.org/history", 1)));
        var hybrid = new StructuredFactChecker(List.of(), wiki);
        var result = hybrid.check(new Claim("The creator of ExampleLang is Alice Smith.", "ExampleLang", "creator", "Alice Smith", false, List.of()));
        assertEquals("supported", result.verdict());
        assertEquals("wikipedia", result.path());
    }

    @Test void missingFieldsStopButUnknownPropertiesCanRetrieveContext() {
        var wiki = mock(WikipediaClient.class);
        var hybrid = new StructuredFactChecker(List.of(), wiki);
        assertEquals("unsupported", hybrid.check(null).verdict());
        assertEquals("unsupported", hybrid.check(new Claim("Some claim.", null, "address length", "32 bits", false, List.of())).verdict());
        assertEquals("unsupported", hybrid.check(new Claim("A compiler is faster.", "compiler", "execution speed", "faster", false, List.of())).verdict());
        verify(wiki).search("compiler");
    }
}

