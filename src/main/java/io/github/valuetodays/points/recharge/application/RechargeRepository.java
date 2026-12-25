package io.github.valuetodays.points.recharge.application;

import io.github.valuetodays.points.recharge.domain.RechargeOrder;
import io.github.valuetodays.points.recharge.domain.RechargePackage;
import java.time.Instant;
import java.util.Optional;
import java.util.function.Function;

/** The entire command, identity lookup, mutation and receipt commit share one transaction. */
public interface RechargeRepository {
    record PackageReceipt(String kind, RechargePackage result) {}

    <T> T write(Function<Session,T> operation);
    <T> T read(Function<Session,T> operation);

    interface Session {
        Optional<RechargePackage> packageById(String id);
        Optional<PackageReceipt> packageOperation(String caller,String request);
        void savePackage(RechargePackage offer);
        void insertPackageOperation(String caller,String request,PackageReceipt receipt,Instant at);
        Optional<RechargeOrder> orderById(String id);
        Optional<RechargeOrder> orderByRequest(String caller,String request);
        void insertOrder(String caller,String request,RechargeOrder order);
        void cancelOrder(RechargeOrder order);
    }
}
