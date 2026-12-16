package io.github.dengchen2020.cache.caffeine;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.beans.factory.BeanFactoryAware;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.context.ApplicationListener;
import org.springframework.context.event.ContextRefreshedEvent;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

import static io.github.dengchen2020.cache.caffeine.CacheSyncParam.TYPE_CLEAR;
import static io.github.dengchen2020.cache.caffeine.CacheSyncParam.TYPE_EVICT;

/**
 * 缓存同步消息订阅
 *
 * @author xiaochen
 * @since 2022/12/15
 */
@NullMarked
final class CacheSyncMessageListener implements MessageListener, InitializingBean, ApplicationListener<ContextRefreshedEvent>, BeanFactoryAware {

    private static final Logger log = LoggerFactory.getLogger(CacheSyncMessageListener.class);

    public static final String CACHE_SYNC = "dc:cache:sync";

    private final CacheManager cacheManager;

    CacheSyncMessageListener(CacheManager cacheManager) {
        this.cacheManager = cacheManager;
    }

    private @SuppressWarnings("NullAway.Init") RedisMessageListenerContainer redisMessageListenerContainer;

    @Override
    public void setBeanFactory(BeanFactory beanFactory) throws BeansException {
        redisMessageListenerContainer = beanFactory.getBean(RedisMessageListenerContainer.class);
    }

    @Override
    public void afterPropertiesSet() {
        if (redisMessageListenerContainer == null) throw new IllegalStateException("redisMessageListenerContainer is null");
    }

    @Override
    public void onApplicationEvent(ContextRefreshedEvent event) {
        Thread.ofVirtual().name("cache-sync-listener").start(() ->
                redisMessageListenerContainer.addMessageListener(this, new ChannelTopic(CACHE_SYNC)));
    }

    @Override
    public void onMessage(Message message, byte @Nullable [] pattern) {
        var cacheSync = CacheSyncParamSerializer.INSTANCE.deserialize(message.getBody());
        if (cacheSync != null) handleMessage(cacheSync);
    }

    void handleMessage(CacheSyncParam cacheSync) {
        if(cacheSync.cacheName() == null) {
            for (String cacheName : cacheManager.getCacheNames()) {
                Cache cache = cacheManager.getCache(cacheName);
                if (cache != null) cache.invalidate();
            }
            if (log.isDebugEnabled()) log.debug("所有缓存被清除");
        }else {
            for (String cacheName : cacheSync.cacheName()) {
                Cache cache = cacheManager.getCache(cacheName);
                if (cache == null) continue;
                switch (cacheSync.type()) {
                    case TYPE_EVICT -> {
                        if (cache.evictIfPresent(cacheSync.key())) {
                            if (log.isDebugEnabled()) log.debug("缓存名：{}，key：{}被同步清除", cacheSync.cacheName(), cacheSync.key());
                        }
                    }
                    case TYPE_CLEAR -> {
                        if (cache.invalidate()) {
                            if (log.isDebugEnabled()) log.debug("缓存名：{}，所有缓存被清除", cacheName);
                        }
                    }
                }
            }
        }
    }

}
