package io.github.valuetodays.points.bootstrap;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.valuetodays.points.application.*;
import io.github.valuetodays.points.domain.*;
import io.github.valuetodays.points.infrastructure.*;
import java.nio.file.Path;
import java.time.*;
import java.util.*;
import java.util.stream.Collectors;
import static org.junit.jupiter.api.Assertions.*;

final class ReservationScenarios {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    static void execute(ScenarioRunner.Scenario scenario, Path db) {
        fields(scenario.given(), "steps");
        fields(scenario.then(), "results");
        var foundation = new SqliteFoundationStore(db);
        for (String id : List.of("a", "b")) {
            foundation.insertAccount(new PointsAccount(id, new OwnerRef("external", id), 0));
        }
        var results = new ArrayList<String>();
        var reservations = new HashMap<String,String>();
        var grants = new HashMap<String,GrantReceipt>();
        var consumptions = new HashMap<String,String>();
        var settlements = new HashMap<String,String>();
        boolean correction = Set.of("correction.sequence","ledger.sequence").contains(scenario.when().get("action").asText());
        String nextCursor=null;
        for (var step : array(scenario.given(), "steps")) {
            Instant at = Instant.parse(string(step, "at"));
            String operation = string(step, "op");
            String account = string(step, "account");
            var policy = DeductionPolicy.DEFAULT;
            if ("consume".equals(operation) || "freeze".equals(operation) || "act".equals(operation)) {
                policy = switch (string(step, "policy")) {
                    case "v1" -> DeductionPolicy.DEFAULT;
                    case "v2" -> new DeductionPolicy("v2", Map.of("paid", 0), 1);
                    default -> throw new IllegalArgumentException("Unknown policy fixture");
                };
            }
            var svc = new GrantService(new SqliteGrantStore(db), Clock.fixed(at, ZoneOffset.UTC), policy);
            try {
                switch (operation) {
                    case "grant" -> {
                        fields(step, "op", "at", "account", "key", "items");
                        String key = string(step, "key");
                        var prior = svc.findGrant("caller", key);
                        var items = new ArrayList<GrantItem>();
                        for (var i : array(step, "items")) {
                            fields(i, "label", "units", "nature", "start", "end", "scope");
                            var scope = UsageScope.ANY;
                            if (!i.get("scope").isNull()) {
                                var values = new ArrayList<String>();
                                for (var code : array(i, "scope")) {
                                    if (!code.isTextual()) {
                                        throw new IllegalArgumentException("Expected textual scope");
                                    }
                                    values.add(code.textValue());
                                }
                                scope = UsageScope.only(values);
                            }
                            items.add(new GrantItem(string(i, "nature"), new SourceRef("external", "award", string(i, "label")),
                                    quantity(i, "units", 0), new ValidityIntent(time(i, "start"), time(i, "end")), scope));
                        }
                        var receipt = svc.grant(new GrantRequest("caller", key, account, items));
                        prior.ifPresent(p -> assertEquals(p, receipt));
                        assertEquals(receipt, svc.findGrant("caller", key).orElseThrow());
                        grants.put(key,receipt);
                        results.add((prior.isPresent() ? "GR:" : "G:") + receipt.balanceAfter().units());
                    }
                    case "consume" -> {
                        fields(step, "op", "at", "account", "key", "units", "purpose", "source", "scale", "policy");
                        String key = string(step, "key");
                        var prior = svc.findConsumption("caller", key);
                        if (!step.path("scale").isIntegralNumber() || !step.path("scale").canConvertToInt()) {
                            throw new IllegalArgumentException("Expected integer scale");
                        }
                        int scale = step.get("scale").intValue();
                        var receipt = svc.consume(new ConsumptionRequest("caller", key, account,
                                quantity(step, "units", scale), nullableText(step, "purpose"),
                                new SourceRef("external", "order", string(step, "source"))));
                        prior.ifPresent(p -> assertEquals(p, receipt));
                        assertEquals(receipt, svc.findConsumption("caller", key).orElseThrow());
                        consumptions.put(key,receipt.id());
                        var labels = labels(svc, account);
                        String detail = receipt.allocations().stream().map(a -> labels.get(a.batchId()) + "=" + a.quantity().units())
                                .collect(Collectors.joining(","));
                        results.add((prior.isPresent() ? "CR:" : "C:") + receipt.balanceAfter().units() + ":"
                                + receipt.eligibleAfter().units() + ":" + receipt.policyVersion() + ":" + detail);
                    }
                    case "freeze" -> {
                        fields(step, "op","at","account","key","units","purpose","source","scale","policy","deadline");
                        String key = string(step,"key");
                        var prior = svc.findFreeze("caller",key);
                        var receipt = svc.freeze(new Reservation.Freeze("caller",key,account,
                                quantity(step,"units",step.get("scale").intValue()),nullableText(step,"purpose"),
                                new SourceRef("external","job",string(step,"source")),time(step,"deadline")));
                        prior.ifPresent(p -> assertEquals(p,receipt));
                        assertEquals(receipt,svc.findFreeze("caller",key).orElseThrow());
                        reservations.put(key,receipt.id());
                        var labels = labels(svc,account);
                        results.add((prior.isPresent()?"FR:":"F:")+receipt.availableAfter().units()+":"
                                +receipt.eligibleAfter().units()+":"+receipt.frozenAfter().units()+":"+receipt.policyVersion()+":"
                                +receipt.allocations().stream().map(a -> labels.get(a.batchId())+"="+a.quantity().units())
                                .collect(Collectors.joining(",")));
                    }
                    case "act" -> {
                        fields(step,"op","at","account","key","units","source","scale","policy","reservation","mode","caller");
                        String caller = string(step,"caller");
                        String key = string(step,"key");
                        String reservation = string(step,"reservation");
                        var request = new Reservation.Action(caller,key,account,reservations.getOrDefault(reservation,reservation),
                                quantity(step,"units",step.get("scale").intValue()),new SourceRef("external","job",string(step,"source")),
                                Reservation.Mode.valueOf(string(step,"mode")));
                        var prior = svc.findReservationAction(request.operation(),caller,key);
                        var receipt = svc.act(request);
                        prior.ifPresent(p -> assertEquals(p,receipt));
                        assertEquals(receipt,svc.findReservationAction(request.operation(),caller,key).orElseThrow());
                        settlements.put(key,receipt.id());
                        var labels=labels(svc,account);
                        results.add((prior.isPresent()?"AR:":"A:")+receipt.availableAfter().units()+":"+receipt.frozenAfter().units()+":"
                                +receipt.settledAfter().units()+":"+receipt.releasedAfter().units()+":"+receipt.remainingAfter().units()+":"
                                +receipt.policyVersion()+":"+receipt.effects().stream().map(e -> labels.get(e.batchId())+"="+e.kind()+"="+e.quantity().units())
                                .collect(Collectors.joining(",")));
                    }
                    case "refund" -> {
                        fields(step,"op","at","account","key","units","scale","source","caller","kind","original");
                        var kind=Correction.OriginalKind.valueOf(string(step,"kind"));
                        String original=string(step,"original");
                        var map=kind==Correction.OriginalKind.CONSUMPTION?consumptions:settlements;
                        String caller=string(step,"caller");
                        String key=string(step,"key");
                        var prior=svc.findRefund(caller,key);
                        var receipt=svc.refund(new Correction.Refund(caller,key,account,kind,map.getOrDefault(original,original),
                                quantity(step,"units",step.get("scale").intValue()),new SourceRef("external","correction",string(step,"source"))));
                        prior.ifPresent(p->assertEquals(p,receipt));
                        assertEquals(receipt,svc.findRefund(caller,key).orElseThrow());
                        results.add((prior.isPresent()?"RR:":"RF:")+receipt.availableAfter().units()+":"+receipt.pendingAfter().units()+":"
                                +receipt.frozenAfter().units()+":"+receipt.refundableAfter().units()+":"+receipt.policyVersion()+":"
                                +correctionEffects(svc,account,receipt.effects(),false));
                    }
                    case "revoke" -> {
                        fields(step,"op","at","account","key","grant","allocations","source","caller");
                        String caller=string(step,"caller");
                        String key=string(step,"key");
                        String grant=string(step,"grant");
                        var allocations=new ArrayList<ConsumptionAllocation>();
                        for (var a : array(step,"allocations")) {
                            fields(a,"label","units","scale");
                            String label=string(a,"label");
                            String batch=grants.values().stream().flatMap(g->g.batches().stream())
                                    .filter(b->b.source().reference().equals(label)).findFirst().map(AssetBatch::id).orElse(label);
                            allocations.add(new ConsumptionAllocation(batch,quantity(a,"units",a.get("scale").intValue())));
                        }
                        var prior=svc.findRevocation(caller,key);
                        var receipt=svc.revoke(new Correction.Revoke(caller,key,account,
                                grants.containsKey(grant)?grants.get(grant).id():grant,allocations,new SourceRef("external","correction",string(step,"source"))));
                        prior.ifPresent(p->assertEquals(p,receipt));
                        assertEquals(receipt,svc.findRevocation(caller,key).orElseThrow());
                        results.add((prior.isPresent()?"VR:":"V:")+receipt.availableAfter().units()+":"+receipt.pendingAfter().units()+":"
                                +receipt.frozenAfter().units()+":"+correctionEffects(svc,account,receipt.effects(),true));
                    }
                    case "refundable" -> {
                        fields(step,"op","at","account","kind","original","caller");
                        var kind=Correction.OriginalKind.valueOf(string(step,"kind"));
                        var map=kind==Correction.OriginalKind.CONSUMPTION?consumptions:settlements;
                        String original=string(step,"original");
                        var quote=svc.refundable(string(step,"caller"),account,kind,map.getOrDefault(original,original));
                        var labels=labels(svc,account);
                        results.add("RFQ:"+quote.remaining().units()+":"+quote.allocations().stream()
                                .map(a->labels.get(a.batchId())+"="+a.original().units()+"/"+a.refunded().units()+"/"+a.remaining().units())
                                .collect(Collectors.joining(",")));
                    }
                    case "revocable" -> {
                        fields(step,"op","at","account","grant","caller");
                        String g=string(step,"grant");
                        var quote=svc.revocable(string(step,"caller"),account,grants.containsKey(g)?grants.get(g).id():g);
                        var labels=labels(svc,account);
                        assertEquals(at,quote.observedAt());
                        results.add("VQ:"+quote.batches().stream().map(a->labels.get(a.batchId())+"="+a.remaining().units()+"/"+a.revoked().units())
                                .collect(Collectors.joining(",")));
                    }
                    case "reservation" -> {
                        fields(step,"op","at","account","reservation");
                        var view=svc.reservationView(reservations.get(string(step,"reservation"))).orElseThrow();
                        var facts=view.facts();
                        assertEquals(at,view.observedAt());
                        var labels=labels(svc,account);
                        results.add("R:"+facts.settled().units()+":"+facts.released().units()+":"+facts.remaining().units()+":"
                                +facts.closed()+":"+view.overdue()+":"
                                +facts.allocations().stream().map(a->labels.get(a.batchId())+"="+a.original().units()+"/"
                                +a.settled().units()+"/"+a.released().units()+"/"+a.remaining().units()).collect(Collectors.joining(",")));
                    }
                    case "eligible" -> {
                        fields(step, "op", "at", "account", "purpose");
                        var quote = svc.eligibleBalance(account, nullableText(step, "purpose"));
                        assertEquals(quote.available(), svc.balance(account));
                        results.add("Q:" + quote.available().units() + ":" + quote.eligible().units());
                    }
                    case "ledger" -> {
                        fields(step,"op","at","account","types","caller","source","from","to","limit","cursor");
                        var types=EnumSet.noneOf(Ledger.Type.class);
                        for(var type:array(step,"types")) {
                            types.add(Ledger.Type.valueOf(type.asText()));
                        }
                        SourceRef src=null;
                        if(!step.get("source").isNull()) {
                            var x=step.get("source");
                            fields(x,"domain","type","reference");
                            src=new SourceRef(string(x,"domain"),string(x,"type"),string(x,"reference"));
                        }
                        String cursor=nullableText(step,"cursor");
                        var filter=new Ledger.Filter(account,types,nullableText(step,"caller"),src,time(step,"from"),time(step,"to"),
                                step.get("limit").intValue(),"next".equals(cursor)?Objects.requireNonNull(nextCursor):cursor);
                        var ledger=new LedgerService(new SqliteGrantStore(db),Clock.fixed(at,ZoneOffset.UTC));
                        var page=ledger.page(filter);
                        assertEquals(at,page.observedAt());
                        nextCursor=page.nextCursor();
                        for(var t:page.transactions()) {
                            assertEquals(t,ledger.detail(account,t.ref()).orElseThrow());
                        }
                        results.add("L:"+page.hasMore()+":"+page.transactions().stream()
                                .map(t->t.ref().type()+"/"+t.requestId()+"="+t.effectUnits()).collect(Collectors.joining(",")));
                    }
                    case "history" -> {
                        fields(step,"op","at","account","asOf");
                        var ledger=new LedgerService(new SqliteGrantStore(db),Clock.fixed(at,ZoneOffset.UTC));
                        var snap=ledger.historical(account,time(step,"asOf"));
                        assertEquals(time(step,"asOf"),snap.observedAt());
                        var rows=new ArrayList<String>();
                        for(var a:snap.assets()) {
                            assertEquals(a.batch().originalQuantity(),a.consumed().add(a.pending()).add(a.available()).add(a.expired()).add(a.frozen()).add(a.revoked()));
                            assertTrue(a.registeredExpired().units()<=a.expired().units());
                            rows.add(a.batch().source().reference()+"="+a.consumed().units()+"/"+a.pending().units()+"/"+a.available().units()
                                    +"/"+a.expired().units()+"/"+a.registeredExpired().units()+"/"+a.frozen().units()+"/"+a.revoked().units());
                        }
                        Collections.sort(rows);
                        results.add("H:"+snap.available().units()+":"+snap.pending().units()+":"+snap.frozen().units()+":"+String.join(",",rows));
                    }
                    case "audit" -> {
                        fields(step,"op","at","account");
                        var ledger=new LedgerService(new SqliteGrantStore(db),Clock.fixed(at,ZoneOffset.UTC));
                        var audit=ledger.audit(account);
                        assertEquals(at,audit.observedAt());
                        results.add("AUD:"+audit.status()+":"+audit.findings().stream().map(Ledger.Finding::code).sorted().collect(Collectors.joining(",")));
                    }
                    case "snapshot" -> {
                        fields(step, "op", "at", "account");
                        var snap = svc.snapshot(account);
                        var rows = new ArrayList<String>();
                        for (var a : snap.assets()) {
                            assertEquals(a.batch().originalQuantity(), a.consumed().add(a.pending()).add(a.available()).add(a.expired()).add(a.frozen()).add(a.revoked()));
                            assertTrue(a.registeredExpired().units() <= a.expired().units());
                            rows.add(a.batch().source().reference() + "=" + a.consumed().units() + "/" + a.pending().units()
                                    + "/" + a.available().units() + "/" + a.expired().units() + "/" + a.registeredExpired().units() + "/" + a.frozen().units() + (correction ? "/" + a.revoked().units() : ""));
                        }
                        Collections.sort(rows);
                        results.add("S:" + snap.available().units() + ":" + snap.pending().units() + ":" + snap.frozen().units() + ":" + String.join(",", rows));
                    }
                    case "expire" -> {
                        fields(step, "op", "at", "account", "key");
                        String key = string(step, "key");
                        var prior = svc.findExpiration("caller", key);
                        var receipt = svc.expire(new ExpirationRequest("caller", key, account));
                        prior.ifPresent(p -> assertEquals(p, receipt));
                        var labels = labels(svc, account);
                        assertEquals(receipt, svc.findExpiration("caller", key).orElseThrow());
                        results.add((prior.isPresent() ? "ER:" : "E:") + receipt.batches().stream()
                                .map(b -> labels.get(b.batchId()) + "=" + b.quantity().units()).sorted().collect(Collectors.joining(",")));
                    }
                    default -> throw new IllegalArgumentException("Unknown reservation step");
                }
            } catch (DomainException ex) {
                results.add(ex.code());
            }
        }
        assertEquals(array(scenario.then(), "results"), MAPPER.valueToTree(results), scenario.id());
    }

    private static String correctionEffects(GrantService svc,String account,List<Correction.Effect> effects,boolean sort) {
        var labels=labels(svc,account);
        var values=effects.stream().map(e->labels.get(e.batchId())+"="+e.flow()+"="+e.quantity().units());
        return (sort?values.sorted():values).collect(Collectors.joining(","));
    }

    private static Map<String, String> labels(GrantService svc, String account) {
        return svc.assets(account).stream().collect(Collectors.toMap(AssetBatch::id, b -> b.source().reference()));
    }

    private static Quantity quantity(JsonNode node, String field, int scale) {
        String input = string(node, field);
        if (!input.matches("0|[1-9][0-9]*")) {
            throw new IllegalArgumentException("Expected canonical unsigned units");
        }
        return new Quantity(Long.parseLong(input), scale);
    }

    private static Instant time(JsonNode node, String field) {
        return node.get(field).isNull() ? null : OffsetDateTime.parse(string(node, field)).toInstant();
    }

    private static String nullableText(JsonNode node, String field) {
        if (node.path(field).isNull()) {
            return null;
        }
        if (!node.path(field).isTextual()) {
            throw new IllegalArgumentException("Expected text or null");
        }
        return node.get(field).textValue();
    }

    private static void fields(JsonNode node, String... expected) {
        var actual = new HashSet<String>();
        node.fieldNames().forEachRemaining(actual::add);
        if (!node.isObject() || !actual.equals(Set.of(expected))) {
            throw new IllegalArgumentException("Unexpected fields: " + actual);
        }
    }

    private static JsonNode array(JsonNode node, String field) {
        if (!node.path(field).isArray()) {
            throw new IllegalArgumentException("Expected array: " + field);
        }
        return node.get(field);
    }

    private static String string(JsonNode node, String field) {
        if (!node.path(field).isTextual() || node.path(field).textValue().isBlank()) {
            throw new IllegalArgumentException("Expected string: " + field);
        }
        return node.get(field).textValue();
    }
}
