package io.github.dengchen2020.core.config;

import io.github.dengchen2020.core.ai.*;
import io.github.dengchen2020.core.utils.RestClientUtils;
import org.jspecify.annotations.NonNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.restclient.RestClientCustomizer;
import org.springframework.boot.thread.Threading;
import org.springframework.context.ApplicationListener;
import org.springframework.context.annotation.*;
import org.springframework.core.NativeDetector;
import org.springframework.core.Ordered;
import org.springframework.core.env.Environment;
import org.springframework.http.converter.StringHttpMessageConverter;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

/**
 * 基础自动配置
 *
 * @author xiaochen
 * @since 2024/5/31
 */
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
        static RestClientCustomizer dcRestClientMessageConvertersCustomizer(ObjectProvider<JsonMapper> jsonMapper) {
            return new MessageConvertersRestClientCustomizer(jsonMapper);
        }

        @Bean
        @Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
        @ConditionalOnMissingBean
        static RestClient.Builder restClientBuilder(ObjectProvider<RestClientCustomizer> customizers) {
            var builder = RestClient.builder();
            customizers.orderedStream().forEach(customizer -> customizer.customize(builder));
            builder.requestFactory(RestClientUtils.createFactory(true));
            return builder;
        }

        static final class MessageConvertersRestClientCustomizer implements RestClientCustomizer, Ordered {

            private final ObjectProvider<JsonMapper> jsonMapper;

            MessageConvertersRestClientCustomizer(ObjectProvider<JsonMapper> jsonMapper) {
                this.jsonMapper = jsonMapper;
            }

            @Override
            public void customize(RestClient.Builder builder) {
                builder.configureMessageConverters(converters -> {
                    converters.registerDefaults();
                    converters.withStringConverter(new StringHttpMessageConverter(StandardCharsets.UTF_8));
                    jsonMapper.ifAvailable(mapper ->
                            converters.withJsonConverter(new JacksonJsonHttpMessageConverter(mapper)));
                });
            }

            @Override
            public int getOrder() {
                return Ordered.HIGHEST_PRECEDENCE;
            }
        }

        @Bean
        @ConditionalOnMissingBean
        static RestClient restClient(RestClient.Builder builder) {
            return builder.build();
        }

        @ConditionalOnBooleanProperty("dc.ai.enabled")
        @Configuration(proxyBeanMethods = false)
        static class AIAutoConfiguration {
            @ConditionalOnProperty({"spring.ai.openai.embedding.base-url", "spring.ai.openai.embedding.model"})
            @Bean
            static EmbeddingService embeddingService(Environment environment) {
                var baseUrl = environment.getProperty("spring.ai.openai.embedding.base-url");
                var model = environment.getProperty("spring.ai.openai.embedding.model");
                var apiKey = environment.getProperty("spring.ai.openai.embedding.api-key");
                return new EmbeddingService(baseUrl, model, apiKey);
            }

            @ConditionalOnProperty({"spring.ai.openai.decision.base-url", "spring.ai.openai.decision.model"})
            @Bean
            static DecisionService decisionService(Environment environment) {
                var baseUrl = environment.getProperty("spring.ai.openai.decision.base-url");
                var model = environment.getProperty("spring.ai.openai.decision.model");
                var apiKey = environment.getProperty("spring.ai.openai.decision.api-key");
                return new DecisionService(baseUrl, model, apiKey);
            }

            @ConditionalOnProperty({"spring.ai.systemone.base-url", "spring.ai.systemone.model"})
            @Bean
            static SystemOneService systemOneService(Environment environment) {
                var baseUrl = environment.getProperty("spring.ai.systemone.base-url");
                var model = environment.getProperty("spring.ai.systemone.model");
                var apiKey = environment.getProperty("spring.ai.systemone.api-key");
                return new SystemOneService(baseUrl, model, apiKey);
            }

            @ConditionalOnProperty({"spring.ai.openai.chat.base-url", "spring.ai.openai.chat.model"})
            @Bean
            static ChatService chatService(Environment environment) {
                var baseUrl = environment.getProperty("spring.ai.openai.chat.base-url");
                var model = environment.getProperty("spring.ai.openai.chat.model");
                var apiKey = environment.getProperty("spring.ai.openai.chat.api-key");
                return new ChatService(baseUrl, model, apiKey);
            }

            @ConditionalOnProperty({"spring.ai.openai.image.base-url", "spring.ai.openai.image.model"})
            @Bean
            static ImageService imageService(Environment environment) {
                var baseUrl = environment.getProperty("spring.ai.openai.image.base-url");
                var model = environment.getProperty("spring.ai.openai.image.model");
                var apiKey = environment.getProperty("spring.ai.openai.image.api-key");
                return new ImageService(baseUrl, model, apiKey);
            }
        }

    }

}
