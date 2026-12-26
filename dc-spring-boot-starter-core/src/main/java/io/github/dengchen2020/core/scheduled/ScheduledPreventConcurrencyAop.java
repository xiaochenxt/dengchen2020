package io.github.dengchen2020.core.scheduled;

import io.github.dengchen2020.core.security.context.AuthenticationContext;
import io.github.dengchen2020.core.security.principal.Authentication;
import io.github.dengchen2020.core.utils.IPUtils;
import org.aopalliance.intercept.MethodInterceptor;
import org.aopalliance.intercept.MethodInvocation;
import org.springframework.context.SmartLifecycle;
import org.springframework.core.Ordered;
import org.springframework.core.env.Environment;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.data.redis.core.types.Expiration;
import org.springframework.util.StringUtils;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * 定时任务多台服务器避免并行执行
 *
 * @author xiaochen
 * @since 2022/4/1 11:18
 */
public class ScheduledPreventConcurrencyAop implements MethodInterceptor, SmartLifecycle {

    public static final int PHASE = 20000;

    public static final int ORDER = Ordered.HIGHEST_PRECEDENCE + 3000;

    private volatile boolean running = false;

    /**
     * 服务器实例唯一id
     */
    private final String uniqueId;
    private final ConcurrentHashMap.KeySetView<String, Boolean> keys = ConcurrentHashMap.newKeySet();

    public ScheduledPreventConcurrencyAop(StringRedisTemplate stringRedisTemplate, Environment environment) {
        this.stringRedisTemplate = stringRedisTemplate;
        this.uniqueId = UUID.randomUUID().toString().replace("-", "");
        this.port = environment.getProperty("server.port");
    }

    private final StringRedisTemplate stringRedisTemplate;

    private final String port;

    @Override
    public Object invoke(MethodInvocation invocation) throws Throwable {
        var dcScheduled = invocation.getMethod().getAnnotation(DcScheduled.class);
        if (dcScheduled == null) return handle(invocation, false, 20);
        return handle(invocation, dcScheduled.concurrency(), dcScheduled.seconds());
    }

    /**
     * 对定时任务做前置处理
     *
     * @param invocation
     * @param concurrency 允许多台服务器同时执行（默认false）
     * @param seconds 指定时间内不允许其他服务器执行
     * @return
     * @throws Throwable
     */
    private Object handle(MethodInvocation invocation, boolean concurrency, long seconds) throws Throwable {
        if (!running) return null;
        var method = invocation.getMethod();
        if (concurrency) {
            return proceedWithAuthentication(invocation);
        }
        String key = "{dc:task}:" + method.getDeclaringClass().getSimpleName() + ":" + method.getName();
        keys.add(key);
        var str = stringRedisTemplate.opsForValue().get(key);
        if (str != null) {
            if (uniqueId.equals(str)) {
                return proceedWithAuthentication(invocation);
            }
            return null;
        }
        //获得指定时间内的执行权
        if (Boolean.TRUE.equals(stringRedisTemplate.opsForValue().setIfAbsent(key, uniqueId, Expiration.from(seconds, TimeUnit.SECONDS)))) {
            return proceedWithAuthentication(invocation);
        }
        return null;
    }

    private String getTaskName(Method method) {
        var localIpInfo = StringUtils.hasText(port) ? IPUtils.getLocalAddr() + ":" + port : IPUtils.getLocalAddr();
        var name = localIpInfo + ":" + "task:" + method.getDeclaringClass().getSimpleName() + ":" + method.getName();
        return name.substring(0, Math.min(name.length(), 64));
    }

    /**
     * 以匿名认证信息绑定后执行任务方法
     *
     * @param invocation 方法调用
     * @return 任务方法的返回值
     * @throws Throwable 任务方法抛出的异常
     */
    private Object proceedWithAuthentication(MethodInvocation invocation) throws Throwable {
        var method = invocation.getMethod();
        return AuthenticationContext.callWith(Authentication.createAnonymous(getTaskName(method)), invocation::proceed);
    }

    @Override
    public void start() {
        running = true;
    }

    private static final RedisScript<Void> stopScript = new DefaultRedisScript<>("""
            local uniqueId = ARGV[1]
            local values = redis.call('MGET', unpack(KEYS))
            local keysToDel = {}
            for i, val in ipairs(values) do
                if val == uniqueId then
                    table.insert(keysToDel, KEYS[i])
                end
            end
            if #keysToDel > 0 then
                redis.call('UNLINK', unpack(keysToDel))
            end
            """);

    @Override
    public void stop() {
        running = false;
        if(!keys.isEmpty()) stringRedisTemplate.execute(stopScript, new ArrayList<>(keys), uniqueId);
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    @Override
    public int getPhase() {
        return PHASE;
    }

    @Override
    public boolean isPauseable() {
        return false;
    }
}
