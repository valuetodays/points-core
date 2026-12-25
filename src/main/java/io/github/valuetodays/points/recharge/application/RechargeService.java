package io.github.valuetodays.points.recharge.application;

import io.github.valuetodays.points.application.AccountService;
import io.github.valuetodays.points.domain.DomainException;
import io.github.valuetodays.points.domain.OwnerRef;
import io.github.valuetodays.points.domain.Quantity;
import io.github.valuetodays.points.recharge.domain.*;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

/**
 * Internal trusted application commands. All callers must be supplied by an authenticated
 * adapter; policy and the core account service are mandatory dependencies.
 */
public final class RechargeService {
    private final RechargeRepository repository;
    private final String currency;
    private final int moneyScale;
    private final Duration validity;
    private final Clock clock;
    private final AccountService accounts;
    private final RechargeAuthorization authorization;

    public RechargeService(RechargeRepository repository,String currency,int moneyScale,Duration validity,Clock clock,
                           AccountService accounts,RechargeAuthorization authorization) {
        this.repository = Objects.requireNonNull(repository);
        new Money(currency,1,moneyScale);
        this.currency = currency;
        this.moneyScale = moneyScale;
        if (validity == null || validity.isNegative() || validity.isZero() || validity.getNano()%1000 != 0) {
            throw new RechargeException("INVALID_TIME");
        }
        this.validity = validity;
        this.clock = Objects.requireNonNull(clock);
        this.accounts = Objects.requireNonNull(accounts);
        this.authorization = Objects.requireNonNull(authorization);
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    public RechargePackage createPackage(String caller,String request,String id,Money price,Quantity points) {
        return changePackage(caller,request,"CREATE",id,price,points,null);
    }

    public RechargePackage revisePackage(String caller,String request,String id,Money price,Quantity points) {
        return changePackage(caller,request,"REVISE",id,price,points,null);
    }

    public RechargePackage setPackageEnabled(String caller,String request,String id,boolean enabled) {
        return changePackage(caller,request,"ENABLE",id,null,null,enabled);
    }

    private RechargePackage changePackage(String caller,String request,String kind,String id,
                                          Money price,Quantity points,Boolean enabled) {
        requireIdentity(caller,request,id);
        requireManagement(caller,id);
        return repository.write(tx -> {
            var prior = tx.packageOperation(caller,request);
            if (prior.isPresent()) {
                var receipt = prior.orElseThrow();
                var p = receipt.result();
                boolean same = receipt.kind().equals(kind) && p.id().equals(id)
                        && (enabled == null ? p.price().equals(price) && p.points().equals(points)
                            : p.enabled() == enabled);
                if (!same) {
                    throw new RechargeException("IDEMPOTENCY_CONFLICT");
                }
                return p;
            }
            var existing = tx.packageById(id);
            RechargePackage result;
            if ("CREATE".equals(kind)) {
                if (existing.isPresent()) {
                    throw new RechargeException("PACKAGE_EXISTS");
                }
                result = RechargePackage.create(id,currency,moneyScale,price,points);
            } else {
                var p = existing.orElseThrow(() -> new RechargeException("PACKAGE_NOT_FOUND"));
                result = "REVISE".equals(kind) ? p.revise(price,points) : p.withEnabled(enabled);
                result.price().requireUnit(currency,moneyScale);
            }
            tx.savePackage(result);
            tx.insertPackageOperation(caller,request,new RechargeRepository.PackageReceipt(kind,result),now());
            return result;
        });
    }

    public RechargeOrder createOrder(String caller,String request,String id,String packageId,
                                      OwnerRef beneficiary,String accountId) {
        requireIdentity(caller,request,id,packageId,accountId);
        if (beneficiary == null) {
            throw new RechargeException("INVALID_IDENTITY");
        }
        requireOrder(caller,id,beneficiary,accountId,RechargeAuthorization.OrderAction.CREATE);
        return repository.write(tx -> {
            var prior = tx.orderByRequest(caller,request);
            if (prior.isPresent()) {
                var order = prior.orElseThrow();
                if (!order.id().equals(id) || !order.packageId().equals(packageId)
                        || !order.beneficiary().equals(beneficiary) || !order.accountId().equals(accountId)) {
                    throw new RechargeException("IDEMPOTENCY_CONFLICT");
                }
                return order;
            }
            if (tx.orderById(id).isPresent()) {
                throw new RechargeException("ORDER_EXISTS");
            }
            var offer = tx.packageById(packageId).orElseThrow(() -> new RechargeException("PACKAGE_NOT_FOUND"));
            offer.price().requireUnit(currency,moneyScale);
            var order = RechargeOrder.create(id,offer,beneficiary,accountId,now(),validity);
            verifyAccount(order);
            tx.insertOrder(caller,request,order);
            return order;
        });
    }

    public RechargeOrder cancelOrder(String caller,String id) {
        requireIdentity(caller,id);
        return repository.write(tx -> {
            var old = tx.orderById(id).orElseThrow(() -> new RechargeException("ORDER_NOT_FOUND"));
            requireOrder(caller,id,old.beneficiary(),old.accountId(),RechargeAuthorization.OrderAction.CANCEL);
            var result = old.cancel(now());
            if (!result.equals(old)) {
                tx.cancelOrder(result);
            }
            return result;
        });
    }

    public RechargePackage packageById(String caller,String id) {
        requireIdentity(caller,id);
        requireManagement(caller,id);
        return repository.read(tx -> tx.packageById(id).orElseThrow(() -> new RechargeException("PACKAGE_NOT_FOUND")));
    }

    public RechargeOrder order(String caller,String id) {
        requireIdentity(caller,id);
        return repository.read(tx -> {
            var order = tx.orderById(id).orElseThrow(() -> new RechargeException("ORDER_NOT_FOUND"));
            requireOrder(caller,id,order.beneficiary(),order.accountId(),RechargeAuthorization.OrderAction.READ);
            return order;
        });
    }

    private void verifyAccount(RechargeOrder order) {
        try {
            var account = accounts.account(order.accountId()).account();
            if (!account.owner().equals(order.beneficiary())) {
                throw new RechargeException("ACCOUNT_OWNER_MISMATCH");
            }
            account.status().requireNewWork();
            if (account.scale() != order.points().scale()) {
                throw new RechargeException("UNIT_MISMATCH");
            }
        } catch (DomainException ex) {
            throw new RechargeException(ex.code());
        }
    }

    private void requireManagement(String caller,String id) {
        if (!authorization.managePackage(caller,id)) {
            throw new RechargeException("RECHARGE_FORBIDDEN");
        }
    }

    private void requireOrder(String caller,String id,OwnerRef beneficiary,String accountId,
                              RechargeAuthorization.OrderAction action) {
        if (!authorization.order(caller,id,beneficiary,accountId,action)) {
            throw new RechargeException("RECHARGE_FORBIDDEN");
        }
    }

    private static void requireIdentity(String... values) {
        for (var value:values) {
            if (value == null || value.isBlank()) {
                throw new RechargeException("INVALID_IDENTITY");
            }
        }
    }
}
