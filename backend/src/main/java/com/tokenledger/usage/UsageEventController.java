package com.tokenledger.usage;

import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.OffsetDateTime;

/**
 * 사용량 이벤트 수집 REST 컨트롤러.
 * POST /usage-events — API 키(X-Api-Key) 인증으로 보호된다 (SecurityConfig).
 */
@RestController
@RequestMapping("/usage-events")
@Tag(name = "Usage Ingestion", description = "사용량 이벤트 수집/조회")
public class UsageEventController {

    private final UsageEventService usageEventService;

    public UsageEventController(UsageEventService usageEventService) {
        this.usageEventService = usageEventService;
    }

    /**
     * 사용량 이벤트를 수집한다.
     * 신규: 201 Created, 중복(동일 eventId): 200 OK.
     */
    @PostMapping
    @SecurityRequirement(name = "api-key")
    public ResponseEntity<UsageEventResponse> ingest(@Valid @RequestBody UsageEventRequest request) {
        // occurredAt 미래 시각 검증 (validator 대신 서비스 레이어 전 검증)
        if (request.occurredAt().isAfter(OffsetDateTime.now())) {
            throw new OccurredAtFutureException("occurredAt must not be in the future");
        }

        // 인증 필터가 details 에 실어둔 API 키 id 를 null-safe 하게 읽어 귀속 정보로 전달한다.
        var a = org.springframework.security.core.context.SecurityContextHolder
                .getContext().getAuthentication();
        Long apiKeyId = (a != null && a.getDetails() instanceof Long l) ? l : null;

        UsageEventService.IngestResult result = usageEventService.ingest(request, apiKeyId);
        UsageEventResponse response = UsageEventResponse.from(result.event());

        HttpStatus status = result.saved() ? HttpStatus.CREATED : HttpStatus.OK;
        return ResponseEntity.status(status).body(response);
    }
}
