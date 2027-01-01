package io.github.dengchen2020.core.jackson;

import io.github.dengchen2020.core.utils.JsonHelper;
import io.github.dengchen2020.core.utils.XmlHelper;
import io.github.dengchen2020.jackson.DcModule;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.dataformat.xml.XmlMapper;

/**
 * Jackson自动配置，jackson已是java的json处理事实标准，必须依赖
 *
 * @author xiaochen
 * @since 2024/7/17
 */
@Configuration(proxyBeanMethods = false)
public final class JacksonAutoConfiguration {

    @Configuration(proxyBeanMethods = false)
    static final class JsonHelperAutoConfiguration {
        @ConditionalOnMissingBean
        @Bean
        static JsonHelper jsonHelper(JsonMapper jsonMapper) {
            return new JsonHelper(jsonMapper);
        }
    }

    @ConditionalOnClass(XmlMapper.class)
    @Configuration(proxyBeanMethods = false)
    static final class XmlHelperAutoConfiguration {
        @ConditionalOnMissingBean
        @Bean
        static XmlHelper xmlHelper(XmlMapper xmlMapper) {
            return new XmlHelper(xmlMapper);
        }
    }

    @ConditionalOnClass({DcModule.class, JsonMapperBuilderCustomizer.class})
    @Configuration(proxyBeanMethods = false)
    static final class DcModuleAutoConfiguration {
        @ConditionalOnMissingBean(name = "dcModuleJsonMapperBuilderCustomizer")
        @Bean
        static JsonMapperBuilderCustomizer dcModuleJsonMapperBuilderCustomizer() {
            return builder -> builder.addModule(new DcModule());
        }
    }

}
