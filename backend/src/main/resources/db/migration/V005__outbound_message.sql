-- B0-09: the outbound queue of e-mails and SMS (docs/development/tasks/B0-09.md, decision D-23).
--
-- A message is written in the transaction of the business operation that wants it and is sent later by the worker,
-- outside any transaction. Recipient, subject and body exist here only as AES-256-GCM ciphertext (payload) under
-- the key named by key_id. The ciphertext is erased when the message reaches a final state; the row without it is
-- kept for the retention period and then deleted.
--
-- States:
--   PENDING     waiting for the attempt due at due_at (the first one, or a retry)
--   PROCESSING  claimed by a worker until due_at (the lease); only the holder of lease_token may record the result
--   SENT        accepted by the provider (not "delivered to the recipient": no provider reports that here)
--   FAILED      refused for good, or out of attempts
--   EXPIRED     not sent before expires_at
create table outbound_message (
    id                 uuid         primary key,
    channel            varchar(8)   not null,
    category           varchar(64)  not null,
    language           varchar(2)   not null,
    status             varchar(16)  not null,
    key_id             varchar(32),
    payload            bytea,
    attempts           integer      not null,
    max_attempts       integer      not null,
    lease_token        uuid,
    due_at             timestamptz,
    created_at         timestamptz  not null,
    expires_at         timestamptz  not null,
    finished_at        timestamptz,
    failure            varchar(32),
    provider_reference varchar(200),

    constraint ck_outbound_message_channel check (channel in ('EMAIL', 'SMS')),
    constraint ck_outbound_message_category check (category ~ '^[a-z][a-z0-9]*([.-][a-z0-9]+)*$'),
    constraint ck_outbound_message_language check (language in ('ru', 'kk')),
    constraint ck_outbound_message_status check (status in ('PENDING', 'PROCESSING', 'SENT', 'FAILED', 'EXPIRED')),
    constraint ck_outbound_message_key_id check (key_id ~ '^[a-z0-9][a-z0-9-]{0,31}$'),
    -- format byte, 12-byte nonce, at least the 16-byte tag
    constraint ck_outbound_message_payload_size check (octet_length(payload) between 29 and 262144),
    constraint ck_outbound_message_attempts check (attempts >= 0 and attempts <= max_attempts),
    constraint ck_outbound_message_max_attempts check (max_attempts between 1 and 100),
    constraint ck_outbound_message_failure check (failure ~ '^[A-Z][A-Z0-9_]{0,31}$'),
    constraint ck_outbound_message_expiry check (expires_at > created_at),
    -- the ciphertext and its key live exactly as long as the message can still be sent
    constraint ck_outbound_message_payload_live check (
        (status in ('PENDING', 'PROCESSING')) = (payload is not null)
        and (payload is null) = (key_id is null)
        and (status in ('PENDING', 'PROCESSING')) = (due_at is not null)),
    constraint ck_outbound_message_lease check ((status = 'PROCESSING') = (lease_token is not null)),
    constraint ck_outbound_message_finished check ((status in ('SENT', 'FAILED', 'EXPIRED')) = (finished_at is not null)),
    constraint ck_outbound_message_failed_reason check (status not in ('FAILED', 'EXPIRED') or failure is not null)
);

-- the worker: the earliest due message that is waiting or whose lease ran out
create index ix_outbound_message_due on outbound_message (due_at, id) where status in ('PENDING', 'PROCESSING');
-- the cleanup: finished messages past the retention period
create index ix_outbound_message_finished_at on outbound_message (finished_at) where finished_at is not null;
