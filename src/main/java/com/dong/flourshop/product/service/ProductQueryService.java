package com.dong.flourshop.product.service;

import com.dong.flourshop.common.auth.CustomerTierProvider;
import com.dong.flourshop.common.checkout.ProductQuote;
import com.dong.flourshop.common.checkout.PurchaseItems;
import com.dong.flourshop.common.exception.BusinessException;
import com.dong.flourshop.common.exception.ErrorCode;
import com.dong.flourshop.common.logging.BizLog;
import com.dong.flourshop.product.cache.ProductDetailCache;
import com.dong.flourshop.product.dto.ProductListQuery;
import com.dong.flourshop.product.mapper.ProductMapper;
import com.dong.flourshop.product.mapper.SkuMapper;
import com.dong.flourshop.product.vo.CartSkuVO;
import com.dong.flourshop.product.vo.ProductCreatedVO;
import com.dong.flourshop.product.vo.ProductPageVO;
import com.dong.flourshop.product.vo.ProductSummaryVO;
import com.dong.flourshop.product.vo.SkuCreatedVO;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.RecoverableDataAccessException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;

/**
 * 商品公开查询与跨域只读端口：
 * - cartMetadata 供 cart 域获取实时价格与可售性；
 * - quote 供 order 域校验结算报价（含客户等级专属价）与 500kg 总重限制；
 * - detail 按客户等级物理隔离 Redis 缓存，支持未登录隐藏批发价。
 */
@Service
public class ProductQueryService {
    private static final long MAX_ORDER_WEIGHT_GRAM = 500_000L;

    private final ProductMapper products;
    private final SkuMapper skus;
    private final SkuTierPriceRepository tierPrices;
    private final TransactionTemplate readTransaction;
    private final ProductDetailCache detailCache;
    private final boolean hidePriceWhenAnonymous;

    public ProductQueryService(ProductMapper products, SkuMapper skus,
                               PlatformTransactionManager transactionManager,
                               ProductDetailCache detailCache) {
        this(products, skus, (SkuTierPriceRepository) null, transactionManager, detailCache, false);
    }

    @Autowired
    public ProductQueryService(ProductMapper products, SkuMapper skus,
                               ObjectProvider<SkuTierPriceRepository> tierPricesProvider,
                               PlatformTransactionManager transactionManager,
                               ProductDetailCache detailCache,
                               @Value("${flour.product.hide-price-when-anonymous:false}") boolean hidePriceWhenAnonymous) {
        this(products, skus, tierPricesProvider == null ? null : tierPricesProvider.getIfAvailable(),
                transactionManager, detailCache, hidePriceWhenAnonymous);
    }

    public ProductQueryService(ProductMapper products, SkuMapper skus,
                               SkuTierPriceRepository tierPrices,
                               PlatformTransactionManager transactionManager,
                               ProductDetailCache detailCache,
                               boolean hidePriceWhenAnonymous) {
        this.products = products;
        this.skus = skus;
        this.tierPrices = tierPrices;
        this.detailCache = detailCache;
        this.hidePriceWhenAnonymous = hidePriceWhenAnonymous;
        this.readTransaction = new TransactionTemplate(transactionManager);
        this.readTransaction.setReadOnly(true);
        this.readTransaction.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
    }

    public List<CartSkuVO> cartMetadata(List<Long> skuIds) {
        if (skuIds == null || skuIds.isEmpty()) {
            return List.of();
        }
        try {
            return skus.selectCartMetadata(skuIds);
        } catch (TransientDataAccessException | DataAccessResourceFailureException
                 | RecoverableDataAccessException unavailable) {
            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE, unavailable);
        }
    }

    public ProductQuote quote(List<PurchaseItems.Item> items) {
        return quote(items, null);
    }

    public ProductQuote quote(List<PurchaseItems.Item> items, String tierCode) {
        var quantities = PurchaseItems.validated(items);
        List<Long> skuIds = List.copyOf(quantities.keySet());
        List<ProductQuote.Line> lines;
        try {
            lines = skus.selectQuoteLines(skuIds);
            if (tierCode != null && !tierCode.isBlank() && tierPrices != null && !lines.isEmpty()) {
                Map<Long, Long> overrides = tierPrices.findPrices(skuIds, tierCode);
                if (!overrides.isEmpty()) {
                    lines = lines.stream().map(line -> {
                        Long override = overrides.get(Long.parseLong(line.skuId()));
                        return override == null ? line : new ProductQuote.Line(
                                line.skuId(), line.productId(), line.productName(), line.specName(),
                                line.weightGram(), override, line.productVersion(), line.skuVersion());
                    }).toList();
                }
            }
        } catch (TransientDataAccessException | DataAccessResourceFailureException
                 | RecoverableDataAccessException unavailable) {
            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE, unavailable);
        }
        if (lines.size() != quantities.size()) {
            throw new BusinessException(ErrorCode.PRODUCT_UNAVAILABLE);
        }
        long weight = lines.stream()
                .mapToLong(line -> line.weightGram() * quantities.get(Long.parseLong(line.skuId())))
                .sum();
        if (weight > MAX_ORDER_WEIGHT_GRAM) {
            throw new BusinessException(ErrorCode.WEIGHT_LIMIT_EXCEEDED);
        }
        return new ProductQuote(lines);
    }

    @BizLog(action = "PRODUCT_LIST")
    public ProductPageVO list(String categoryId, String keyword, String sort, String page, String size) {
        return list(categoryId, keyword, sort, page, size, false, null);
    }

    @BizLog(action = "PRODUCT_LIST")
    public ProductPageVO list(String categoryId, String keyword, String sort, String page, String size,
                              boolean authenticated, String tierCode) {
        // P2 Fix #1: Force DEFAULT sort for anonymous users when price hiding is enabled to prevent order-based price inference.
        String effectiveSort = (!authenticated && hidePriceWhenAnonymous) ? "DEFAULT" : sort;
        ProductListQuery query = ProductListQuery.parse(categoryId, keyword, effectiveSort, page, size);
        try {
            ProductPageVO raw = readTransaction.execute(transaction -> readPage(query));
            if (raw != null && !authenticated && hidePriceWhenAnonymous) {
                List<ProductSummaryVO> masked = raw.items().stream()
                        .map(item -> new ProductSummaryVO(
                                item.productId(), item.name(), item.imageUrl(), null, item.status(), true))
                        .toList();
                return new ProductPageVO(masked, raw.page(), raw.size(), raw.total());
            }
            return raw;
        } catch (CannotCreateTransactionException | TransientDataAccessException
                 | DataAccessResourceFailureException | RecoverableDataAccessException unavailable) {
            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE, unavailable);
        }
    }

    private ProductPageVO readPage(ProductListQuery query) {
        long total = products.countPublicProducts(query);
        if (total == 0 || query.page() > (total - 1) / query.size() + 1) {
            return new ProductPageVO(List.of(), query.page(), query.size(), total);
        }
        long offset = (query.page() - 1) * query.size();
        return new ProductPageVO(products.selectPublicProducts(query, offset), query.page(), query.size(), total);
    }

    @BizLog(action = "PRODUCT_DETAIL", bizId = "#p0", level = BizLog.Level.DEBUG)
    public ProductCreatedVO detail(String id) {
        return detail(id, false, null);
    }

    @BizLog(action = "PRODUCT_DETAIL", bizId = "#p0", level = BizLog.Level.DEBUG)
    public ProductCreatedVO detail(String id, boolean authenticated, String tierCode) {
        final long productId;
        try {
            if (id == null || !id.matches("[1-9][0-9]{0,18}")) {
                throw new NumberFormatException();
            }
            productId = Long.parseLong(id);
        } catch (NumberFormatException invalid) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }
        boolean maskPrice = !authenticated && hidePriceWhenAnonymous;
        String cacheTier = authenticated
                ? CustomerTierProvider.normalize(tierCode)
                : (maskPrice ? CustomerTierProvider.ANONYMOUS : CustomerTierProvider.RETAIL);

        ProductCreatedVO detail = detailCache.getOrLoad(productId, cacheTier,
                () -> loadDetail(productId, authenticated, cacheTier, maskPrice));
        if (detail == null) {
            throw new BusinessException(ErrorCode.PRODUCT_NOT_FOUND);
        }
        return detail;
    }

    private ProductCreatedVO loadDetail(long productId, boolean authenticated, String tierCode, boolean maskPrice) {
        try {
            return readTransaction.execute(transaction -> readDetail(productId, authenticated, tierCode, maskPrice));
        } catch (CannotCreateTransactionException | TransientDataAccessException
                 | DataAccessResourceFailureException | RecoverableDataAccessException unavailable) {
            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE, unavailable);
        }
    }

    private ProductCreatedVO readDetail(long productId, boolean authenticated, String tierCode, boolean maskPrice) {
        var product = products.selectVisibleById(productId);
        if (product == null) {
            return null;
        }
        var rawSkus = skus.selectEnabledByProduct(productId);
        Map<Long, Long> overrides = (!maskPrice && authenticated && tierPrices != null && !rawSkus.isEmpty())
                ? tierPrices.findPrices(rawSkus.stream().map(s -> s.getId()).toList(), tierCode)
                : Map.of();
        var details = rawSkus.stream()
                .map(s -> {
                    Long effectivePrice = maskPrice ? null : overrides.getOrDefault(s.getId(), s.getPriceFen());
                    return new SkuCreatedVO(
                            s.getId().toString(), s.getProductId().toString(), s.getSkuCode(),
                            s.getSpecName(), s.getWeightGram(), effectivePrice, s.getEnabled(),
                            null, s.getVersion(), maskPrice ? true : null);
                })
                .toList();
        return new ProductCreatedVO(
                product.getId().toString(), product.getCategoryId().toString(), product.getName(),
                product.getBrand(), product.getGlutenType(), product.getUsageText(),
                product.getIngredients(), product.getStorage(), product.getShelfLifeDays(),
                product.getImageUrl(), product.getStatus(), product.getVersion(), details,
                authenticated ? tierCode : null);
    }
}
