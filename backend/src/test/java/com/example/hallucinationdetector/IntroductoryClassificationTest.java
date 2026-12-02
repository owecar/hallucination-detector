package com.example.hallucinationdetector;

import com.example.hallucinationdetector.factcheck.HybridVerificationService;
import com.example.hallucinationdetector.llm.LLMClient;
import com.example.hallucinationdetector.verification.WikipediaClient;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Controlled answer matrix: exercises actual service logic without assuming
 * Gemini always extracts the same fields. Separate live tests cover that dependency.
 */
class IntroductoryClassificationTest {
    record Example(String question, String text, String subject, String property, String value, boolean negated, String verdict) { }
    @TestFactory Stream<DynamicTest> introductoryFactsAndFalseVariants() {
        return Stream.of(
                new Example("What is AND?", "The AND operator is a basic boolean logic operator.", "AND", "is a", "basic boolean logic operator", false, "Supported"),
                new Example("What is OR?", "The OR operator is a boolean operator.", "OR operator", "category", "boolean operator", false, "Supported"),
                new Example("What is NOT?", "The NOT operator is a boolean operator.", "NOT", "is a", "boolean operator", false, "Supported"),
                new Example("Is AND logical?", "AND is a logical operator.", "AND", "is a", "logical operator", false, "Supported"),
                new Example("Is OR logical?", "OR is a logical operator.", "OR", "is a", "logical operator", false, "Supported"),
                new Example("Is NOT logical?", "NOT is a logical operator.", "NOT", "is a", "logical operator", false, "Supported"),
                new Example("Does NOT deny the classification?", "The NOT operator is not a boolean operator.", "NOT", "is a", "boolean operator", true, "Contradicted"),
                new Example("Is AND not Boolean?", "AND is not a boolean operator.", "AND", "classification", "boolean operator", true, "Contradicted"),
                new Example("Is OR not Boolean?", "OR is not a boolean operator.", "OR", "is a", "boolean operator", true, "Contradicted"),
                new Example("What kind of language is Python?", "Python is a programming language.", "Python language", "is a", "programming language", false, "Supported"),
                new Example("Is Python not a programming language?", "Python is not a programming language.", "Python", "is a", "programming language", true, "Contradicted"),
                new Example("What kind of language is Java?", "Java is a programming language.", "Java", "type", "programming language", false, "Supported"),
                new Example("Is Java not a language?", "Java is not a programming language.", "Java", "is a", "programming language", true, "Contradicted"),
                new Example("Which layer is TCP?", "TCP is a transport-layer protocol.", "Transmission Control Protocol", "is a", "transport layer protocol", false, "Supported"),
                new Example("Which layer is UDP?", "UDP is a transport protocol.", "UDP", "is a", "transport protocol", false, "Supported"),
                new Example("Which layer is HTTP?", "HTTP is an application-level protocol.", "HTTP", "is a", "application layer protocol", false, "Supported"),
                new Example("Is HTTP not application-level?", "HTTP is not an application-layer protocol.", "HTTP", "is a", "application layer protocol", true, "Contradicted"),
                new Example("Who created Python?", "Guido van Rossum created Python.", "Python", "creator", "Guido van Rossum", false, "Supported"),
                new Example("Creator expressed as a role", "Guido van Rossum is the creator of Python.", "Python", "creator", "Guido van Rossum", false, "Supported"),
                new Example("Creator subject reordered", "The creator of Python is Guido van Rossum.", "Python", "creator", "Guido van Rossum", false, "Supported"),
                new Example("Was Python first released in 2010?", "Python was first released in 2010.", "Python", "first release year", "2010", false, "Contradicted"),
                new Example("How many bits are in IPv4?", "An IPv4 address contains 32 bits.", "IPv4", "address length", "32 bits", false, "Supported"),
                new Example("Does IPv4 contain 64 bits?", "An IPv4 address contains 64 bits.", "IPv4", "address length", "64 bits", false, "Contradicted"),
                new Example("How many bits are in IPv6?", "An IPv6 address contains 128 bits.", "IPv6", "address length", "128 bits", false, "Supported"),
                new Example("Which order does a stack use?", "A stack follows LIFO.", "stack", "removal order", "LIFO", false, "Supported"),
                new Example("Does a queue use LIFO?", "A queue follows LIFO.", "queue", "removal order", "LIFO", false, "Contradicted"),
                new Example("Does binary search need sorting?", "Binary search requires sorted input.", "binary search", "requires sorted input", "true", false, "Supported"),
                new Example("A wrong field for NOT", "NOT is a boolean operator.", "NOT", "is a", "boolean operator", true, "Insufficient evidence"),
                new Example("A different category is not automatically false", "Python is a compiled language.", "Python", "is a", "compiled language", false, "Insufficient evidence"),
                new Example("Unknown Boolean member", "XOR is a basic boolean operator.", "XOR", "is a", "basic boolean operator", false, "Insufficient evidence")
        ).map(example -> DynamicTest.dynamicTest(example.question(), () -> {
            var llm = mock(LLMClient.class);
            var wiki = mock(WikipediaClient.class);
            when(wiki.search(anyString())).thenReturn(List.of());
            when(llm.askLLM(anyString())).thenReturn(HybridVerificationServiceTest.response(example.text(), example.subject(), example.property(), example.value(), example.negated()));
            var result = new HybridVerificationService(llm, wiki).answer(example.question());
            assertEquals(example.verdict(), result.claims().get(0).getLabel());
            assertEquals(example.text(), result.answer());
        }));
    }

    @Test void retrievedContextIsNeverPromotedToSupportForAnUnknownRelationship() {
        var llm = mock(LLMClient.class);
        var wiki = mock(WikipediaClient.class);
        when(wiki.search("compiler")).thenReturn(List.of(new WikipediaClient.Passage("Compiler",
                "A compiler is a computer program that translates source code.", "https://en.wikipedia.org/wiki/Compiler", 1)));
        when(llm.askLLM(anyString())).thenReturn(HybridVerificationServiceTest.response(
                "A compiler translates a program before execution.", "compiler", "translation process", "before execution", false));
        var claim = new HybridVerificationService(llm, wiki).answer("How does a compiler work?").claims().get(0);
        assertEquals("Insufficient evidence", claim.getLabel());
        assertTrue(claim.getExplanation().contains("context"));
        assertEquals("https://en.wikipedia.org/wiki/Compiler", claim.getSource());
    }

    @Test void classificationFallbackWorksWithoutALocalReferenceForTheSubject() {
        var llm = mock(LLMClient.class);
        var wiki = mock(WikipediaClient.class);
        when(wiki.search("examplelang")).thenReturn(List.of(new WikipediaClient.Passage("ExampleLang",
                "ExampleLang is a programming language that targets virtual machines.", "https://en.wikipedia.org/wiki/ExampleLang", 1)));
        when(llm.askLLM(anyString())).thenReturn(HybridVerificationServiceTest.response(
                "ExampleLang is a programming language.", "ExampleLang", "is a", "programming language", false));
        var claim = new HybridVerificationService(llm, wiki).answer("What is ExampleLang?").claims().get(0);
        assertEquals("Supported", claim.getLabel());
        assertTrue(claim.getExplanation().contains("Wikipedia fallback"));
    }
}
