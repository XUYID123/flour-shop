-- KEYS[1]：epoch Key；KEYS[2]：用户权限 JSON Key。
-- ARGV[1]：查询前读取的 epoch；ARGV[2]：新 JSON；ARGV[3]：TTL 毫秒。
-- 仅在查询期间未发生权限失效（epoch 未变化）时回填，防止旧查询覆盖最新权限。
if redis.call('GET', KEYS[1]) ~= ARGV[1] then
    return 0
end
redis.call('PSETEX', KEYS[2], ARGV[3], ARGV[2])
return 1
