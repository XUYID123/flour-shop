package com.dong.flourshop.order.checkout;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;

@Repository
public class CheckoutQuoteStore {
    private final JdbcClient jdbc;

    public CheckoutQuoteStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    void insert(long userId, long addressId, CheckoutQuote quote, String addressSnapshot, String itemSnapshot) {
        jdbc.sql("""
                INSERT INTO checkout_quote(quote_id, user_id, address_id, address_snapshot, item_snapshot,
                    currency, goods_amount_fen, freight_amount_fen, payable_amount_fen, total_weight_gram,
                    price_hash, freight_rule_version, expires_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """)
                .params(quote.quoteId(), userId, addressId, addressSnapshot, itemSnapshot,
                        quote.currency(), quote.goodsAmountFen(), quote.freightAmountFen(),
                        quote.payableAmountFen(), quote.totalWeightGram(), quote.quoteVersion(),
                        quote.freightRuleVersion(), Timestamp.from(quote.expiresAt().toInstant()))
                .update();
    }
}
