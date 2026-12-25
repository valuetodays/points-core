-- EXP-08 schema frozen from a2b842aca79cef8db4cbdcf78daed50addefb712 (foundation and grant store DDL).
-- Data is a synthetic coherent legacy ledger, not a production export.
CREATE TABLE IF NOT EXISTS account (
    id TEXT PRIMARY KEY NOT NULL,
    owner_type TEXT NOT NULL,
    owner_id TEXT NOT NULL,
    scale INTEGER NOT NULL CHECK(scale BETWEEN 0 AND 18),
    status TEXT NOT NULL CHECK(status = 'ACTIVE'),
    UNIQUE(id, scale)
) STRICT;

CREATE TABLE IF NOT EXISTS asset_batch (
    id TEXT PRIMARY KEY NOT NULL,
    account_id TEXT NOT NULL,
    nature TEXT NOT NULL,
    source_domain TEXT NOT NULL,
    source_type TEXT NOT NULL,
    source_reference TEXT NOT NULL,
    units INTEGER NOT NULL CHECK(units > 0),
    scale INTEGER NOT NULL CHECK(scale BETWEEN 0 AND 18),
    FOREIGN KEY(account_id, scale) REFERENCES account(id, scale)
) STRICT;

CREATE TABLE IF NOT EXISTS grant_tx (
    id TEXT PRIMARY KEY NOT NULL,
    caller TEXT NOT NULL, request_id TEXT NOT NULL,
    account_id TEXT NOT NULL, scale INTEGER NOT NULL,
    occurred_at TEXT NOT NULL, balance_after INTEGER NOT NULL CHECK(balance_after >= 0),
    UNIQUE(caller, request_id), UNIQUE(id, account_id, scale),
    FOREIGN KEY(account_id, scale) REFERENCES account(id, scale)
) STRICT;

CREATE TABLE IF NOT EXISTS grant_batch (
    id TEXT PRIMARY KEY NOT NULL, grant_id TEXT NOT NULL,
    ordinal INTEGER NOT NULL CHECK(ordinal >= 0),
    account_id TEXT NOT NULL, scale INTEGER NOT NULL,
    nature TEXT NOT NULL, source_domain TEXT NOT NULL, source_type TEXT NOT NULL,
    source_reference TEXT NOT NULL, units INTEGER NOT NULL CHECK(units > 0),
    UNIQUE(grant_id, ordinal),
    FOREIGN KEY(grant_id,account_id,scale) REFERENCES grant_tx(id,account_id,scale)
) STRICT;

CREATE INDEX IF NOT EXISTS grant_batch_account ON grant_batch(account_id);

CREATE UNIQUE INDEX IF NOT EXISTS grant_batch_identity_account ON grant_batch(id,account_id);

CREATE TABLE IF NOT EXISTS grant_validity (
    batch_id TEXT PRIMARY KEY NOT NULL, requested_start TEXT,
    effective_at TEXT NOT NULL, expires_at TEXT,
    FOREIGN KEY(batch_id) REFERENCES grant_batch(id)
) STRICT;

CREATE TABLE IF NOT EXISTS expiration_scan (
    id TEXT PRIMARY KEY NOT NULL, caller TEXT NOT NULL, request_id TEXT NOT NULL,
    account_id TEXT NOT NULL, registered_at TEXT NOT NULL,
    UNIQUE(caller, request_id), UNIQUE(id,account_id),
    FOREIGN KEY(account_id) REFERENCES account(id)
) STRICT;

CREATE TABLE IF NOT EXISTS expiration_entry (
    batch_id TEXT PRIMARY KEY NOT NULL, scan_id TEXT NOT NULL, account_id TEXT NOT NULL,
    ordinal INTEGER NOT NULL CHECK(ordinal >= 0), units INTEGER NOT NULL CHECK(units > 0),
    scale INTEGER NOT NULL CHECK(scale BETWEEN 0 AND 18), expires_at TEXT NOT NULL,
    UNIQUE(scan_id,ordinal),
    FOREIGN KEY(scan_id,account_id) REFERENCES expiration_scan(id,account_id),
    FOREIGN KEY(batch_id,account_id) REFERENCES grant_batch(id,account_id),
    FOREIGN KEY(batch_id) REFERENCES grant_validity(batch_id)
) STRICT;

CREATE UNIQUE INDEX IF NOT EXISTS grant_batch_identity_account_scale ON grant_batch(id,account_id,scale);

CREATE TABLE IF NOT EXISTS grant_scope (
    batch_id TEXT NOT NULL, purpose TEXT NOT NULL,
    PRIMARY KEY(batch_id,purpose),
    FOREIGN KEY(batch_id) REFERENCES grant_batch(id)
) STRICT;

CREATE TABLE IF NOT EXISTS consumption_policy (
    version TEXT PRIMARY KEY NOT NULL, default_rank INTEGER NOT NULL CHECK(default_rank >= 0)
) STRICT;

CREATE TABLE IF NOT EXISTS consumption_policy_rank (
    version TEXT NOT NULL, nature TEXT NOT NULL, rank INTEGER NOT NULL CHECK(rank >= 0),
    PRIMARY KEY(version,nature),
    FOREIGN KEY(version) REFERENCES consumption_policy(version)
) STRICT;

CREATE TABLE IF NOT EXISTS consumption_tx (
    id TEXT PRIMARY KEY NOT NULL, caller TEXT NOT NULL, request_id TEXT NOT NULL,
    account_id TEXT NOT NULL, scale INTEGER NOT NULL, occurred_at TEXT NOT NULL,
    units INTEGER NOT NULL CHECK(units > 0), purpose TEXT,
    source_domain TEXT NOT NULL, source_type TEXT NOT NULL, source_reference TEXT NOT NULL,
    policy_version TEXT NOT NULL, balance_after INTEGER NOT NULL CHECK(balance_after >= 0),
    eligible_after INTEGER NOT NULL CHECK(eligible_after >= 0 AND eligible_after <= balance_after),
    UNIQUE(caller,request_id), UNIQUE(id,account_id,scale),
    FOREIGN KEY(account_id,scale) REFERENCES account(id,scale),
    FOREIGN KEY(policy_version) REFERENCES consumption_policy(version)
) STRICT;

CREATE TABLE IF NOT EXISTS consumption_entry (
    tx_id TEXT NOT NULL, batch_id TEXT NOT NULL, account_id TEXT NOT NULL, scale INTEGER NOT NULL,
    ordinal INTEGER NOT NULL CHECK(ordinal >= 0), units INTEGER NOT NULL CHECK(units > 0),
    PRIMARY KEY(tx_id,ordinal), UNIQUE(tx_id,batch_id),
    FOREIGN KEY(tx_id,account_id,scale) REFERENCES consumption_tx(id,account_id,scale),
    FOREIGN KEY(batch_id,account_id,scale) REFERENCES grant_batch(id,account_id,scale)
) STRICT;

CREATE INDEX IF NOT EXISTS consumption_entry_batch ON consumption_entry(batch_id);

CREATE TABLE IF NOT EXISTS reservation (
    id TEXT PRIMARY KEY NOT NULL, caller TEXT NOT NULL, request_id TEXT NOT NULL,
    account_id TEXT NOT NULL, scale INTEGER NOT NULL, units INTEGER NOT NULL CHECK(units>0),
    purpose TEXT, source_domain TEXT NOT NULL, source_type TEXT NOT NULL, source_reference TEXT NOT NULL,
    deadline TEXT, occurred_at TEXT NOT NULL, policy_version TEXT NOT NULL,
    available_after INTEGER NOT NULL CHECK(available_after>=0),
    eligible_after INTEGER NOT NULL CHECK(eligible_after BETWEEN 0 AND available_after),
    frozen_after INTEGER NOT NULL CHECK(frozen_after>=0),
    UNIQUE(caller,request_id), UNIQUE(id,account_id,scale),
    FOREIGN KEY(account_id,scale) REFERENCES account(id,scale),
    FOREIGN KEY(policy_version) REFERENCES consumption_policy(version)
) STRICT;

CREATE TABLE IF NOT EXISTS reservation_allocation (
    reservation_id TEXT NOT NULL, batch_id TEXT NOT NULL, account_id TEXT NOT NULL,
    scale INTEGER NOT NULL, ordinal INTEGER NOT NULL CHECK(ordinal>=0), units INTEGER NOT NULL CHECK(units>0),
    PRIMARY KEY(reservation_id,batch_id), UNIQUE(reservation_id,ordinal),
    UNIQUE(reservation_id,batch_id,account_id,scale),
    FOREIGN KEY(reservation_id,account_id,scale) REFERENCES reservation(id,account_id,scale),
    FOREIGN KEY(batch_id,account_id,scale) REFERENCES grant_batch(id,account_id,scale)
) STRICT;

CREATE TABLE IF NOT EXISTS reservation_action (
    id TEXT PRIMARY KEY NOT NULL, reservation_id TEXT NOT NULL, caller TEXT NOT NULL, request_id TEXT NOT NULL,
    account_id TEXT NOT NULL, scale INTEGER NOT NULL, operation TEXT NOT NULL,
    mode TEXT NOT NULL, units INTEGER NOT NULL CHECK(units>=0),
    source_domain TEXT NOT NULL, source_type TEXT NOT NULL, source_reference TEXT NOT NULL,
    occurred_at TEXT NOT NULL, policy_version TEXT NOT NULL,
    available_after INTEGER NOT NULL CHECK(available_after>=0),
    eligible_after INTEGER NOT NULL CHECK(eligible_after BETWEEN 0 AND available_after),
    frozen_after INTEGER NOT NULL CHECK(frozen_after>=0),
    settled_after INTEGER NOT NULL CHECK(settled_after>=0), released_after INTEGER NOT NULL CHECK(released_after>=0),
    remaining_after INTEGER NOT NULL CHECK(remaining_after>=0),
    CHECK((operation='RELEASE' AND mode='RELEASE' AND units>0)
      OR (operation='SETTLE' AND (mode='FINAL' OR (mode='PARTIAL' AND units>0)))),
    UNIQUE(operation,caller,request_id), UNIQUE(id,reservation_id,account_id,scale),
    FOREIGN KEY(reservation_id,account_id,scale) REFERENCES reservation(id,account_id,scale),
    FOREIGN KEY(policy_version) REFERENCES consumption_policy(version)
) STRICT;

CREATE TABLE IF NOT EXISTS reservation_effect (
    action_id TEXT NOT NULL, reservation_id TEXT NOT NULL, batch_id TEXT NOT NULL, account_id TEXT NOT NULL,
    scale INTEGER NOT NULL, ordinal INTEGER NOT NULL CHECK(ordinal>=0),
    kind TEXT NOT NULL CHECK(kind IN ('SETTLE','RELEASE_AVAILABLE','RELEASE_EXPIRED')),
    units INTEGER NOT NULL CHECK(units>0), PRIMARY KEY(action_id,ordinal),
    FOREIGN KEY(action_id,reservation_id,account_id,scale)
        REFERENCES reservation_action(id,reservation_id,account_id,scale),
    FOREIGN KEY(reservation_id,batch_id,account_id,scale)
        REFERENCES reservation_allocation(reservation_id,batch_id,account_id,scale)
) STRICT;

CREATE INDEX IF NOT EXISTS reservation_allocation_batch ON reservation_allocation(batch_id);

CREATE INDEX IF NOT EXISTS reservation_effect_batch ON reservation_effect(batch_id,kind);

CREATE INDEX IF NOT EXISTS reservation_effect_allocation ON reservation_effect(reservation_id,batch_id,kind);

CREATE UNIQUE INDEX IF NOT EXISTS reservation_action_identity_account_scale ON reservation_action(id,account_id,scale);

CREATE TABLE IF NOT EXISTS refund_tx (
    id TEXT PRIMARY KEY NOT NULL, caller TEXT NOT NULL, request_id TEXT NOT NULL,
    account_id TEXT NOT NULL, scale INTEGER NOT NULL, consumption_id TEXT, settlement_id TEXT,
    units INTEGER NOT NULL CHECK(units>0),
    source_domain TEXT NOT NULL, source_type TEXT NOT NULL, source_reference TEXT NOT NULL,
    occurred_at TEXT NOT NULL, policy_version TEXT NOT NULL,
    available_after INTEGER NOT NULL CHECK(available_after>=0),
    pending_after INTEGER NOT NULL CHECK(pending_after>=0),
    frozen_after INTEGER NOT NULL CHECK(frozen_after>=0),
    refundable_after INTEGER NOT NULL CHECK(refundable_after>=0),
    CHECK((consumption_id IS NULL)!=(settlement_id IS NULL)),
    UNIQUE(caller,request_id), UNIQUE(id,account_id,scale),
    FOREIGN KEY(consumption_id,account_id,scale) REFERENCES consumption_tx(id,account_id,scale),
    FOREIGN KEY(settlement_id,account_id,scale) REFERENCES reservation_action(id,account_id,scale),
    FOREIGN KEY(policy_version) REFERENCES consumption_policy(version)
) STRICT;

CREATE TABLE IF NOT EXISTS refund_entry (
    tx_id TEXT NOT NULL, batch_id TEXT NOT NULL, account_id TEXT NOT NULL, scale INTEGER NOT NULL,
    ordinal INTEGER NOT NULL CHECK(ordinal>=0), units INTEGER NOT NULL CHECK(units>0),
    flow TEXT NOT NULL CHECK(flow IN ('AVAILABLE','EXPIRED')),
    PRIMARY KEY(tx_id,ordinal), UNIQUE(tx_id,batch_id),
    FOREIGN KEY(tx_id,account_id,scale) REFERENCES refund_tx(id,account_id,scale),
    FOREIGN KEY(batch_id,account_id,scale) REFERENCES grant_batch(id,account_id,scale)
) STRICT;

CREATE INDEX IF NOT EXISTS refund_consumption ON refund_tx(consumption_id);

CREATE INDEX IF NOT EXISTS refund_settlement ON refund_tx(settlement_id);

CREATE INDEX IF NOT EXISTS refund_entry_batch ON refund_entry(batch_id,flow);

CREATE TABLE IF NOT EXISTS revocation_tx (
    id TEXT PRIMARY KEY NOT NULL, caller TEXT NOT NULL, request_id TEXT NOT NULL,
    grant_id TEXT NOT NULL, account_id TEXT NOT NULL, scale INTEGER NOT NULL,
    source_domain TEXT NOT NULL, source_type TEXT NOT NULL, source_reference TEXT NOT NULL,
    occurred_at TEXT NOT NULL,
    available_after INTEGER NOT NULL CHECK(available_after>=0),
    pending_after INTEGER NOT NULL CHECK(pending_after>=0),
    frozen_after INTEGER NOT NULL CHECK(frozen_after>=0),
    UNIQUE(caller,request_id), UNIQUE(id,account_id,scale),
    FOREIGN KEY(grant_id,account_id,scale) REFERENCES grant_tx(id,account_id,scale)
) STRICT;

CREATE TABLE IF NOT EXISTS revocation_entry (
    tx_id TEXT NOT NULL, batch_id TEXT NOT NULL, account_id TEXT NOT NULL, scale INTEGER NOT NULL,
    ordinal INTEGER NOT NULL CHECK(ordinal>=0), units INTEGER NOT NULL CHECK(units>0),
    flow TEXT NOT NULL CHECK(flow IN ('PENDING_REVOKED','AVAILABLE_REVOKED')),
    PRIMARY KEY(tx_id,ordinal), UNIQUE(tx_id,batch_id),
    FOREIGN KEY(tx_id,account_id,scale) REFERENCES revocation_tx(id,account_id,scale),
    FOREIGN KEY(batch_id,account_id,scale) REFERENCES grant_batch(id,account_id,scale)
) STRICT;

CREATE INDEX IF NOT EXISTS revocation_entry_batch ON revocation_entry(batch_id);

INSERT INTO account VALUES ('legacy','person','user-legacy',0,'ACTIVE');
INSERT INTO account VALUES ('foundation-only','organization','old-org',2,'ACTIVE');
INSERT INTO asset_batch VALUES ('metadata','foundation-only','gift','legacy','fixture','raw',123,2);
INSERT INTO grant_tx VALUES ('g','legacy-service','grant','legacy',0,'2026-12-25T00:00:00Z',100);
INSERT INTO grant_batch VALUES ('b','g',0,'legacy',0,'gift','legacy','fixture','old',100);
INSERT INTO grant_validity VALUES ('b',NULL,'2026-12-25T00:00:00Z','2026-12-25T00:01:00Z');
INSERT INTO grant_scope VALUES ('b','compute');
INSERT INTO consumption_policy VALUES ('v1',1);
INSERT INTO consumption_policy_rank VALUES ('v1','gift',0);
INSERT INTO consumption_tx VALUES ('c','legacy-service','consume','legacy',0,'2026-12-25T00:00:01Z',20,'compute','legacy','fixture','old','v1',80,80);
INSERT INTO consumption_entry VALUES ('c','b','legacy',0,0,20);
INSERT INTO reservation VALUES ('f','legacy-service','freeze','legacy',0,30,'compute','legacy','fixture','old',NULL,'2026-12-25T00:00:02Z','v1',50,50,30);
INSERT INTO reservation_allocation VALUES ('f','b','legacy',0,0,30);
INSERT INTO reservation_action VALUES ('s','f','legacy-service','settle','legacy',0,'SETTLE','PARTIAL',10,'legacy','fixture','old','2026-12-25T00:00:03Z','v1',50,50,20,10,0,20);
INSERT INTO reservation_effect VALUES ('s','f','b','legacy',0,0,'SETTLE',10);
INSERT INTO reservation_action VALUES ('l','f','legacy-service','release','legacy',0,'RELEASE','RELEASE',20,'legacy','fixture','old','2026-12-25T00:00:04Z','v1',70,70,0,10,20,0);
INSERT INTO reservation_effect VALUES ('l','f','b','legacy',0,0,'RELEASE_AVAILABLE',20);
INSERT INTO refund_tx VALUES ('r','legacy-service','refund','legacy',0,'c',NULL,20,'legacy','fixture','old','2026-12-25T00:00:05Z','v1',90,0,0,0);
INSERT INTO refund_entry VALUES ('r','b','legacy',0,0,20,'AVAILABLE');
INSERT INTO revocation_tx VALUES ('v','legacy-service','revoke','g','legacy',0,'legacy','fixture','old','2026-12-25T00:00:06Z',80,0,0);
INSERT INTO revocation_entry VALUES ('v','b','legacy',0,0,10,'AVAILABLE_REVOKED');
INSERT INTO expiration_scan VALUES ('e','legacy-service','expire','legacy','2026-12-25T00:01:00Z');
INSERT INTO expiration_entry VALUES ('b','e','legacy',0,80,0,'2026-12-25T00:01:00Z');
