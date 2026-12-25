package io.github.valuetodays.points.marketing.domain;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

/** Shared publication and evaluation invariants for the activity's finite frequency policy set. */
final class FrequencyConfiguration {
    private FrequencyConfiguration() {}

    static List<String> problems(List<FrequencyPolicy> policies) {
        if (policies == null || policies.stream().anyMatch(java.util.Objects::isNull)) {
            return List.of("INVALID_FREQUENCY_POLICY");
        }
        var periods=EnumSet.noneOf(FrequencyPolicy.Period.class);
        var problems=new ArrayList<String>();
        boolean duplicate=false;
        boolean mixedZone=false;
        for (var policy:policies) {
            duplicate |= !periods.add(policy.period());
            mixedZone |= !policy.zoneId().equals(policies.getFirst().zoneId());
        }
        if (duplicate) {
            problems.add("DUPLICATE_FREQUENCY_PERIOD");
        }
        if (mixedZone) {
            problems.add("FREQUENCY_ZONE_MISMATCH");
        }
        return List.copyOf(problems);
    }

    static boolean sameStructure(List<FrequencyPolicy> first,List<FrequencyPolicy> next) {
        return first.stream().map(p->new Key(p.period(),p.zoneId())).toList()
                .equals(next.stream().map(p->new Key(p.period(),p.zoneId())).toList());
    }

    private record Key(FrequencyPolicy.Period period,String zoneId) {}
}
