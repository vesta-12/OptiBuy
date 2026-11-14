-- B0-10: the id of the request that queued the message (docs/development/tasks/B0-10.md, decision D-24).
--
-- The worker writes it into the log lines of every attempt (http.request.id), so the lines of one request show
-- what it caused later. NULL for a message queued outside a request (a background job). The value is the
-- X-Request-Id of that request: the client's own token or a server UUID, never personal data. It stays after the
-- ciphertext is erased and goes with the row at the end of the retention period.
alter table outbound_message add column request_id varchar(64);

alter table outbound_message add constraint ck_outbound_message_request_id
    check (request_id ~ '^[A-Za-z0-9._-]{1,64}$');
