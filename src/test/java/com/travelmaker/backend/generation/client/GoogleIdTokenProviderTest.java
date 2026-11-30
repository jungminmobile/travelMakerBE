package com.travelmaker.backend.generation.client;

import com.google.auth.oauth2.GoogleCredentials;
import com.google.auth.oauth2.IdToken;
import com.google.auth.oauth2.IdTokenProvider;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

class GoogleIdTokenProviderTest {

    @Test
    @DisplayName("targetAudience URL의 끝 슬래시와 경로를 제거해 서비스 origin으로 정규화한다")
    void normalizesAudienceToServiceOrigin() {
        assertThat(GoogleIdTokenProvider.normalizeAudience("https://travel-maker-ai-iyz3t33kda-du.a.run.app/"))
                .isEqualTo("https://travel-maker-ai-iyz3t33kda-du.a.run.app");
        assertThat(GoogleIdTokenProvider.normalizeAudience("  https://travel-maker-ai-iyz3t33kda-du.a.run.app/itineraries?foo=bar  "))
                .isEqualTo("https://travel-maker-ai-iyz3t33kda-du.a.run.app");
        assertThat(GoogleIdTokenProvider.normalizeAudience("https://localhost:8443/api/"))
                .isEqualTo("https://localhost:8443");
    }

    @Test
    @DisplayName("IdTokenProvider를 지원하는 ADC에서 ID 토큰을 발급하고 만료 전까지 캐시한다")
    void issuesAndCachesIdTokenForNormalizedAudience() throws IOException {
        String rawJwt = buildJwt(Instant.now().plusSeconds(3600));
        IdToken idToken = IdToken.create(rawJwt);

        GoogleCredentials adc = mock(GoogleCredentials.class, withSettings().extraInterfaces(IdTokenProvider.class));
        IdTokenProvider idTokenProvider = (IdTokenProvider) adc;
        when(idTokenProvider.idTokenWithAudience(eq("https://travel-maker-ai-iyz3t33kda-du.a.run.app"), nullable(List.class)))
                .thenReturn(idToken);

        AtomicInteger supplierCalls = new AtomicInteger();
        GoogleIdTokenProvider provider = new GoogleIdTokenProvider(
                "https://travel-maker-ai-iyz3t33kda-du.a.run.app/",
                () -> {
                    supplierCalls.incrementAndGet();
                    return adc;
                }
        );

        assertThat(provider.getBearerToken()).contains(rawJwt);
        assertThat(provider.getBearerToken()).contains(rawJwt);

        assertThat(supplierCalls.get()).isEqualTo(1);
        verify(idTokenProvider, times(1))
                .idTokenWithAudience(eq("https://travel-maker-ai-iyz3t33kda-du.a.run.app"), nullable(List.class));
    }

    @Test
    @DisplayName("ADC가 IdTokenProvider를 구현하지 않으면 AI_AUTH_ERROR(retryable=false)를 발생시킨다")
    void throwsAiAuthErrorWhenCredentialsDoNotSupportIdToken() {
        GoogleCredentials unsupported = mock(GoogleCredentials.class);
        GoogleIdTokenProvider provider = new GoogleIdTokenProvider(
                "https://travel-maker-ai-iyz3t33kda-du.a.run.app",
                () -> unsupported
        );

        assertThatThrownBy(provider::getBearerToken)
                .isInstanceOf(AiServerException.class)
                .satisfies(ex -> {
                    AiServerException aiEx = (AiServerException) ex;
                    assertThat(aiEx.getErrorCode()).isEqualTo("AI_AUTH_ERROR");
                    assertThat(aiEx.isRetryable()).isFalse();
                });
    }

    @Test
    @DisplayName("ADC 로드 중 IOException이 발생하면 AI_AUTH_ERROR(retryable=false)로 변환한다")
    void wrapsIoExceptionInAiAuthError() {
        GoogleIdTokenProvider provider = new GoogleIdTokenProvider(
                "https://travel-maker-ai-iyz3t33kda-du.a.run.app",
                () -> {
                    throw new IOException("ADC not found");
                }
        );

        assertThatThrownBy(provider::getBearerToken)
                .isInstanceOf(AiServerException.class)
                .satisfies(ex -> {
                    AiServerException aiEx = (AiServerException) ex;
                    assertThat(aiEx.getErrorCode()).isEqualTo("AI_AUTH_ERROR");
                    assertThat(aiEx.isRetryable()).isFalse();
                });
    }

    private static String buildJwt(Instant expiresAt) {
        Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();
        String header = encoder.encodeToString("{\"alg\":\"RS256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));
        String payloadJson = "{\"sub\":\"travel-maker-backend\",\"exp\":" + expiresAt.getEpochSecond() + "}";
        String payload = encoder.encodeToString(payloadJson.getBytes(StandardCharsets.UTF_8));
        String signature = encoder.encodeToString("test-signature".getBytes(StandardCharsets.UTF_8));
        return String.join(".", List.of(header, payload, signature));
    }
}
