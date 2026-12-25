package io.github.valuetodays.points.marketing.domain;

import io.github.valuetodays.points.domain.Quantity;
import java.util.List;

/** Pure assessment of one campaign's trusted participation history, not an atomic reservation. */
public final class BudgetEvaluator {
    public record Occupation(Quantity quantity,FrequencyParticipation.State state) {}
    /** Current occupied units and remaining units before the requested reward; null remaining is unlimited. */
    public record Assessment(long used,Long remaining,boolean available) {}

    public Assessment assess(Long maximum,int scale,Quantity requested,List<Occupation> history) {
        if (maximum!=null && maximum<0 || scale<0 || scale>18) {
            throw new CampaignException("INVALID_BUDGET");
        }
        if (requested==null || requested.units()==0) {
            throw new CampaignException("INVALID_BUDGET_REQUEST");
        }
        if (requested.scale()!=scale) {
            throw new CampaignException("BUDGET_SCALE_MISMATCH");
        }
        if (history==null) {
            throw new CampaignException("INVALID_BUDGET_HISTORY");
        }
        long used=0;
        for (var occupation:history) {
            if (occupation==null || occupation.quantity()==null || occupation.quantity().units()==0
                    || occupation.state()==null) {
                throw new CampaignException("INVALID_BUDGET_HISTORY");
            }
            if (occupation.quantity().scale()!=scale) {
                throw new CampaignException("BUDGET_SCALE_MISMATCH");
            }
            if (occupation.state()!=FrequencyParticipation.State.FAILED_FINAL) {
                used=exactAdd(used,occupation.quantity().units());
            }
        }
        if (maximum==null) {
            exactAdd(used,requested.units());
            return new Assessment(used,null,true);
        }
        if (used>maximum) {
            throw new CampaignException("BUDGET_BELOW_OCCUPIED");
        }
        long remaining=maximum-used;
        // Subtract occupied units first: a rejected request cannot overflow the total.
        return new Assessment(used,remaining,requested.units()<=remaining);
    }

    private static long exactAdd(long a,long b) {
        try {
            return Math.addExact(a,b);
        } catch (ArithmeticException ex) {
            throw new CampaignException("BUDGET_OVERFLOW");
        }
    }
}
