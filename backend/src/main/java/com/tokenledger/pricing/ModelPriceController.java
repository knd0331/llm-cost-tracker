package com.tokenledger.pricing;

import com.tokenledger.common.ApiErrorResponses;
import com.tokenledger.common.GlobalExceptionHandler;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * 모델 단가 카탈로그 REST 컨트롤러.
 * GET /model-prices               — VIEWER 이상 조회 (인증 필요)
 * POST /model-prices              — ADMIN 전용 등록
 * PUT /model-prices/{provider}/{model} — ADMIN 전용 멱등 단가 설정
 */
@RestController
@RequestMapping("/model-prices")
@Tag(name = "Model Prices", description = "모델 단가")
public class ModelPriceController {

    private final ModelPriceRepository modelPriceRepository;
    private final ModelPriceSyncService modelPriceSyncService;
    private final ModelPriceOverrideService modelPriceOverrideService;

    public ModelPriceController(ModelPriceRepository modelPriceRepository,
                                ModelPriceSyncService modelPriceSyncService,
                                ModelPriceOverrideService modelPriceOverrideService) {
        this.modelPriceRepository = modelPriceRepository;
        this.modelPriceSyncService = modelPriceSyncService;
        this.modelPriceOverrideService = modelPriceOverrideService;
    }

    /** 단가 등록 요청 DTO */
    public record ModelPriceRequest(
            @NotBlank String provider,
            @NotBlank String model,
            @NotNull @DecimalMin("0.0") BigDecimal inputPricePer1k,
            @NotNull @DecimalMin("0.0") BigDecimal outputPricePer1k,
            String currency,
            @NotNull OffsetDateTime effectiveFrom
    ) {}

    /**
     * 단가 덮어쓰기(PUT) 요청 DTO.
     * provider·model 은 경로 변수로 전달되므로 본문에는 단가만 포함한다.
     */
    public record ModelPriceOverrideRequest(
            @NotNull @DecimalMin("0.0") BigDecimal inputPricePer1k,
            @NotNull @DecimalMin("0.0") BigDecimal outputPricePer1k
    ) {}

    /** 단가 응답 DTO */
    public record ModelPriceResponse(
            Long id,
            String provider,
            String model,
            BigDecimal inputPricePer1k,
            BigDecimal outputPricePer1k,
            String currency,
            OffsetDateTime effectiveFrom,
            OffsetDateTime createdAt
    ) {
        static ModelPriceResponse from(ModelPrice mp) {
            return new ModelPriceResponse(
                    mp.getId(), mp.getProvider(), mp.getModel(),
                    mp.getInputPricePer1k(), mp.getOutputPricePer1k(),
                    mp.getCurrency(), mp.getEffectiveFrom(), mp.getCreatedAt()
            );
        }
    }

    /** 모델별 현재(최신) 단가 목록을 반환한다 (VIEWER 이상). 동기화로 쌓인 과거 이력 행은 제외된다. */
    @GetMapping
    @ApiErrorResponses
    public ResponseEntity<List<ModelPriceResponse>> findAll() {
        List<ModelPriceResponse> list = modelPriceRepository.findLatestPerModel().stream()
                .map(ModelPriceResponse::from)
                .toList();
        return ResponseEntity.ok(list);
    }

    /** 새 단가를 등록한다 (ADMIN 전용). */
    @PostMapping
    @ApiErrorResponses
    @ApiResponse(responseCode = "409", description = "중복(이미 존재)",
            content = @Content(schema = @Schema(implementation = GlobalExceptionHandler.ErrorResponse.class)))
    public ResponseEntity<ModelPriceResponse> create(@Valid @RequestBody ModelPriceRequest req) {
        String currency = req.currency() != null ? req.currency() : "USD";
        ModelPrice price = new ModelPrice(
                req.provider(), req.model(),
                req.inputPricePer1k(), req.outputPricePer1k(),
                currency, req.effectiveFrom()
        );
        ModelPrice saved = modelPriceRepository.save(price);
        return ResponseEntity.status(201).body(ModelPriceResponse.from(saved));
    }

    /**
     * 지정 모델의 현재 단가를 설정 또는 교체한다 (ADMIN 전용, 멱등).
     *
     * <p>같은 날(UTC 기준) 반복 호출해도 단가 행 하나로 수렴한다.
     * 다른 날 호출하면 새 이력 행이 추가되어 가격 이력이 보존된다.</p>
     */
    @PutMapping("/{provider}/{model}")
    @ApiErrorResponses
    public ResponseEntity<ModelPriceResponse> override(
            @PathVariable String provider,
            @PathVariable String model,
            @Valid @RequestBody ModelPriceOverrideRequest req) {
        ModelPrice price = modelPriceOverrideService.upsertCurrentPrice(
                provider, model, req.inputPricePer1k(), req.outputPricePer1k());
        return ResponseEntity.ok(ModelPriceResponse.from(price));
    }

    /**
     * 외부 카탈로그(LiteLLM)에서 최신 모델 단가를 가져와 동기화한다 (ADMIN 전용).
     * 토큰당 단가를 1,000 토큰당 단가로 변환하고, 변경된 모델만 새 단가 행으로 추가한다.
     */
    @PostMapping("/sync")
    @ApiErrorResponses
    public ResponseEntity<ModelPriceSyncService.SyncResult> sync() {
        return ResponseEntity.ok(modelPriceSyncService.syncFromSource());
    }
}
