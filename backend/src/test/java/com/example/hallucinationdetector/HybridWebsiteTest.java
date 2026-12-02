package com.example.hallucinationdetector;

import com.example.hallucinationdetector.llm.LLMClient;
import com.example.hallucinationdetector.model.AppUser;
import com.example.hallucinationdetector.repository.AppUserRepository;
import com.example.hallucinationdetector.verification.VerificationHistoryService;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Actual HTTP login, CSRF-protected submission and Thymeleaf rendering.
 * API and persistence edges are mocked: no paid request or user/query record is created.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"app.verification.engine=hybrid", "app.test-mode=false"})
class HybridWebsiteTest {
    @LocalServerPort int port;
    @Autowired PasswordEncoder encoder;
    @MockitoBean LLMClient llm;
    @MockitoBean AppUserRepository users;
    @MockitoBean VerificationHistoryService history;

    private String token(String html) {
        var matcher = Pattern.compile("<input[^>]*name=\"_csrf\"[^>]*value=\"([^\"]+)\"").matcher(html);
        assertTrue(matcher.find(), "A rendered form must include its CSRF token");
        return matcher.group(1);
    }

    private String encode(String text) { return URLEncoder.encode(text, StandardCharsets.UTF_8); }

    @Test void signedInUserGetsRenderedHybridResultsAndOwnerHistoryHandoff() throws Exception {
        var owner = new AppUser("hybrid-test", encoder.encode("test-only-password"), "USER");
        when(users.findByUsername("hybrid-test")).thenReturn(Optional.of(owner));
        when(history.save(anyString(), anyString(), eq(owner), anyList())).thenReturn(true);
        when(llm.askLLM(anyString())).thenReturn(HybridVerificationServiceTest.response(
                "Python was created by Guido van Rossum.", "Python", "creator", "Guido van Rossum", false));
        var client = HttpClient.newBuilder().cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL)).build();
        String base = "http://localhost:" + port;
        var login = client.send(HttpRequest.newBuilder(URI.create(base + "/login")).GET().build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, login.statusCode());
        String credentials = "username=hybrid-test&password=test-only-password&_csrf=" + encode(token(login.body()));
        var signedIn = client.send(HttpRequest.newBuilder(URI.create(base + "/login"))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(credentials)).build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(302, signedIn.statusCode());
        assertFalse(signedIn.headers().firstValue("Location").orElse("").contains("error"));
        var home = client.send(HttpRequest.newBuilder(URI.create(base + "/")).GET().build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, home.statusCode());
        var result = client.send(HttpRequest.newBuilder(URI.create(base + "/submit"))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString("question=" + encode("Who created Python?") + "&_csrf=" + encode(token(home.body()))))
                .build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, result.statusCode());
        assertTrue(result.body().contains("Guido van Rossum"));
        assertTrue(result.body().contains("Local reference"));
        assertTrue(result.body().contains("Hybrid verification"));
        assertTrue(result.body().contains("Support Rate (Resolved Claims)"));
        assertFalse(result.body().contains("Accuracy Score"));
        assertTrue(result.body().contains("https://docs.python.org/3/license.html"));
        verify(history).save(eq("Who created Python?"), eq("Python was created by Guido van Rossum."), eq(owner),
                argThat(claims -> claims.size() == 1 && "Supported".equals(claims.get(0).getLabel())));
    }
}
