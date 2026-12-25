package io.github.valuetodays.points.marketing.application;

import io.github.valuetodays.points.marketing.domain.Campaign;
import java.util.List;

/** Internal port returning detached campaign histories from one consistent store snapshot. */
public interface CampaignHistoryReader {
    List<Campaign> loadAll();
}
