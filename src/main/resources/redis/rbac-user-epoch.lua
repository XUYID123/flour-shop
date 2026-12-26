-- KEYS[1]：用户 epoch Key；ARGV[1]：调用方新生成的 UUID（Key 不存在时初始化）。
-- 返回当前非空代号，供回填脚本做并发失效检测。
local epoch = redis.call('GET', KEYS[1])
if not epoch then
    epoch = ARGV[1]
    redis.call('SET', KEYS[1], epoch)
end
return epoch
