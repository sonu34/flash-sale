-- Atomic buy reservation: idempotency check + one-per-user check + stock decrement
-- + order id allocation, in one step, so no interleaving of concurrent requests
-- (from any number of sale-api instances) can oversell or double-sell.
--
-- KEYS[1]  sale:{saleId}:stock   string counter
-- KEYS[2]  sale:{saleId}:buyers  set of user ids
-- KEYS[3]  idem:{key}            hash: order_id, user_id, sale_id, status
--                                (status starts PENDING; order-worker sets PAID/FAILED)
-- KEYS[4]  order:id:seq          order id counter (see below)
-- ARGV[1]  user id
-- ARGV[2]  sale id
-- ARGV[3]  idempotency record TTL, seconds
--
-- Returns { outcome, orderId-or-empty, status-or-empty }

local idem = redis.call('HMGET', KEYS[3], 'order_id', 'user_id', 'sale_id', 'status')
if idem[1] then
    if idem[2] == ARGV[1] and idem[3] == ARGV[2] then
        return { 'DUPLICATE', idem[1], idem[4] or 'PENDING' }  -- replay: latest known status
    end
    return { 'KEY_REUSED', '', '' }                  -- same key, different request
end

local stock = redis.call('GET', KEYS[1])
if not stock then
    return { 'NO_SALE', '', '' }                     -- unknown sale, or stock never seeded
end
if redis.call('SISMEMBER', KEYS[2], ARGV[1]) == 1 then
    return { 'ALREADY_BOUGHT', '', '' }
end
if tonumber(stock) <= 0 then
    return { 'SOLD_OUT', '', '' }
end

-- Order id = (seconds since 2026-01-01) * 2^20 + (counter mod 2^20).
-- The time part means a lost/reset counter (Redis restart, failover) cannot re-issue
-- an id from an earlier second, which would collide with orders.id in MySQL.
-- Unique for up to 1,048,576 orders/second; stays below 2^53, so it is exact as a
-- Lua double and as a JavaScript number.
local t = redis.call('TIME')
local seconds = tonumber(t[1]) - 1767225600
local seq = redis.call('INCR', KEYS[4]) % 1048576
local orderId = string.format('%.0f', seconds * 1048576 + seq)

redis.call('DECR', KEYS[1])
redis.call('SADD', KEYS[2], ARGV[1])
redis.call('HSET', KEYS[3], 'order_id', orderId, 'user_id', ARGV[1], 'sale_id', ARGV[2],
    'status', 'PENDING')
redis.call('EXPIRE', KEYS[3], ARGV[3])
return { 'RESERVED', orderId, 'PENDING' }
