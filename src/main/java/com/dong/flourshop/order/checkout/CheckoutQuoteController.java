package com.dong.flourshop.order.checkout;

import com.dong.flourshop.common.auth.AuthIdentity;
import com.dong.flourshop.common.checkout.PurchaseItems;
import com.dong.flourshop.common.result.Result;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
public class CheckoutQuoteController {
    private final CheckoutQuoteService quotes;

    public CheckoutQuoteController(CheckoutQuoteService quotes) {
        this.quotes = quotes;
    }

    @PostMapping(path = "/api/v1/checkout/quotes", consumes = "application/json")
    public ResponseEntity<Result<CheckoutQuote>> create(HttpServletRequest request,
                                                        @Valid @RequestBody QuoteRequest body) {
        long userId = AuthIdentity.requireUserId(request);
        long addressId = PurchaseItems.positiveId(body.addressId());
        var quote = quotes.create(userId, addressId, body.items());
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(Result.success(quote));
    }

    public record QuoteRequest(@NotBlank String addressId, @NotEmpty List<PurchaseItems.Item> items) { }
}
