package io.github.dengchen2020.core.web.mvc;

import org.jspecify.annotations.NullMarked;
import org.springframework.boot.autoconfigure.condition.ConditionMessage;
import org.springframework.boot.autoconfigure.condition.ConditionOutcome;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.autoconfigure.condition.SpringBootCondition;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.ConfigurationCondition;
import org.springframework.context.annotation.Lazy;
import org.springframework.core.env.Environment;
import org.springframework.core.type.AnnotatedTypeMetadata;

/**
 * 静态资源Servlet自动配置
 *
 * @author xiaochen
 * @since 2025/6/23
 */
@Lazy(false)
@ConditionalOnBooleanProperty(value = "dc.static.servlet.enabled", matchIfMissing = true)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@Conditional(StaticServletAutoConfiguration.OnStaticServletPathCondition.class)
@Configuration(proxyBeanMethods = false)
public final class StaticServletAutoConfiguration {

    @Bean
    static StaticResourceServlet staticResourceServlet(Environment environment) {
        return new StaticResourceServlet(environment);
    }

    /**
     * 仅当 DispatcherServlet 映射到非根路径且未配置上下文路径时，才需要额外的静态资源Servlet
     * <p>只依赖 Environment，声明为 PARSE_CONFIGURATION 阶段，解析配置类时评估一次即可</p>
     */
    @NullMarked
    static final class OnStaticServletPathCondition extends SpringBootCondition implements ConfigurationCondition {

        @Override
        public ConfigurationPhase getConfigurationPhase() {
            return ConfigurationPhase.PARSE_CONFIGURATION;
        }

        @Override
        public ConditionOutcome getMatchOutcome(ConditionContext context, AnnotatedTypeMetadata metadata) {
            var environment = context.getEnvironment();
            var mvcServletPath = environment.getProperty("spring.mvc.servlet.path", "/");
            var serverServletContextPath = environment.getProperty("server.servlet.context-path", "");
            var message = ConditionMessage.forCondition("Static Servlet");
            if (mvcServletPath.isBlank() || "/".equals(mvcServletPath)) {
                return ConditionOutcome.noMatch(message.because("spring.mvc.servlet.path 为根路径，无需额外的静态资源Servlet"));
            }
            if (!serverServletContextPath.isEmpty() && !"/".equals(serverServletContextPath)) {
                return ConditionOutcome.noMatch(message.because("已配置 server.servlet.context-path，无需额外的静态资源Servlet"));
            }
            return ConditionOutcome.match(message.because("spring.mvc.servlet.path=" + mvcServletPath));
        }

    }

}
