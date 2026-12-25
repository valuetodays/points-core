package io.github.valuetodays.points.marketing.application;

import io.github.valuetodays.points.marketing.domain.CampaignEventMatcher;
import io.github.valuetodays.points.marketing.domain.CampaignMatch;
import io.github.valuetodays.points.marketing.domain.EventReceipt;
import java.util.List;
import java.util.Objects;

/** Internal preview only; not an externally authorized intake or durable qualification. */
public final class CampaignMatchPreview {
    private final CampaignHistoryReader reader;
    private final CampaignEventMatcher matcher = new CampaignEventMatcher();

    public CampaignMatchPreview(CampaignHistoryReader reader) {
        this.reader = Objects.requireNonNull(reader);
    }

    public List<CampaignMatch> evaluate(EventReceipt receipt) {
        return matcher.evaluate(receipt, reader.loadAll());
    }
}
