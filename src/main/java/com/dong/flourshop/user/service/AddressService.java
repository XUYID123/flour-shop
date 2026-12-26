package com.dong.flourshop.user.service;

import com.dong.flourshop.common.exception.BusinessException;
import com.dong.flourshop.common.exception.ErrorCode;
import com.dong.flourshop.common.logging.BizLog;
import com.dong.flourshop.user.config.AddressProperties;
import com.dong.flourshop.user.dto.AddressInput;
import com.dong.flourshop.user.entity.AddressEntity;
import com.dong.flourshop.user.mapper.AddressMapper;
import com.dong.flourshop.user.vo.AddressVO;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.RecoverableDataAccessException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.function.Supplier;

/**
 * 本人收货地址簿用例：写事务先锁 user_account(user_id) 串行化变更，严格校验归属防 IDOR。
 * findForOrder 作为公开领域端口供 order 域在单体内直接调用。
 */
@Service
public class AddressService {
    private static final int ADDRESS_LIMIT = 20;

    private final AddressMapper addresses;
    private final AddressProperties properties;
    private final TransactionTemplate writes;
    private final TransactionTemplate reads;

    public AddressService(AddressMapper addresses, AddressProperties properties,
                          PlatformTransactionManager transactionManager) {
        this.addresses = addresses;
        this.properties = properties;
        this.writes = new TransactionTemplate(transactionManager);
        this.writes.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.reads = new TransactionTemplate(transactionManager);
        this.reads.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        this.reads.setReadOnly(true);
    }

    @BizLog(action = "ADDRESS_CREATE", bizId = "#result.addressId")
    public AddressVO create(long userId, AddressInput input) {
        validateRegion(input);
        return writeForOwner(userId, () -> insertForOwner(userId, input));
    }

    @BizLog(action = "ADDRESS_LIST")
    public List<AddressVO> list(long userId) {
        return inTransaction(reads, () -> {
            requireEnabled(addresses.findOwnerStatus(userId));
            return addresses.listByOwner(userId, ADDRESS_LIMIT);
        });
    }

    @BizLog(action = "ADDRESS_ORDER_LOOKUP", bizId = "#p1")
    public AddressVO findForOrder(long userId, long addressId) {
        return inTransaction(reads, () -> {
            AddressVO address = addresses.findByEnabledOwner(userId, addressId);
            if (address == null) {
                throw new BusinessException(ErrorCode.NOT_FOUND);
            }
            return address;
        });
    }

    @BizLog(action = "ADDRESS_UPDATE", bizId = "#p1")
    public AddressVO replace(long userId, long addressId, AddressInput input) {
        return writeForOwner(userId, () -> {
            if (addresses.lockOwnedAddress(userId, addressId) == null) {
                throw new BusinessException(ErrorCode.NOT_FOUND);
            }
            validateRegion(input);
            if (input.isDefault()) {
                addresses.clearDefault(userId, addressId);
            }
            var address = toEntity(userId, input);
            addresses.replace(addressId, address);
            return toView(addressId, address);
        });
    }

    @BizLog(action = "ADDRESS_DELETE", bizId = "#p1")
    public void delete(long userId, long addressId) {
        writeForOwner(userId, () -> {
            if (addresses.deleteByOwner(userId, addressId) == 0) {
                throw new BusinessException(ErrorCode.NOT_FOUND);
            }
            return null;
        });
    }

    private AddressVO insertForOwner(long userId, AddressInput input) {
        if (addresses.countByOwner(userId) >= ADDRESS_LIMIT) {
            throw new BusinessException(ErrorCode.ADDRESS_LIMIT_EXCEEDED);
        }
        if (input.isDefault()) {
            addresses.clearDefault(userId, null);
        }
        var address = toEntity(userId, input);
        if (addresses.insert(address) != 1 || address.getId() == null) {
            throw new IllegalStateException("Address insert did not return a generated ID");
        }
        return toView(address.getId(), address);
    }

    private <T> T writeForOwner(long userId, Supplier<T> operation) {
        return inTransaction(writes, () -> {
            requireEnabled(addresses.lockOwnerStatus(userId));
            return operation.get();
        });
    }

    private static <T> T inTransaction(TransactionTemplate transaction, Supplier<T> operation) {
        try {
            return transaction.execute(status -> operation.get());
        } catch (CannotCreateTransactionException | TransientDataAccessException
                 | DataAccessResourceFailureException | RecoverableDataAccessException unavailable) {
            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE, unavailable);
        }
    }

    private static void requireEnabled(String status) {
        if (!"ENABLED".equals(status)) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
    }

    private void validateRegion(AddressInput input) {
        if (!properties.regions().containsKey(input.regionCode())) {
            throw new BusinessException(ErrorCode.ADDRESS_REGION_UNSUPPORTED);
        }
    }

    private static AddressEntity toEntity(long userId, AddressInput input) {
        return new AddressEntity(userId, input.receiver(), input.phone(), input.regionCode(),
                input.detail(), input.isDefault());
    }

    private static AddressVO toView(long addressId, AddressEntity address) {
        return new AddressVO(Long.toString(addressId), address.getReceiver(), address.getPhone(),
                address.getRegionCode(), address.getDetail(), address.isDefaultAddress());
    }
}
