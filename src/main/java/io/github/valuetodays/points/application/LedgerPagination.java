package io.github.valuetodays.points.application;

import io.github.valuetodays.points.domain.DomainException;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.Instant;
import java.util.*;
import static io.github.valuetodays.points.application.Ledger.*;

/** Stateless filter-bound cursor. The cursor is a stable sorting key, not an authorization token. */
final class LedgerPagination {
    private static final Base64.Encoder ENCODE=Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder DECODE=Base64.getUrlDecoder();
    static final Comparator<Transaction> ORDER=Comparator.comparing(Transaction::occurredAt).reversed()
            .thenComparing(t->t.ref().type()).thenComparing(t->t.ref().id());

    static boolean matches(Filter f,Transaction t) {
        return f.accountId().equals(t.accountId())
                && (f.types().isEmpty() || f.types().contains(t.ref().type()))
                && (f.caller()==null || f.caller().equals(t.caller()))
                && (f.source()==null || f.source().equals(t.source()) || t.details().stream().anyMatch(d->f.source().equals(d.source())))
                && (f.from()==null || !t.occurredAt().isBefore(f.from()))
                && (f.to()==null || t.occurredAt().isBefore(f.to()));
    }

    static Page page(Filter f,List<Transaction> ordered,Instant observed) {
        int start=0;
        if(f.cursor()!=null) {
            String[] parts=f.cursor().split("\\.",-1);
            try {
                if(parts.length!=5 || !parts[0].equals("v1") || !parts[1].equals(signature(f))) {
                    throw new IllegalArgumentException("cursor version or filter");
                }
                Instant time=Instant.parse(decode(parts[2]));
                Type type=Type.valueOf(parts[3]);
                String id=decode(parts[4]);
                // Successful committed headers are immutable and cannot disappear on a sound ledger.
                boolean found=false;
                for(int i=0;i<ordered.size();i++) {
                    var t=ordered.get(i);
                    if(t.occurredAt().equals(time) && t.ref().type()==type && t.ref().id().equals(id)) {
                        start=i+1;
                        found=true;
                        break;
                    }
                }
                if(!found) {
                    throw new IllegalArgumentException("unknown cursor boundary");
                }
            } catch(IllegalArgumentException|java.time.DateTimeException ex) {
                throw new DomainException("INVALID_LEDGER_CURSOR");
            }
        }
        int end=start+Math.min(f.limit(),ordered.size()-start);
        boolean more=end<ordered.size();
        var values=ordered.subList(start,end);
        String next=more?cursor(f,values.getLast()):null;
        return new Page(observed,values,more,next);
    }

    private static String cursor(Filter f,Transaction last) {
        return "v1."+signature(f)+"."+encode(last.occurredAt().toString())+"."+last.ref().type()+"."+encode(last.ref().id());
    }

    private static String signature(Filter f) {
        var components=new ArrayList<String>();
        components.add(f.accountId());
        components.add(f.types().stream().sorted().map(Enum::name).reduce("",(a,b)->a+","+b));
        components.add(f.caller());
        components.add(f.source()==null?null:f.source().domain());
        components.add(f.source()==null?null:f.source().type());
        components.add(f.source()==null?null:f.source().reference());
        components.add(f.from()==null?null:f.from().toString());
        components.add(f.to()==null?null:f.to().toString());
        components.add(Integer.toString(f.limit()));
        var key=new StringBuilder();
        for(String part:components) {
            if(part==null) {
                key.append("-1:");
            } else {
                key.append(part.length()).append(':').append(part);
            }
        }
        try {
            return ENCODE.encodeToString(MessageDigest.getInstance("SHA-256").digest(key.toString().getBytes(StandardCharsets.UTF_8)));
        } catch(NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable",ex);
        }
    }
    private static String encode(String s) { return ENCODE.encodeToString(s.getBytes(StandardCharsets.UTF_8)); }
    private static String decode(String s) { return new String(DECODE.decode(s),StandardCharsets.UTF_8); }
}
