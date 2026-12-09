package com.fraudarena;

import org.json.JSONException;
import org.junit.jupiter.api.Test;
import org.skyscreamer.jsonassert.JSONAssert;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.RestClient;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FraudArenaApplicationTests extends HttpIntegrationTest {

    @Test
    void healthEndpointReportsUp() throws JSONException {
        var response = RestClient.create("http://localhost:" + port)
                .get()
                .uri("/api/health")
                .retrieve()
                .toEntity(String.class);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        JSONAssert.assertEquals("{\"status\":\"UP\"}", response.getBody(), true);
    }
}
