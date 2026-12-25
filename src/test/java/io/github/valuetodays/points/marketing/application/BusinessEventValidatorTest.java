package io.github.valuetodays.points.marketing.application;

import io.github.valuetodays.points.marketing.domain.*;
import org.junit.jupiter.api.Test;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static io.github.valuetodays.points.marketing.domain.EventSchema.Kind.*;

class BusinessEventValidatorTest {
    private static final Instant NOW = Instant.parse("2026-12-25T00:00:00.123456789Z");
    private static final Instant AT = Instant.parse("2026-12-25T00:00:00.123456Z");
    private static final EventSchema SCHEMA = new EventSchema("payment.confirmed", 1, "payments",
            Map.of("units", new EventSchema.Field(INTEGER, true), "currency", new EventSchema.Field(TEXT, true),
                    "first", new EventSchema.Field(BOOLEAN, false)));
    private static final Map<String, Object> VALID = Map.of("units", 9007199254740993L, "currency", "CNY", "first", true);

    private static BusinessEventValidator validator(EventSourceAuthorization authorization) {
        return new BusinessEventValidator(authorization, Clock.fixed(NOW, ZoneOffset.UTC), List.of(SCHEMA));
    }

    private static EventSubmission event(String id, String domain, String fact, String type, int version, Instant at,
                                         String beneficiary, String account, Map<String, Object> attributes) {
        return new EventSubmission(id, domain, fact, type, version, at, "subject", beneficiary, account, attributes);
    }

    private static EventSubmission valid(Map<String,Object> attributes) {
        return event("message-1", "payments", "payment-9", "payment.confirmed", 1, AT,
                "beneficiary", "account", attributes);
    }

    private static void error(String code, Runnable action) {
        assertEquals(code, assertThrows(EventException.class, action::run).code());
    }

    @Test void trustedFactPreservesExactValuesAndSeparateIdentities() {
        var result = validator((source, input) -> source.equals("payment-service")).validate("payment-service", valid(VALID));
        assertEquals(new BusinessEvent.MessageIdentity("payment-service", "message-1"), result.message());
        assertEquals(new BusinessEvent.FactIdentity("payments", "payment-9"), result.fact());
        assertEquals(AT, result.occurredAt());
        assertEquals(AT, result.validatedAt());
        assertEquals("subject", result.subjectId());
        assertEquals("beneficiary", result.beneficiaryId());
        assertEquals("account", result.accountId());
        assertEquals(VALID, result.attributes());
        assertEquals("payment.confirmed", result.eventType());
        assertEquals(1, result.schemaVersion());
    }

    @Test void messageIdentityAndFactIdentityHaveIndependentNamespaces() {
        var v = validator((s, e) -> true);
        var a = v.validate("source-a", valid(VALID));
        var b = v.validate("source-b", event("message-2", "payments", "payment-9", "payment.confirmed", 1,
                AT, "beneficiary", "account", VALID));
        assertNotEquals(a.message(), b.message());
        assertEquals(a.fact(), b.fact());
        assertNotEquals(a.fact(), new BusinessEvent.FactIdentity("other-domain", "payment-9"));
    }

    @Test void externalAuthorityDeniesSpoofedSourceOrAccount() {
        var v = validator((s, e) -> s.equals("payment-service") && e.accountId().equals("account"));
        error("UNTRUSTED_EVENT", () -> v.validate("web-client", valid(VALID)));
        error("UNTRUSTED_EVENT", () -> v.validate("payment-service", event("m", "payments", "f",
                "payment.confirmed", 1, AT, "beneficiary", "foreign-account", VALID)));
    }

    @Test void unknownTypeVersionAndWrongAuthorityDomainRejected() {
        var v = validator((s, e) -> true);
        error("UNKNOWN_EVENT_SCHEMA", () -> v.validate("source", event("m","payments","f","unknown",1,AT,"b","a",VALID)));
        error("UNKNOWN_EVENT_SCHEMA", () -> v.validate("source", event("m","payments","f","payment.confirmed",2,AT,"b","a",VALID)));
        error("INVALID_FACT_DOMAIN", () -> v.validate("source", event("m","users","f","payment.confirmed",1,AT,"b","a",VALID)));
    }

    @Test void missingWrongUnknownAndFloatingAttributesRejected() {
        var v = validator((s, e) -> true);
        error("MISSING_EVENT_ATTRIBUTE", () -> v.validate("source", valid(Map.of("currency","CNY"))));
        error("INVALID_EVENT_ATTRIBUTE", () -> v.validate("source", valid(Map.of("units","10","currency","CNY"))));
        error("INVALID_EVENT_ATTRIBUTE", () -> v.validate("source", valid(Map.of("units",10.0,"currency","CNY"))));
        error("UNKNOWN_EVENT_ATTRIBUTE", () -> v.validate("source", valid(Map.of("units",10L,"currency","CNY","script","true"))));
    }

    @Test void optionalAttributeMayBeAbsentButNotWrongType() {
        var v = validator((s,e) -> true);
        assertEquals(Map.of("units",10L,"currency","CNY"), v.validate("source", valid(Map.of("units",10L,"currency","CNY"))).attributes());
        error("INVALID_EVENT_ATTRIBUTE", () -> v.validate("source", valid(Map.of("units",10L,"currency","CNY","first","true"))));
    }

    @Test void futureAndSubMicrosecondOccurrenceRejected() {
        var v = validator((s,e) -> true);
        error("FUTURE_EVENT", () -> v.validate("source", event("m","payments","f","payment.confirmed",1,AT.plusNanos(1000),"b","a",VALID)));
        error("INVALID_EVENT_TIME", () -> v.validate("source", event("m","payments","f","payment.confirmed",1,AT.plusNanos(1),"b","a",VALID)));
    }

    @Test void blankIdentitiesAreNotAccepted() {
        var v = validator((s,e) -> true);
        error("UNTRUSTED_EVENT", () -> v.validate(" ", valid(VALID)));
        error("INVALID_EVENT_IDENTITY", () -> v.validate("source", event(" ","payments","f","payment.confirmed",1,AT,"b","a",VALID)));
        error("INVALID_EVENT_IDENTITY", () -> v.validate("source", event("m","payments","f","payment.confirmed",1,AT,"b","",VALID)));
    }

    @Test void snapshotAndRegistryAreDefensiveCopies() {
        var schemas = new ArrayList<>(List.of(SCHEMA));
        var v = new BusinessEventValidator((s,e) -> true, Clock.fixed(NOW,ZoneOffset.UTC), schemas);
        schemas.clear();
        var attrs = new HashMap<>(VALID);
        var input = valid(attrs);
        attrs.put("units", 0L);
        var result = v.validate("source", input);
        assertEquals(VALID, result.attributes());
        assertThrows(UnsupportedOperationException.class, () -> result.attributes().put("units", 0L));
    }

    @Test void duplicateSchemaRegistrationFailsRatherThanOverwrites() {
        error("DUPLICATE_EVENT_SCHEMA", () -> new BusinessEventValidator((s,e) -> true,
                Clock.fixed(NOW, ZoneOffset.UTC), List.of(SCHEMA, SCHEMA)));
    }
}
