package com.example.hallucinationdetector;

import com.example.hallucinationdetector.claim.ClaimExtractor;
import com.example.hallucinationdetector.controller.QuestionController;
import com.example.hallucinationdetector.factcheck.HybridVerificationService;
import com.example.hallucinationdetector.llm.LLMClient;
import com.example.hallucinationdetector.model.AppUser;
import com.example.hallucinationdetector.repository.AppUserRepository;
import com.example.hallucinationdetector.service.TestModeService;
import com.example.hallucinationdetector.verification.*;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.ui.ExtendedModelMap;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class QuestionControllerHybridTest {
    @Test void successfulHybridSubmissionUsesExistingSummaryAndOwnerHistoryFlow() {
        var users = mock(AppUserRepository.class);
        var history = mock(VerificationHistoryService.class);
        var hybrid = mock(HybridVerificationService.class);
        var llm = mock(LLMClient.class);
        var legacy = mock(ClaimVerifier.class);
        var owner = new AppUser("demo", "unused", "USER");
        when(users.findByUsername("demo")).thenReturn(Optional.of(owner));
        when(hybrid.isEnabled()).thenReturn(true);
        String answer = "An IPv4 address contains 32 bits.";
        var claims = List.of(new VerifiedClaim(answer, "Supported", "https://www.rfc-editor.org/rfc/rfc791", "Local reference", 0));
        when(hybrid.answer("Address size?")).thenReturn(new HybridVerificationService.Result(answer, claims));
        when(history.save("Address size?", answer, owner, claims)).thenReturn(true);
        var controller = new QuestionController(llm, new ClaimExtractor(), legacy, users, history, new TestModeService(false), hybrid);
        var model = new ExtendedModelMap();
        assertEquals("Html/results", controller.submit("Address size?", model,
                new UsernamePasswordAuthenticationToken("demo", "unused", List.of())));
        assertEquals(answer, model.get("answer"));
        assertEquals(claims, model.get("claims"));
        assertEquals(1, ((VerificationSummary) model.get("summary")).getSupported());
        verify(history).save("Address size?", answer, owner, claims);
        verifyNoInteractions(llm, legacy);
    }

    @Test void invalidHybridResponseDoesNotSaveOrSubstituteADemoAnswer() {
        var users = mock(AppUserRepository.class);
        var history = mock(VerificationHistoryService.class);
        var hybrid = mock(HybridVerificationService.class);
        when(users.findByUsername("demo")).thenReturn(Optional.of(new AppUser("demo", "unused", "USER")));
        when(hybrid.isEnabled()).thenReturn(true);
        when(hybrid.answer(anyString())).thenThrow(new IllegalArgumentException("Please retry the answer."));
        var controller = new QuestionController(mock(LLMClient.class), new ClaimExtractor(), mock(ClaimVerifier.class),
                users, history, new TestModeService(false), hybrid);
        var model = new ExtendedModelMap();
        assertEquals("Html/results", controller.submit("What is Java?", model,
                new UsernamePasswordAuthenticationToken("demo", "unused", List.of())));
        assertEquals("Please retry the answer.", model.get("answer"));
        assertEquals(List.of(), model.get("claims"));
        verifyNoInteractions(history);
    }
}
