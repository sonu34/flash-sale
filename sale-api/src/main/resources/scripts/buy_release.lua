-- Undoes a reservation made by buy_reserve.lua (e.g. the Kafka publish failed).
-- Guarded by the order id, so it releases at most once and never touches a
-- reservation that belongs to someone else.
--
-- KEYS[1]  sale:{saleId}:stock
-- KEYS[2]  sale:{saleId}:buyers
-- KEYS[3]  idem:{key}
-- ARGV[1]  user id
-- ARGV[2]  order id
--
-- Returns 1 if released, 0 if there was nothing (left) to release.

if redis.call('HGET', KEYS[3], 'order_id') ~= ARGV[2] then
    return 0
end
redis.call('DEL', KEYS[3])
redis.call('SREM', KEYS[2], ARGV[1])
redis.call('INCR', KEYS[1])
return 1
