-- KEYS[1]：用户 epoch Key；KEYS[2]：用户权限 JSON Key；ARGV[1]：新 epoch UUID。
-- 原子切换代号并删除旧缓存，阻止并发在途旧查询回填脏数据。
redis.call('SET', KEYS[1], ARGV[1])
return redis.call('DEL', KEYS[2])
