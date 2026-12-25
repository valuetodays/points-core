package io.github.valuetodays.points.marketing.application;

/** External policy port; actor is supplied by a trusted, authenticated adapter. */
@FunctionalInterface
public interface CampaignAuthorization {
    enum Action { SAVE_DRAFT, READ, PREVIEW, PUBLISH, PAUSE, RESUME, END }
    boolean allowed(String actor, String campaignId, Action action);
}
