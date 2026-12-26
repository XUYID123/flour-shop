-- 秒杀库存幂等回补脚本：SET NX EX 保证同一订单重复回补不虚增库存。
-- KEYS[1]：stock Hash；KEYS[2]：users Hash；KEYS[3]：released 幂等标记
-- ARGV[1]：skuId；ARGV[2]：quantity；ARGV[3]：userId；ARGV[4]：ttl 秒数
-- 返回：1=回补成功，0=已回补或参数非法。
local qty = tonumber(ARGV[2])
local ttl = tonumber(ARGV[4])
if not qty or qty <= 0 or not ttl or ttl <= 0 then
    return 0
end
local acquired = redis.call('SET', KEYS[3], '1', 'NX', 'EX', ttl)
if not acquired then
    return 0
end
if redis.call('HEXISTS', KEYS[1], ARGV[1]) == 1 then
    redis.call('HINCRBY', KEYS[1], ARGV[1], qty)
end
local bought = tonumber(redis.call('HGET', KEYS[2], ARGV[3]) or '0')
if bought > 0 then
    local remaining = bought - qty
    if remaining <= 0 then
        redis.call('HDEL', KEYS[2], ARGV[3])
    else
        redis.call('HSET', KEYS[2], ARGV[3], tostring(remaining))
    end
end
return 1
