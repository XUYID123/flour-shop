package com.dong.flourshop.order.seckill;

import com.dong.flourshop.common.auth.AuthIdentity;
import com.dong.flourshop.common.checkout.PurchaseItems;
import com.dong.flourshop.common.exception.BusinessException;
import com.dong.flourshop.common.exception.ErrorCode;
import com.dong.flourshop.common.result.Result;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.time.OffsetDateTime;

@RestController
public class SeckillController {
    private final SeckillService seckill;

    public SeckillController(SeckillService seckill) {
        this.seckill = seckill;
    }

    @PostMapping(path = "/api/v1/admin/seckill/campaigns", consumes = "application/json")
    public ResponseEntity<Result<SeckillService.CampaignView>> createCampaign(
            @Valid @RequestBody CreateCampaignRequest body) {
        var view = seckill.createCampaign(new SeckillService.CreateCampaignCommand(
                body.campaignId(), body.skuId(), body.seckillPriceFen(), body.totalQuota(),
                body.maxPerUser(), body.startsAt().toInstant(), body.endsAt().toInstant()));
        return ResponseEntity.created(URI.create("/api/v1/seckill/campaigns/" + view.campaignId()))
                .cacheControl(CacheControl.noStore())
                .body(Result.success(view));
    }

    @GetMapping("/api/v1/seckill/campaigns/{campaignId}")
    public ResponseEntity<Result<SeckillService.CampaignView>> getCampaign(
            @PathVariable("campaignId") String campaignId) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(Result.success(seckill.findCampaign(campaignId)));
    }

    @PostMapping(path = "/api/v1/seckill/orders", consumes = "application/json")
    public ResponseEntity<Result<SeckillService.RequestView>> submit(
            HttpServletRequest request,
            @RequestHeader(name = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody SubmitRequest body) {
        if (key == null || !key.matches("[A-Za-z0-9._:-]{16,128}")) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "需要一个有效的 Idempotency-Key 请求头");
        }
        long userId = AuthIdentity.requireUserId(request);
        long addressId = PurchaseItems.positiveId(body.addressId());
        var result = seckill.submit(userId, key, body.campaignId(), addressId, body.quantity());
        var response = result.created()
                ? ResponseEntity.accepted().location(URI.create("/api/v1/seckill/requests/" + result.data().requestId()))
                : ResponseEntity.ok();
        return response.cacheControl(CacheControl.noStore()).body(Result.success(result.data()));
    }

    @GetMapping("/api/v1/seckill/requests/{requestId}")
    public ResponseEntity<Result<SeckillService.RequestView>> getRequest(
            HttpServletRequest request,
            @PathVariable("requestId") String requestId) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(Result.success(seckill.findRequest(AuthIdentity.requireUserId(request), requestId)));
    }

    public record CreateCampaignRequest(String campaignId, @NotBlank String skuId,
                                        @Min(0) long seckillPriceFen,
                                        @Min(1) int totalQuota,
                                        @Min(1) @Max(100) int maxPerUser,
                                        @NotNull OffsetDateTime startsAt,
                                        @NotNull OffsetDateTime endsAt) { }

    public record SubmitRequest(@NotBlank String campaignId, @NotBlank String addressId,
                                @Min(1) @Max(100) int quantity) { }
}
