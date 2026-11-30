package com.travelmaker.backend.generation.client;

import java.util.Optional;

/**
 * AI 서버 HTTP 호출 시 사용할 인증 Bearer 토큰 공급자.
 */
@FunctionalInterface
public interface AiAuthTokenProvider {

    Optional<String> getBearerToken();

    static AiAuthTokenProvider noop() {
        return Optional::empty;
    }
}
