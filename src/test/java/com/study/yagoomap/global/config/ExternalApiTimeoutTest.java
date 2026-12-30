package com.study.yagoomap.global.config;

import com.study.yagoomap.domain.incheon.controller.IncheonDataController;
import com.study.yagoomap.domain.place.service.KakaoLocalClient;
import com.study.yagoomap.domain.place.service.KakaoLocalProperties;
import com.study.yagoomap.domain.place.service.NaverImageClient;
import com.study.yagoomap.domain.place.service.NaverImageProperties;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class ExternalApiTimeoutTest {

    @ParameterizedTest
    @MethodSource("clients")
    void configuresConnectAndReadTimeouts(Object client) {
        Object restClient = ReflectionTestUtils.getField(client, "restClient");
        Object factory = ReflectionTestUtils.getField(restClient, "clientRequestFactory");

        assertThat(factory).isInstanceOf(SimpleClientHttpRequestFactory.class);
        assertThat(ReflectionTestUtils.getField(factory, "connectTimeout")).isEqualTo(5_000);
        assertThat(ReflectionTestUtils.getField(factory, "readTimeout")).isEqualTo(8_000);
    }

    private static Stream<Object> clients() {
        return Stream.of(
                new KakaoLocalClient(new KakaoLocalProperties("http://localhost", "")),
                new NaverImageClient(new NaverImageProperties("http://localhost", "", "")),
                new IncheonDataController("")
        );
    }
}
