package io.github.valuetodays.points.recharge.application;

import io.github.valuetodays.points.domain.OwnerRef;

/** Trusted external business policy, not a client-supplied assertion. No permissive default. */
public interface RechargeAuthorization {
    enum OrderAction { CREATE, READ, CANCEL }
    boolean managePackage(String caller,String packageId);
    boolean order(String caller,String orderId,OwnerRef beneficiary,String accountId,OrderAction action);
}
