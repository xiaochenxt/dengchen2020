package io.github.dengchen2020.core.jackson;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.dataformat.xml.XmlMapper;
import io.github.dengchen2020.core.utils.JsonHelper;
import io.github.dengchen2020.core.utils.XmlHelper;
import io.github.dengchen2020.jackson.DcModule;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Scope;
import org.springframework.data.redis.serializer.GenericJackson2JsonRedisSerializer;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;

/**
 * Jackson自动配置，jackson已是java的json处理事实标准，必须依赖
 *
 * @author xiaochen
 * @since 2024/7/17
 */
@Configuration(proxyBeanMethods = false)
public final class JacksonAutoConfiguration {

    @ConditionalOnClass(GenericJackson2JsonRedisSerializer.class)
    @Configuration(proxyBeanMethods = false)
    static final class GenericJackson2JsonRedisSerializerConfiguration {
        @Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
        @ConditionalOnMissingBean
        @Bean
        GenericJackson2JsonRedisSerializer.GenericJackson2JsonRedisSerializerBuilder genericJackson2JsonRedisSerializerBuilder(Jackson2ObjectMapperBuilder jackson2ObjectMapperBuilder){
            return GenericJackson2JsonRedisSerializer.builder()
                    .objectMapper(jackson2ObjectMapperBuilder.createXmlMapper(false)
                            .failOnUnknownProperties(false)
                            .serializationInclusion(JsonInclude.Value
                                    .construct(JsonInclude.Include.NON_NULL, JsonInclude.Include.ALWAYS))
                            .build()
                    );
        }
    }

    @Configuration(proxyBeanMethods = false)
    static final class JsonHelperAutoConfiguration {
        @ConditionalOnMissingBean
        @Bean
        public JsonHelper jsonHelper(Jackson2ObjectMapperBuilder jackson2ObjectMapperBuilder) {
            var mapper = new JsonMapper();
            jackson2ObjectMapperBuilder.configure(mapper);
            return new JsonHelper(mapper);
        }
    }

    @ConditionalOnClass(XmlMapper.class)
    @Configuration(proxyBeanMethods = false)
    static final class XmlHelperAutoConfiguration {
        @ConditionalOnMissingBean
        @Bean
        public XmlHelper xmlHelper(Jackson2ObjectMapperBuilder jackson2ObjectMapperBuilder) {
            var mapper = new XmlMapper();
            jackson2ObjectMapperBuilder.configure(mapper);
            return new XmlHelper(mapper);
        }
    }

    @ConditionalOnClass(DcModule.class)
    @Configuration(proxyBeanMethods = false)
    static final class DcModuleAutoConfiguration {
        @ConditionalOnMissingBean(name = "dcModuleJsonMapperBuilderCustomizer")
        @Bean
        Jackson2ObjectMapperBuilderCustomizer dcModuleJsonMapperBuilderCustomizer() {
            return builder -> builder.modulesToInstall(modules -> modules.addLast(new DcModule()));
        }
    }

}
