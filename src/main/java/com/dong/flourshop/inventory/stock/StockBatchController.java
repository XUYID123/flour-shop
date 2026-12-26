package com.dong.flourshop.inventory.stock;

import com.dong.flourshop.common.auth.AuthIdentity;
import com.dong.flourshop.common.exception.BusinessException;
import com.dong.flourshop.common.exception.ErrorCode;
import com.dong.flourshop.common.result.Result;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.util.regex.Pattern;

/**
 * 后台批次入库接口（需 inventory:write 权限）；操作人取自验签后的 AuthIdentity。
 */
@RestController
public class StockBatchController {
    private static final Pattern REQUEST_KEY = Pattern.compile("[A-Za-z0-9._:-]{16,128}");
    private final StockBatchService service;

    public StockBatchController(StockBatchService service) {
        this.service = service;
    }

    @PostMapping(path = "/api/v1/admin/inventory/batches", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Result<StockBatch>> create(HttpServletRequest request,
                                                     @RequestHeader HttpHeaders headers,
                                                     @Valid @RequestBody StockBatchInput input) {
        long actorId = AuthIdentity.requireUserId(request);
        var keys = headers.get("Idempotency-Key");
        if (keys == null || keys.size() != 1 || !REQUEST_KEY.matcher(keys.get(0)).matches()) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "需要一个有效的 Idempotency-Key 请求头");
        }
        var receipt = service.receive(actorId, keys.get(0), input);
        return ResponseEntity.status(receipt.replayed() ? HttpStatus.OK : HttpStatus.CREATED)
                .body(Result.success(receipt.batch()));
    }
}
