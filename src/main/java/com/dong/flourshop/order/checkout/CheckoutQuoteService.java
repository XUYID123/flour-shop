package com.dong.flourshop.order.checkout;

import com.dong.flourshop.common.auth.CustomerTierProvider;
import com.dong.flourshop.common.checkout.ProductQuote;
import com.dong.flourshop.common.checkout.PurchaseItems;
import com.dong.flourshop.common.exception.BusinessException;
import com.dong.flourshop.common.exception.ErrorCode;
import com.dong.flourshop.common.logging.BizLog;
import com.dong.flourshop.product.service.ProductQueryService;
import com.dong.flourshop.user.service.AddressService;
import com.dong.flourshop.user.vo.AddressVO;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.RecoverableDataAccessException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.SortedMap;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 结算报价服务：在单体内直接调用 user.AddressService 与 product.ProductQueryService，
 * 无需 Feign/内部 JWT，确定性业务错误（地址不存在/超区/商品下架/超重）直接抛出。
 */
@Service
public class CheckoutQuoteService {
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Shanghai");
    private static final Duration VALIDITY = Duration.ofMinutes(5);
    private static final String FREIGHT_RULE = "FREIGHT_V1";
    private static final long MAX_WEIGHT = 500_000L;
    private static final long MAX_AMOUNT = 1_000_000_000L;

    private final AddressService addressService;
    private final ProductQueryService productQuery;
    private final CheckoutQuoteStore store;
    private final CustomerTierProvider tierProvider;
    private final Set<String> regions;
    private final ObjectMapper json;

    public CheckoutQuoteService(AddressService addressService,
                                ProductQueryService productQuery,
                                CheckoutQuoteStore store,
                                ObjectMapper json,
                                @Value("${flour.trade.checkout-region-codes:310115}") String regionCodesCsv) {
        this(addressService, productQuery, store, (CustomerTierProvider) null, json, regionCodesCsv);
    }

    @Autowired
    public CheckoutQuoteService(AddressService addressService,
                                ProductQueryService productQuery,
                                CheckoutQuoteStore store,
                                ObjectProvider<CustomerTierProvider> tierProvider,
                                ObjectMapper json,
                                @Value("${flour.trade.checkout-region-codes:310115}") String regionCodesCsv) {
        this(addressService, productQuery, store,
                tierProvider == null ? null : tierProvider.getIfAvailable(), json, regionCodesCsv);
    }

    public CheckoutQuoteService(AddressService addressService,
                                ProductQueryService productQuery,
                                CheckoutQuoteStore store,
                                CustomerTierProvider tierProvider,
                                ObjectMapper json,
                                String regionCodesCsv) {
        Set<String> parsed = Arrays.stream(regionCodesCsv.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
        if (parsed.isEmpty() || parsed.stream().anyMatch(code -> !code.matches("[0-9]{6}"))) {
            throw new IllegalArgumentException("Checkout regions must be valid 6-digit district codes");
        }
        this.addressService = addressService;
        this.productQuery = productQuery;
        this.store = store;
        this.tierProvider = tierProvider;
        this.json = json;
        this.regions = parsed;
    }

    @BizLog(action = "CHECKOUT_QUOTE_CREATE", bizId = "#result.quoteId")
    public CheckoutQuote create(long userId, long addressId, List<PurchaseItems.Item> requested) {
        var basis = readBasis(userId, addressId, requested);
        List<QuotedItem> items = basis.items();
        var lines = new ArrayList<CheckoutQuote.Line>(items.size());
        long weight = 0;
        long goods = 0;
        for (var item : items) {
            var product = item.product();
            long amount = product.unitPriceFen() * item.quantity();
            weight += product.weightGram() * item.quantity();
            goods += amount;
            lines.add(new CheckoutQuote.Line(product.skuId(), product.productName(), product.specName(),
                    product.unitPriceFen(), item.quantity(), product.weightGram(), amount));
        }
        if (weight > MAX_WEIGHT) {
            throw new BusinessException(ErrorCode.WEIGHT_LIMIT_EXCEEDED);
        }
        long freight = calculateFreightFen(weight);
        long payable = goods + freight;
        if (payable > MAX_AMOUNT) {
            throw new BusinessException(ErrorCode.ORDER_AMOUNT_LIMIT_EXCEEDED);
        }

        String version = sha256(snapshot(basis));
        var expiresAt = OffsetDateTime.ofInstant(
                Instant.now().truncatedTo(ChronoUnit.MILLIS).plus(VALIDITY), BUSINESS_ZONE);
        var quote = new CheckoutQuote(UUID.randomUUID().toString(), version, "CNY", List.copyOf(lines),
                goods, freight, payable, weight, FREIGHT_RULE, expiresAt);
        try {
            store.insert(userId, addressId, quote, snapshot(basis.address()), snapshot(items));
        } catch (TransientDataAccessException | DataAccessResourceFailureException
                 | RecoverableDataAccessException unavailable) {
            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE, unavailable);
        }
        return quote;
    }

    public String currentVersion(long userId, long addressId, List<PurchaseItems.Item> items) {
        return sha256(snapshot(readBasis(userId, addressId, items)));
    }

    public ResolvedOrderBasis resolveOrderBasis(long userId, long addressId, List<PurchaseItems.Item> requested) {
        var basis = readBasis(userId, addressId, requested);
        return new ResolvedOrderBasis(
                snapshot(basis.address()),
                basis.items().stream().map(i -> new ResolvedItem(i.product(), i.quantity())).toList(),
                FREIGHT_RULE);
    }

    public static long calculateFreightFen(long weightGram) {
        return 1000L + ((Math.max(0L, weightGram - 20_000L) + 9_999L) / 10_000L) * 500L;
    }

    private QuoteBasis readBasis(long userId, long addressId, List<PurchaseItems.Item> requested) {
        SortedMap<Long, Integer> quantities = PurchaseItems.validated(requested);
        AddressVO addressVo = addressService.findForOrder(userId, addressId);
        if (!regions.contains(addressVo.regionCode())) {
            throw new BusinessException(ErrorCode.DELIVERY_UNSUPPORTED);
        }
        var address = new AddressSnapshot(addressVo.receiver(), addressVo.phone(),
                addressVo.regionCode(), addressVo.detail());
        String tier = tierProvider == null ? null : CustomerTierProvider.normalize(tierProvider.resolveTier(userId));
        var lines = lookupProducts(quantities, tier);
        return new QuoteBasis(userId, addressId, address, lines, FREIGHT_RULE);
    }

    private List<QuotedItem> lookupProducts(SortedMap<Long, Integer> quantities, String tier) {
        List<PurchaseItems.Item> request = quantities.entrySet().stream()
                .map(line -> new PurchaseItems.Item(line.getKey().toString(), line.getValue()))
                .toList();
        ProductQuote response = tier == null ? productQuery.quote(request) : productQuery.quote(request, tier);
        if (response == null || response.lines() == null || response.lines().size() != quantities.size()) {
            throw new BusinessException(ErrorCode.PRODUCT_UNAVAILABLE);
        }
        var bySku = new HashMap<String, ProductQuote.Line>();
        for (var line : response.lines()) {
            if (!validProduct(line) || bySku.putIfAbsent(line.skuId(), line) != null) {
                throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);
            }
        }
        var result = new ArrayList<QuotedItem>(request.size());
        for (var item : request) {
            var product = bySku.get(item.skuId());
            if (product == null) {
                throw new BusinessException(ErrorCode.PRODUCT_UNAVAILABLE);
            }
            result.add(new QuotedItem(product, item.quantity()));
        }
        return List.copyOf(result);
    }

    private static boolean validProduct(ProductQuote.Line line) {
        return line != null && line.skuId() != null && text(line.productId(), 19)
                && text(line.productName(), 100) && text(line.specName(), 100)
                && line.weightGram() != null && line.weightGram() >= 100 && line.weightGram() <= MAX_WEIGHT
                && line.unitPriceFen() != null && line.unitPriceFen() >= 0 && line.unitPriceFen() <= MAX_AMOUNT
                && line.productVersion() != null && line.productVersion() > 0
                && line.skuVersion() != null && line.skuVersion() > 0;
    }

    private static boolean text(String value, int maxLength) {
        return value != null && !value.isBlank() && value.length() <= maxLength;
    }

    private String snapshot(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException invalid) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR);
        }
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable");
        }
    }

    public record ResolvedItem(ProductQuote.Line product, int quantity) { }

    public record ResolvedOrderBasis(String addressSnapshotJson, List<ResolvedItem> items, String freightRule) { }

    private record AddressSnapshot(String receiver, String phone, String regionCode, String detail) { }

    private record QuotedItem(ProductQuote.Line product, int quantity) { }

    private record QuoteBasis(long userId, long addressId, AddressSnapshot address,
                              List<QuotedItem> items, String freightRule) { }
}
