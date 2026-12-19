-- Gives a unit of stock back on the buy side after a failed payment, and lets the
-- user buy again. Atomic, so a concurrent buy never sees half of it.
--
-- KEYS[1]  sale:{saleId}:stock
-- KEYS[2]  sale:{saleId}:buyers
-- ARGV[1]  user id
--
-- A missing stock key means the sale is not buyable (never seeded or removed):
-- do not resurrect it with a stock of 1.

if redis.call('EXISTS', KEYS[1]) == 1 then
    redis.call('INCR', KEYS[1])
end
redis.call('SREM', KEYS[2], ARGV[1])
return 1
