package com.example.hallucinationdetector;

import com.example.hallucinationdetector.factcheck.*;
import com.example.hallucinationdetector.factcheck.StructuredFactChecker.*;
import com.example.hallucinationdetector.llm.LLMClient;
import com.example.hallucinationdetector.verification.WikipediaClient;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Synthetic variations test relationships independently of specific saved answers. */
class EvidenceExtractionTest {
    private final FactChecker checker = new FactChecker();
    private void check(String expected, String subject, String property, String value, boolean negated, String evidence) {
        var result = checker.verifyFact(new FactParser.Fact(subject, property, value, negated), "A test claim", List.of(evidence));
        assertEquals(expected, result.label(), result.explanation);
    }

    @Test void parentheticalAcronymsSupportAndContradictExpansionsAcrossDifferentNames() {
        check("supported", "cpu", "stands for", "central processing unit", false, "A central processing unit (CPU) executes instructions.");
        check("contradicted", "cpu", "stands for", "central printing unit", false, "A central processing unit (CPU) executes instructions.");
        check("supported", "ram", "stands for", "random access memory", false, "Random-access memory (RAM; ) stores data.");
        check("supported", "sql", "stands for", "structured query language", false, "Structured Query Language (SQL) is a language.");
        check("supported", "abc", "stands for", "abstract binary calculator", false, "An Abstract Binary Calculator (ABC) computes values.");
        check("contradicted", "abc", "stands for", "abstract binary calculator", true, "An Abstract Binary Calculator (ABC) computes values.");
    }

    @Test void acronymLettersAloneOrUnrelatedParenthesesDoNotEstablishAnExpansion() {
        check("unsupported", "cpu", "stands for", "central processing unit", false, "CPU performs computations.");
        check("unsupported", "cpu", "stands for", "central processing unit", false, "A large computer (CPU) performs computations.");
        check("unsupported", "cpu", "stands for", "central processing unit", false, "It is wrong to expand this as Central Processing Unit (CPU).");
    }

    @Test void conflictingExpansionsRemainUnresolved() {
        check("unsupported", "abc", "stands for", "abstract binary calculator", false,
                "Abstract Binary Calculator (ABC) computes values. Advanced Binary Circuit (ABC) is hardware.");
    }

    @Test void definitionLeadInsAndPronunciationArtifactsDoNotHideExplicitCategories() {
        check("supported", "algorithm", "is a", "finite sequence of instructions", false,
                "In mathematics and computer science, an algorithm ( ) is a finite sequence of mathematically rigorous instructions, typically used for computation.");
        check("supported", "examplelang", "is a", "programming language", false,
                "In computing, ExampleLang is a programming language that runs on virtual machines.");
        check("unsupported", "examplelang", "is a", "programming language", false,
                "In some circumstances, ExampleLang is a programming language.");
    }

    @Test void adjectiveImplicationIsDirectionalAndDoesNotProveExtraRequirements() {
        check("unsupported", "algorithm", "is a", "finite sequence of mathematically rigorous instructions", false,
                "An algorithm is a finite sequence of instructions.");
        check("contradicted", "algorithm", "is a", "finite sequence of instructions", true,
                "An algorithm is a finite sequence of mathematically rigorous instructions.");
    }

    @Test void equivalentNumberSystemNamesSharePropertiesWithoutLocalFacts() {
        String evidence = "The base-2 numeral system is a positional notation with a radix of 2.";
        var wiki = mock(WikipediaClient.class);
        when(wiki.search("base 2 numeral system")).thenReturn(List.of(new WikipediaClient.Passage("Binary number", evidence, "https://en.wikipedia.org/wiki/Binary_number", 1)));
        var hybrid = new StructuredFactChecker(List.of(), wiki);
        for (String alias : List.of("binary number system", "binary numeral system", "base-2 numeral system")) {
            assertEquals("supported", hybrid.check(new Claim("The system uses radix 2.", alias, "radix", "2", false, List.of())).verdict());
            assertEquals("contradicted", hybrid.check(new Claim("The system uses radix 3.", alias, "radix", "3", false, List.of())).verdict());
        }
        check("supported", "base 2 numeral system", "digit count", "2", false, evidence);
        check("contradicted", "base 2 numeral system", "digit count", "3", false, evidence);
        check("supported", "base 2 numeral system", "is a", "positional numeral system", false, evidence);
    }

    @Test void unrelatedNumbersAndBareRadicesDoNotProveDigitCounts() {
        check("unsupported", "base 2 numeral system", "radix", "2", false, "A computer stores 2 bytes in this example.");
        check("unsupported", "base 2 numeral system", "digit count", "2", false, "The base-2 numeral system has a radix of 2.");
        check("unsupported", "base 2 numeral system", "radix", "2", false, "The base-2 numeral system usually has a radix of 2.");
    }

    @Test void websiteAcceptsMatchingNewPropertiesAndRejectsMismatchedFields() {
        var llm = mock(LLMClient.class);
        var wiki = mock(WikipediaClient.class);
        when(wiki.search("cpu")).thenReturn(List.of(new WikipediaClient.Passage("Central processing unit", "Central processing unit (CPU) executes instructions.", "https://en.wikipedia.org/wiki/Central_processing_unit", 1)));
        when(llm.askLLM(anyString())).thenReturn(HybridVerificationServiceTest.response("CPU stands for Central Processing Unit.", "CPU", "stands for", "Central Processing Unit", false));
        assertEquals("Supported", new HybridVerificationService(llm, wiki).answer("CPU expansion?").claims().get(0).getLabel());
        when(llm.askLLM(anyString())).thenReturn(HybridVerificationServiceTest.response("CPU stands for Central Printing Unit.", "CPU", "stands for", "Central Processing Unit", false));
        assertEquals("Insufficient evidence", new HybridVerificationService(llm, wiki).answer("CPU expansion?").claims().get(0).getLabel());
    }
}
