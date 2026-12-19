-- Records an order's latest status in its idempotency record, so a replayed buy
-- request (same Idempotency-Key) answers with it instead of a stale PENDING.
--
-- KEYS[1]  idem:{key}   hash written by sale-api's buy_reserve.lua
-- ARGV[1]  order id
-- ARGV[2]  status (PAID / FAILED)
--
-- Only touches a record that exists and belongs to this order: never recreates an
-- expired record (it would have no TTL) or overwrites one for another order.
-- Returns 1 if written, 0 otherwise.

if redis.call('HGET', KEYS[1], 'order_id') ~= ARGV[1] then
    return 0
end
redis.call('HSET', KEYS[1], 'status', ARGV[2])
return 1
