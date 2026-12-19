-- Token bucket rate limiter. Runs atomically inside Redis, so concurrent requests
-- from any number of sale-api instances can never over-spend a bucket.
--
-- KEYS[1]  bucket key, e.g. rl:user:{userId}  (hash: tokens, last_refill)
-- ARGV[1]  capacity                 (max tokens, > 0)
-- ARGV[2]  refill rate, tokens/sec  (> 0, may be fractional)
-- ARGV[3]  tokens requested         (usually 1)
--
-- Returns { allowed (1|0), remaining whole tokens, retry_after_ms (0 if allowed) }

local capacity  = tonumber(ARGV[1])
local rate      = tonumber(ARGV[2])
local requested = tonumber(ARGV[3])

-- Redis server time, not the caller's clock: every instance agrees on "now".
-- Milliseconds keep the value at 13 digits, which Lua's tostring stores exactly.
local t   = redis.call('TIME')
local now = tonumber(t[1]) * 1000 + math.floor(tonumber(t[2]) / 1000)

local bucket = redis.call('HMGET', KEYS[1], 'tokens', 'last_refill')
local tokens = tonumber(bucket[1])
local last   = tonumber(bucket[2])
if tokens == nil or last == nil then
    tokens = capacity          -- new (or expired) bucket starts full
    last   = now
end

local elapsed = math.max(0, now - last)
tokens = math.min(capacity, tokens + elapsed * rate / 1000)

local allowed = 0
local retry_after_ms = 0
if tokens >= requested then
    tokens  = tokens - requested
    allowed = 1
else
    retry_after_ms = math.ceil((requested - tokens) * 1000 / rate)
end

redis.call('HSET', KEYS[1], 'tokens', tostring(tokens), 'last_refill', tostring(now))
-- Once the bucket would be full again it is equivalent to a missing key, so let it expire.
redis.call('PEXPIRE', KEYS[1], math.ceil((capacity - tokens) * 1000 / rate) + 1000)

-- Lua numbers are truncated to integers in the reply, so only return whole values.
return { allowed, math.floor(tokens), retry_after_ms }
