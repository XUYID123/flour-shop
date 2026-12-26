package com.dong.flourshop.order.checkout;

import com.dong.flourshop.common.checkout.ProductQuote;
import com.dong.flourshop.common.checkout.PurchaseItems;
import com.dong.flourshop.common.exception.BusinessException;
import com.dong.flourshop.common.exception.ErrorCode;
import com.dong.flourshop.product.service.ProductQueryService;
import com.dong.flourshop.user.service.AddressService;
import com.dong.flourshop.user.vo.AddressVO;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CheckoutQuoteServiceTests {
    private AddressService addressService;
    private ProductQueryService productQuery;
    private CheckoutQuoteStore store;
    private CheckoutQuoteService service;

    @BeforeEach
    void setUp() {
        addressService = mock(AddressService.class);
        productQuery = mock(ProductQueryService.class);
        store = mock(CheckoutQuoteStore.class);
        service = new CheckoutQuoteService(addressService, productQuery, store, new ObjectMapper(), "310115,310101");
    }

    @Test
    void calculatesFreightV1ByWeightTiers() {
        assertEquals(1000L, CheckoutQuoteService.calculateFreightFen(10_000L));
        assertEquals(1000L, CheckoutQuoteService.calculateFreightFen(20_000L));
        assertEquals(1500L, CheckoutQuoteService.calculateFreightFen(20_001L));
        assertEquals(2000L, CheckoutQuoteService.calculateFreightFen(35_000L));
    }

    @Test
    void rejectsUnsupportedDeliveryRegion() {
        when(addressService.findForOrder(1L, 10L))
                .thenReturn(new AddressVO("10", "Alice", "13800000000", "110101", "Road 1", true));

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.create(1L, 10L, List.of(new PurchaseItems.Item("101", 1))));

        assertEquals(ErrorCode.DELIVERY_UNSUPPORTED.name(), error.getBusinessCode());
        verify(store, never()).insert(eq(1L), eq(10L), any(), anyString(), anyString());
    }

    @Test
    void rejectsOrderExceeding500KgWeightLimit() {
        when(addressService.findForOrder(1L, 10L))
                .thenReturn(new AddressVO("10", "Alice", "13800000000", "310115", "Road 1", true));
        when(productQuery.quote(any())).thenReturn(new ProductQuote(List.of(
                new ProductQuote.Line("101", "1", "高筋面粉", "25kg袋", 25_000L, 10_000L, 1L, 1L))));

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.create(1L, 10L, List.of(new PurchaseItems.Item("101", 21))));

        assertEquals(ErrorCode.WEIGHT_LIMIT_EXCEEDED.name(), error.getBusinessCode());
        verify(store, never()).insert(eq(1L), eq(10L), any(), anyString(), anyString());
    }

    @Test
    void createsValidQuoteAndPersistsSnapshot() {
        when(addressService.findForOrder(1L, 10L))
                .thenReturn(new AddressVO("10", "Alice", "13800000000", "310115", "Road 1", true));
        when(productQuery.quote(any())).thenReturn(new ProductQuote(List.of(
                new ProductQuote.Line("101", "1", "高筋面粉", "15kg袋", 15_000L, 6_000L, 2L, 3L))));

        CheckoutQuote quote = service.create(1L, 10L, List.of(new PurchaseItems.Item("101", 2)));

        assertEquals(30_000L, quote.totalWeightGram());
        assertEquals(12_000L, quote.goodsAmountFen());
        assertEquals(1_500L, quote.freightAmountFen());
        assertEquals(13_500L, quote.payableAmountFen());
        assertEquals("FREIGHT_V1", quote.freightRuleVersion());
        verify(store).insert(eq(1L), eq(10L), eq(quote), anyString(), anyString());
    }
}
