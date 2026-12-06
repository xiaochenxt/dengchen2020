package io.github.dengchen2020.core.config;

import io.github.dengchen2020.aot.DcHintsTrimmer;
import io.github.dengchen2020.core.ai.EmbeddingService;
import io.github.dengchen2020.core.utils.RestClientUtils;
import org.jspecify.annotations.NonNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.restclient.autoconfigure.RestClientBuilderConfigurer;
import org.springframework.boot.thread.Threading;
import org.springframework.context.ApplicationListener;
import org.springframework.context.annotation.*;
import org.springframework.core.NativeDetector;
import org.springframework.core.env.Environment;
import org.springframework.web.client.RestClient;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

/**
 * 基础自动配置
 *
 * @author xiaochen
 * @since 2024/5/31
 */
@ImportRuntimeHints(DcHintsTrimmer.class) // 通过@ImportRuntimeHints注册的Hint可以保证顺序在最后，才能修剪成功
@Lazy(false)
@PropertySource("classpath:application-core.properties")
@Configuration(proxyBeanMethods = false)
public final class BaseAutoConfiguration implements InitializingBean, ApplicationListener<ApplicationReadyEvent> {

    private static final Logger log = LoggerFactory.getLogger(BaseAutoConfiguration.class);

    private final Environment environment;

    BaseAutoConfiguration(Environment environment) {
        this.environment = environment;
    }

    @Override
    public void afterPropertiesSet() {
        if (!Charset.defaultCharset().equals(StandardCharsets.UTF_8)) log.warn("JAVA默认字符集：{}，非UTF-8可能导致字符乱码", Charset.defaultCharset());
        if (!Threading.VIRTUAL.isActive(environment)) throw new IllegalStateException("请配置spring.threads.virtual.enabled=true");
        var activeProfiles = environment.getActiveProfiles();
        if (environment.getProperty("dc.active-profiles.only-one", Boolean.class, true) && activeProfiles.length > 1)
            throw new IllegalStateException("存在多个激活的profile，为避免环境配置混乱导致运行时错误，请检查并优化配置，保持一个环境一个配置");
        if (environment.getProperty("spring.main.lazy-initialization", Boolean.class, false))
            throw new IllegalStateException("请关闭spring.main.lazy-initialization，该配置对应用启动速度几乎没有提升但却会带来大量不符合开发直觉的副作用和bug（也不利于AI开发），应针对耗时Bean单独使用background初始化");
    }

    @Override
    public void onApplicationEvent(@NonNull ApplicationReadyEvent event) {
        if (NativeDetector.inNativeImage()) System.gc();
    }

    @ConditionalOnClass(name = "org.apache.hc.client5.http.classic.HttpClient")
    @Configuration(proxyBeanMethods = false)
    static final class RestClientAutoConfiguration {

        @Bean
        @Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
        @ConditionalOnMissingBean
        RestClient.Builder restClientBuilder(RestClientBuilderConfigurer restClientBuilderConfigurer) {
            var builder = restClientBuilderConfigurer.configure(RestClient.builder());
            builder.requestFactory(RestClientUtils.createFactory(true));
            return builder;
        }

        @Bean
        @ConditionalOnMissingBean
        RestClient restClient(RestClient.Builder builder) {
            return builder.build();
        }

        @ConditionalOnProperty({"spring.ai.openai.embedding.base-url", "spring.ai.openai.embedding.model"})
        @Bean
        EmbeddingService embeddingService(Environment environment) {
            var baseUrl = environment.getProperty("spring.ai.openai.embedding.base-url");
            var model = environment.getProperty("spring.ai.openai.embedding.model");
            var apiKey = environment.getProperty("spring.ai.openai.embedding.api-key");
            return new EmbeddingService(baseUrl, model, apiKey);
        }

    }

}
