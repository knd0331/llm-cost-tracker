package com.tokenledger.common;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * OpenAPI(Swagger) 문서 설정.
 *
 * <p>API 메타정보와 JWT Bearer 보안 스킴을 등록한다. 전역 SecurityRequirement 를 걸어
 * Swagger UI 우상단에 <b>Authorize</b> 버튼이 노출되도록 한다 — 로그인으로 받은 JWT 를
 * 한 번 입력하면 보호된 엔드포인트를 "Try it out" 으로 호출할 수 있다.
 * 엔드포인트별 설명은 컨트롤러 Javadoc 에서 자동 추출된다(therapi-runtime-javadoc).
 */
@Configuration
public class OpenApiConfig {

    /** Swagger UI Authorize 다이얼로그에 노출될 보안 스킴 이름 */
    private static final String BEARER_SCHEME = "bearer-jwt";

    @Bean
    public OpenAPI tokenLedgerOpenAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("TokenLedger API")
                        .description("""
                                LLM API 사용량·비용 추적 및 예산 알림 백엔드 API.

                                인증: `POST /auth/login` 으로 JWT 를 발급받아 우상단 **Authorize** 에 입력하세요.
                                수집 엔드포인트(`POST /usage-events`)는 JWT 가 아니라 `X-Api-Key` 헤더로 보호됩니다.""")
                        .version("v1"))
                .addSecurityItem(new SecurityRequirement().addList(BEARER_SCHEME))
                .components(new Components().addSecuritySchemes(BEARER_SCHEME,
                        new SecurityScheme()
                                .type(SecurityScheme.Type.HTTP)
                                .scheme("bearer")
                                .bearerFormat("JWT")
                                .description("`POST /auth/login` 응답의 token 값을 입력하세요."))
                        .addSecuritySchemes("api-key",
                                new SecurityScheme()
                                        .type(SecurityScheme.Type.APIKEY)
                                        .in(SecurityScheme.In.HEADER)
                                        .name("X-Api-Key")
                                        .description("수집 클라이언트용 API 키. POST /usage-events 전용.")));
    }
}
