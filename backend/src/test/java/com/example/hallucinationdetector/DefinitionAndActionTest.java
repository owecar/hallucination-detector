package com.example.hallucinationdetector;

import com.example.hallucinationdetector.factcheck.*;
import com.example.hallucinationdetector.factcheck.StructuredFactChecker.*;
import com.example.hallucinationdetector.llm.LLMClient;
import com.example.hallucinationdetector.verification.WikipediaClient;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Exercises full names, abbreviations, varied subjects and false/qualified claims. */
class DefinitionAndActionTest {
    private final FactChecker checker = new FactChecker();
    private static final String OS = "An operating system (OS) is system software that manages computer hardware and software resources and provides common services for computer programs.";

    private void check(String expected, String subject, String property, String value, boolean negated, String evidence) {
        var result = checker.verifyFact(new FactParser.Fact(subject, property, value, negated), "Test claim", List.of(evidence));
        assertEquals(expected, result.label(), () -> result.explanation + " " + new EvidenceExtractor().extract(evidence));
    }

    @Test void fullNameAndAbbreviationBothKeepTheirDefinition() {
        for (String subject : List.of("operating system", "os"))
            check("supported", subject, "is a", "system software", false, OS);
        String invented = "An instruction processing component (IPC) is a hardware module that executes instructions.";
        for (String subject : List.of("instruction processing component", "ipc"))
            check("supported", subject, "is a", "hardware module", false, invented);
    }

    @Test void abbreviationDefinitionsWorkInBothDirectionsWithinOneDocument() {
        String evidence = "An instruction processing component (IPC) performs processing. IPC is a hardware module.";
        check("supported", "instruction processing component", "is a", "hardware module", false, evidence);
        check("unsupported", "instruction processing component", "is a", "hardware module", false, "IPC is a hardware module.");
    }

    @Test void ambiguousAbbreviationsDoNotTransferCategoriesBetweenDifferentNames() {
        String evidence = "Abstract Binary Calculator (ABC) is a hardware module. Advanced Binary Circuit (ABC) performs processing.";
        check("unsupported", "advanced binary circuit", "is a", "hardware module", false, evidence);
        check("unsupported", "abc", "is a", "hardware module", false, evidence);
        check("supported", "abstract binary calculator", "is a", "hardware module", false, evidence);
    }

    @Test void explicitDefiningClauseYieldsTheNamedSubjectsAction() {
        for (String subject : List.of("operating system", "os"))
            check("supported", subject, "manages", "computer hardware and software resources", false, OS);
        check("supported", "instruction processing component", "executes", "instructions", false,
                "An instruction processing component (IPC) is a hardware module that executes instructions.");
        check("unsupported", "system software", "manages", "computer hardware and software resources", false, OS);
    }

    @Test void actionObjectsAreNotExclusiveAndExplicitNegationIsPreserved() {
        check("contradicted", "operating system", "manages", "computer hardware and software resources", true, OS);
        check("unsupported", "operating system", "manages", "network cables", false, OS);
        check("supported", "memory", "stores", "data", false, "Memory stores data.");
        check("contradicted", "memory", "stores", "data", true, "Memory stores data.");
        check("contradicted", "memory", "stores", "data", false, "Memory does not store data.");
        check("unsupported", "memory", "stores", "data", false, "Memory stores instructions.");
        assertEquals("supported", checker.verifyClaim("Memory stores data.", List.of("Memory stores data.")).label());
    }

    @Test void conditionalOrCompoundClaimsCannotBeCertifiedUsingJustOneObject() {
        var parser = new ActionFactParser();
        for (String text : List.of("Memory usually stores data.", "Memory stores only data.",
                "Memory stores all data.", "Memory stores data and executes instructions.",
                "Memory stores data if powered.", "Memory does not only store data."))
            assertTrue(parser.parseClaim(text).isEmpty(), text);
        check("unsupported", "memory", "stores", "data", false, "Memory stores data if powered.");
        check("unsupported", "memory", "stores", "data", false, "Memory is not a component that stores data.");
        check("unsupported", "memory", "stores", "data", false, "Memory may be a component that stores data.");
    }

    @Test void genericFunctionMetadataMustAgreeWithTheWholeDisplayedClaim() {
        var llm = mock(LLMClient.class);
        var wiki = mock(WikipediaClient.class);
        when(wiki.search("operating system")).thenReturn(List.of(new WikipediaClient.Passage("Operating system", OS, "https://en.wikipedia.org/wiki/Operating_system", 1)));
        var service = new HybridVerificationService(llm, wiki);
        when(llm.askLLM(anyString())).thenReturn(HybridVerificationServiceTest.response(
                "An operating system manages computer hardware and software resources.", "operating system", "function", "manage computer hardware and software resources", false));
        assertEquals("Supported", service.answer("What is an operating system?").claims().get(0).getLabel());
        when(llm.askLLM(anyString())).thenReturn(HybridVerificationServiceTest.response(
                "An operating system manages network cables.", "operating system", "function", "manage computer hardware and software resources", false));
        assertEquals("Insufficient evidence", service.answer("What is an operating system?").claims().get(0).getLabel());
        when(llm.askLLM(anyString())).thenReturn(HybridVerificationServiceTest.response(
                "An operating system does not manage computer hardware and software resources.", "operating system", "manages", "computer hardware and software resources", true));
        assertEquals("Contradicted", service.answer("What is an operating system?").claims().get(0).getLabel());
    }

    @Test void exactClassificationStillRejectsADifferentCategoryAsUnproven() {
        check("unsupported", "operating system", "is a", "application software", false, OS);
        check("contradicted", "operating system", "is a", "system software", true, OS);
    }
}
