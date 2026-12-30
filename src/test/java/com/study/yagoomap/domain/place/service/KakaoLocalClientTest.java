package com.study.yagoomap.domain.place.service;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class KakaoLocalClientTest {

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void searchesByAddressAndReadsCoordinatesFromDocuments(boolean hasResult) throws Exception {
        String address = "인천 미추홀구 매소홀로 618 & 1층";
        String path = "/v2/local/search/address.json";
        String response = hasResult
                ? """
                  {"documents":[{"x":"126.693","y":"37.435","address_name":"인천 미추홀구"}]}
                  """
                : """
                  {"documents":[]}
                  """;
        var requestedUri = new AtomicReference<URI>();
        var authorization = new AtomicReference<String>();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(path, exchange -> {
            requestedUri.set(exchange.getRequestURI());
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            byte[] body = response.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json;charset=UTF-8");
            exchange.sendResponseHeaders(200, body.length);
            try (var output = exchange.getResponseBody()) {
                output.write(body);
            }
        });
        server.start();
        try {
            String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
            var client = new KakaoLocalClient(new KakaoLocalProperties(baseUrl, "test-key"));

            var coordinates = client.searchAddress(address);

            assertThat(requestedUri.get().getPath()).isEqualTo(path);
            assertThat(requestedUri.get().getQuery()).isEqualTo("query=" + address + "&size=1");
            assertThat(requestedUri.get().getRawQuery()).contains("%26");
            assertThat(authorization.get()).isEqualTo("KakaoAK test-key");
            if (hasResult) {
                assertThat(coordinates).contains(new KakaoLocalClient.KakaoAddressDocument(37.435, 126.693));
            } else {
                assertThat(coordinates).isEmpty();
            }
        } finally {
            server.stop(0);
        }
    }
}
