package com.example.hallucinationdetector.verification;

import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Retrieval behavior tested with simulated HTTP responses, never live network requests. */
class WikipediaClientTest {
    @SuppressWarnings("unchecked")
    @Test void equivalentQueriesReuseSuccessfulRetrieval() throws Exception {
        HttpClient http = mock(HttpClient.class);
        HttpResponse<String> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(200);
        when(response.body()).thenReturn("""
                {"query":{"pages":{"1":{"title":"IPv4","extract":"IPv4 uses 32-bit addresses.","index":1}}}}
                """);
        when(http.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(response);
        var client = new WikipediaClient(http);
        assertEquals(1, client.search("How many bits are in an IPv4 address?").size());
        assertEquals(1, client.search("An IPv4 address contains 64 bits.").size());
        verify(http, times(1)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
    }

    @SuppressWarnings("unchecked")
    @Test void rateLimitStopsFurtherRequestsWithoutPretendingToHaveEvidence() throws Exception {
        HttpClient http = mock(HttpClient.class);
        HttpResponse<String> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(429);
        when(response.headers()).thenReturn(HttpHeaders.of(Map.of("Retry-After", List.of("120")), (a, b) -> true));
        when(http.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(response);
        var client = new WikipediaClient(http);
        assertTrue(client.search("IPv4").isEmpty());
        assertTrue(client.search("Binary search").isEmpty());
        verify(http, times(1)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
    }

    @SuppressWarnings("unchecked")
    @Test void addressQuestionsSearchTheDedicatedAddressTopic() throws Exception {
        HttpClient http = mock(HttpClient.class);
        HttpResponse<String> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(200);
        when(response.body()).thenReturn("{\"query\":{\"pages\":{}}}");
        when(http.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(response);
        new WikipediaClient(http).search("How long is an IPv6 address?");
        var request = org.mockito.ArgumentCaptor.forClass(HttpRequest.class);
        verify(http).send(request.capture(), any(HttpResponse.BodyHandler.class));
        assertTrue(java.net.URLDecoder.decode(request.getValue().uri().getRawQuery(),
                java.nio.charset.StandardCharsets.UTF_8).contains("gsrsearch=IPv6 address"));
    }
}
