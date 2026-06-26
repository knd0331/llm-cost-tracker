package com.tokenledger.auth;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

/**
 * POST /usage-events 전용 API 키 인증 필터.
 * X-Api-Key 헤더를 SHA-256 해시하여 api_key 테이블에서 조회한다.
 * 유효한 키면 SERVICE 권한으로 SecurityContext를 채운다.
 */
@Component
public class ApiKeyAuthenticationFilter extends OncePerRequestFilter {

    private static final String USAGE_EVENTS_PATH = "/usage-events";
    private static final String API_KEY_HEADER = "X-Api-Key";

    private final ApiKeyRepository apiKeyRepository;

    public ApiKeyAuthenticationFilter(ApiKeyRepository apiKeyRepository) {
        this.apiKeyRepository = apiKeyRepository;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        // /usage-events POST 요청에만 적용
        // getServletPath()가 비어있는 경우(MockMvc 환경) getRequestURI()로 폴백
        String path = request.getServletPath();
        if (path == null || path.isBlank()) {
            path = request.getRequestURI();
        }
        return !(USAGE_EVENTS_PATH.equals(path)
                && "POST".equalsIgnoreCase(request.getMethod()));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        String rawKey = request.getHeader(API_KEY_HEADER);
        if (rawKey == null || rawKey.isBlank()) {
            chain.doFilter(request, response);
            return;
        }

        String hash = sha256Hex(rawKey);
        Optional<ApiKey> apiKey = apiKeyRepository.findByKeyHashAndActiveTrue(hash);

        if (apiKey.isPresent()) {
            UsernamePasswordAuthenticationToken auth =
                    new UsernamePasswordAuthenticationToken(
                            "api-key:" + apiKey.get().getLabel(),
                            null,
                            List.of(new SimpleGrantedAuthority("ROLE_SERVICE"))
                    );
            // details 에 인증된 키 id 를 실어 컨트롤러가 귀속(attribution) 정보로 사용하게 한다.
            auth.setDetails(apiKey.get().getId());
            SecurityContextHolder.getContext().setAuthentication(auth);
        }

        chain.doFilter(request, response);
    }

    /** 원문 키를 SHA-256 16진수 문자열로 해시한다. */
    private String sha256Hex(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(bytes);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }
}
