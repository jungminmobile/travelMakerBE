package com.travelmaker.backend.generation.client;

import com.google.auth.oauth2.GoogleCredentials;
import com.google.auth.oauth2.IdToken;
import com.google.auth.oauth2.IdTokenCredentials;
import com.google.auth.oauth2.IdTokenProvider;

import java.io.IOException;
import java.net.URI;
import java.util.Objects;
import java.util.Optional;

/**
 * 비공개 Cloud Run AI 서버 호출용 GCP OIDC ID 토큰 공급자.
 *
 * <p>ADC({@link GoogleCredentials#getApplicationDefault()})를 첫 토큰 요청 시 지연 로드하며,
 * {@link IdTokenCredentials}를 재사용해 만료 전까지 캐시하고 만료 시 자동 갱신한다.</p>
 */
public class GoogleIdTokenProvider implements AiAuthTokenProvider {

    @FunctionalInterface
    interface CredentialsSupplier {
        GoogleCredentials get() throws IOException;
    }

    private final String targetAudience;
    private final CredentialsSupplier credentialsSupplier;
    private final Object lock = new Object();
    private volatile IdTokenCredentials idTokenCredentials;

    public GoogleIdTokenProvider(String targetAudience) {
        this(targetAudience, GoogleCredentials::getApplicationDefault);
    }

    GoogleIdTokenProvider(String targetAudience, CredentialsSupplier credentialsSupplier) {
        this.targetAudience = normalizeAudience(targetAudience);
        this.credentialsSupplier = Objects.requireNonNull(credentialsSupplier, "credentialsSupplier must not be null");
    }

    @Override
    public Optional<String> getBearerToken() {
        try {
            IdTokenCredentials credentials = getOrCreateCredentials();
            credentials.refreshIfExpired();
            IdToken idToken = credentials.getIdToken();
            if (idToken == null || idToken.getTokenValue() == null || idToken.getTokenValue().isBlank()) {
                throw new AiServerException(
                        0,
                        "AI_AUTH_ERROR",
                        false,
                        "AI 서버 인증용 ID 토큰을 발급받지 못했습니다."
                );
            }
            return Optional.of(idToken.getTokenValue());
        } catch (AiServerException ex) {
            throw ex;
        } catch (IOException ex) {
            throw new AiServerException(
                    0,
                    "AI_AUTH_ERROR",
                    false,
                    "AI 서버 인증용 ID 토큰 발급에 실패했습니다.",
                    ex
            );
        } catch (RuntimeException ex) {
            throw new AiServerException(
                    0,
                    "AI_AUTH_ERROR",
                    false,
                    "AI 서버 인증용 ID 토큰 발급에 실패했습니다.",
                    ex
            );
        }
    }

    private IdTokenCredentials getOrCreateCredentials() throws IOException {
        IdTokenCredentials current = this.idTokenCredentials;
        if (current != null) {
            return current;
        }
        synchronized (lock) {
            if (this.idTokenCredentials != null) {
                return this.idTokenCredentials;
            }
            GoogleCredentials baseCredentials = credentialsSupplier.get();
            if (!(baseCredentials instanceof IdTokenProvider idTokenProvider)) {
                throw new AiServerException(
                        0,
                        "AI_AUTH_ERROR",
                        false,
                        "현재 GCP ADC 자격 증명이 Cloud Run ID 토큰 발급을 지원하지 않습니다."
                );
            }
            IdTokenCredentials created = IdTokenCredentials.newBuilder()
                    .setIdTokenProvider(idTokenProvider)
                    .setTargetAudience(targetAudience)
                    .build();
            this.idTokenCredentials = created;
            return created;
        }
    }

    static String normalizeAudience(String rawAudience) {
        if (rawAudience == null || rawAudience.isBlank()) {
            throw new IllegalArgumentException("AI 서버 ID 토큰 audience(baseUrl)가 비어 있습니다.");
        }
        String trimmed = rawAudience.trim();
        try {
            URI uri = URI.create(trimmed);
            if (uri.getScheme() != null && uri.getHost() != null) {
                StringBuilder origin = new StringBuilder()
                        .append(uri.getScheme())
                        .append("://")
                        .append(uri.getHost());
                if (uri.getPort() != -1) {
                    origin.append(':').append(uri.getPort());
                }
                return origin.toString();
            }
        } catch (IllegalArgumentException ignored) {
            // URI 형식이 아닌 커스텀 audience 문자열은 끝 슬래시만 정리한다.
        }
        return trimmed.replaceAll("/+$", "");
    }
}
