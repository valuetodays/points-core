package io.github.valuetodays.points.recharge.application;

import io.github.valuetodays.points.application.GrantItem;
import io.github.valuetodays.points.application.GrantRequest;
import io.github.valuetodays.points.domain.Quantity;
import io.github.valuetodays.points.domain.SourceRef;
import io.github.valuetodays.points.domain.UsageScope;
import io.github.valuetodays.points.domain.ValidityIntent;
import io.github.valuetodays.points.recharge.domain.RechargeOrder;
import java.util.List;
import java.util.Objects;

/** Frozen v1 purchase intent and independently confirmed fulfillment link. */
public record PurchaseWork(String paymentId,String requestId,String accountId,Quantity points,
                           State state,String grantId,String batchId) {
    public enum State { PENDING, UNKNOWN, SUCCEEDED }

    public PurchaseWork {
        Objects.requireNonNull(paymentId);
        Objects.requireNonNull(state);
        if ((state==State.SUCCEEDED && (grantId==null || batchId==null))
                || (state!=State.SUCCEEDED && (grantId!=null || batchId!=null))) {
            throw new IllegalStateException("Invalid purchase completion");
        }
    }

    static PurchaseWork pending(String paymentId,RechargeOrder order) {
        return new PurchaseWork(paymentId,"purchase:v1:"+paymentId,order.accountId(),order.points(),
                State.PENDING,null,null);
    }

    public GrantRequest request() {
        return new GrantRequest("recharge-purchase",requestId,accountId,List.of(
                new GrantItem("purchased",new SourceRef("recharge","purchase",paymentId),points,
                        ValidityIntent.IMMEDIATE_PERMANENT,UsageScope.ANY)));
    }
}
