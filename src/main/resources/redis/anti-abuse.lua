-- 单个“策略 + IP”的原子检查：滑动窗口、违规计数、临时封禁在同一次脚本执行中完成。
-- KEYS[1]：已放行请求的 ZSET；KEYS[2]：超额违规计数；KEYS[3]：临时封禁标记。
-- ARGV[1]：窗口毫秒；ARGV[2]：额度；ARGV[3]：请求 UUID；ARGV[4]：触发封禁违规次数；ARGV[5]：封禁毫秒。
-- 返回 {是否放行(1/0), 建议等待毫秒, 是否封禁(1/0), 已占额度(-1 表示封禁未查窗口)}。
local window = tonumber(ARGV[1])
local limit = tonumber(ARGV[2])
local banAfter = tonumber(ARGV[4])
local banDuration = tonumber(ARGV[5])
local banTtl = redis.call('PTTL', KEYS[3])
if banTtl > 0 then
    return {0, banTtl, 1, -1}
end
local clock = redis.call('TIME')
local now = tonumber(clock[1]) * 1000 + math.floor(tonumber(clock[2]) / 1000)
redis.call('ZREMRANGEBYSCORE', KEYS[1], '-inf', now - window)
local count = redis.call('ZCARD', KEYS[1])
if count >= limit then
    local violations = redis.call('INCR', KEYS[2])
    if violations == 1 then
        redis.call('PEXPIRE', KEYS[2], window)
    end
    if violations >= banAfter then
        redis.call('SET', KEYS[3], '1', 'PX', banDuration)
        redis.call('DEL', KEYS[2])
        return {0, banDuration, 1, count}
    end
    local oldest = redis.call('ZRANGE', KEYS[1], 0, 0, 'WITHSCORES')
    return {0, math.max(1, tonumber(oldest[2]) + window - now), 0, count}
end
redis.call('ZADD', KEYS[1], now, ARGV[3])
redis.call('PEXPIRE', KEYS[1], window)
redis.call('DEL', KEYS[2])
return {1, 0, 0, count + 1}
