package io.github.valuetodays.points.application;

import io.github.valuetodays.points.domain.Quantity;
import java.util.*;
import static io.github.valuetodays.points.application.Reservation.*;

/** Pure allocation planner: fixed original order, no store or current deduction policy dependency. */
final class ReservationPlanner {
    record Plan(Quantity settled, Quantity released, Quantity restored, List<Effect> effects) {}

    static Plan plan(Facts facts, Action request, Set<String> expired) {
        int scale = request.quantity().scale();
        long settle = request.mode() == Mode.RELEASE ? 0 : request.quantity().units();
        long release = switch (request.mode()) {
            case RELEASE -> request.quantity().units();
            case FINAL -> facts.remaining().units() - settle;
            case PARTIAL -> 0;
        };
        long[] remaining = facts.allocations().stream().mapToLong(a -> a.remaining().units()).toArray();
        var effects = new ArrayList<Effect>();
        long needed = settle;
        for (int i = 0; i < remaining.length && needed > 0; i++) {
            long n = Math.min(needed, remaining[i]);
            if (n > 0) {
                effects.add(new Effect(facts.allocations().get(i).batchId(), new Quantity(n,scale), EffectKind.SETTLE));
                remaining[i] -= n;
                needed -= n;
            }
        }
        if (needed != 0) {
            throw new IllegalStateException("Settlement allocation mismatch");
        }
        needed = release;
        long restored = 0;
        for (int i = remaining.length - 1; i >= 0 && needed > 0; i--) {
            long n = Math.min(needed, remaining[i]);
            if (n > 0) {
                String batchId = facts.allocations().get(i).batchId();
                boolean isExpired = expired.contains(batchId);
                effects.add(new Effect(batchId, new Quantity(n,scale), isExpired ? EffectKind.RELEASE_EXPIRED : EffectKind.RELEASE_AVAILABLE));
                if (!isExpired) {
                    restored = Math.addExact(restored, n);
                }
                needed -= n;
            }
        }
        if (needed != 0) {
            throw new IllegalStateException("Release allocation mismatch");
        }
        return new Plan(new Quantity(settle,scale),new Quantity(release,scale),new Quantity(restored,scale),List.copyOf(effects));
    }
}
