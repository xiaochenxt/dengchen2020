package io.github.dengchen2020.security.authentication.token;

import io.github.dengchen2020.core.security.principal.Authentication;
import org.jspecify.annotations.Nullable;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.data.redis.core.types.Expiration;
import org.springframework.util.StringUtils;

import java.util.concurrent.TimeUnit;

/**
 * 基于Redis实现有状态Token认证（支持每用户最大在线数量控制）
 * <p>对比无状态</p>
 * <p>优势：对Token的控制力强，可以踢人下线，实时封禁等更多功能</p>
 * <p>劣势：依赖Redis，增加了运维成本</p>
 * @author xiaochen
 * @since 2024/4/24
 */
public class RedisTokenService extends AbstractStateTokenService {

    /**
     * 创建token：追加token到列表尾部、写入认证信息并设置过期时间，当token数量超过 maxOnlineNum 时移除最早的token
     */
    private static final RedisScript<Void> CREATE_TOKEN_SCRIPT = new DefaultRedisScript<>("""
            local tk = KEYS[1]
            local ttl = ARGV[2]
            redis.call('RPUSH', tk, ARGV[1])
            redis.call('EXPIRE', tk, ttl)
            redis.call('SET', KEYS[2], ARGV[3], 'EX', ttl)
            redis.call('LTRIM', tk, ARGV[4], -1)
            """);

    private final String tokenKeyPrefix;
    private final int maxOnlineNum;

    public RedisTokenService(long expireSeconds, int maxOnlineNum, String device, boolean autorenewal, long autorenewalSeconds, String tokenName) {
        super(expireSeconds, autorenewal, autorenewalSeconds, tokenName);
        this.maxOnlineNum = Math.max(maxOnlineNum, 1);
        this.tokenKeyPrefix = StringUtils.hasText(device)
                ? TOKEN_COMMON_PREFIX + device + ":"
                : TOKEN_COMMON_PREFIX;
    }

    @Override
    protected String tokenKeyPrefix() {
        return tokenKeyPrefix;
    }

    @Override
    public TokenInfo createToken(Authentication authentication) {
        return createToken(authentication, maxOnlineNum, expireSeconds);
    }

    public TokenInfo createToken(Authentication authentication, int maxOnlineNum) {
        return createToken(authentication, maxOnlineNum, expireSeconds);
    }

    public TokenInfo createToken(Authentication authentication, int maxOnlineNum, long expireSeconds) {
        var token = generateTokenStr(authentication);
        var payload = authenticationConvert.serialize(authentication);
        long expiresIn = System.currentTimeMillis() + expireSeconds * 1000;
        var userId = authentication.userId();
        stringRedisTemplate.execute(CREATE_TOKEN_SCRIPT, keys(userId), token,
                String.valueOf(expireSeconds), payload, String.valueOf(-maxOnlineNum));
        return generateTokenInfo(token, expiresIn);
    }

    @Override
    public @Nullable Authentication readToken(String token) {
        var userId = getUserId(token);
        var tk = tokenKey(userId);
        var ik = infoKey(userId);
        if (stringRedisTemplate.opsForList().indexOf(tk, token) == null) return null;
        if (autorenewal) {
            long ttl = stringRedisTemplate.getExpire(tk, TimeUnit.SECONDS);
            if (ttl > 0 && ttl < autorenewalSeconds) {
                var expireExp = Expiration.from(expireSeconds, TimeUnit.SECONDS);
                stringRedisTemplate.expire(tk, expireExp);
                stringRedisTemplate.expire(ik, expireExp);
            }
        }
        var info = stringRedisTemplate.opsForValue().get(ik);
        return StringUtils.hasText(info) ? authenticationConvert.deserialize(info) : null;
    }

    /**
     * 使该token失效
     * @param token
     */
    public void removeToken(String token) {
        stringRedisTemplate.opsForList().remove(tokenKey(getUserId(token)), 1, token);
    }

    /**
     * 获取token对应的用户在线的设备数量
     * @param token
     * @return
     */
    public long onlineNum(String token) {
        var num = stringRedisTemplate.opsForList().size(tokenKey(getUserId(token)));
        return num == null ? 0 : num;
    }

}
