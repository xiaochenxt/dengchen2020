package io.github.dengchen2020.security.config;

import io.github.dengchen2020.core.security.principal.PermissionsInfo;
import io.github.dengchen2020.security.authentication.token.AuthenticationConvert;
import io.github.dengchen2020.security.permission.PermissionVerifyInterceptor;
import io.github.dengchen2020.security.permission.PermissionVerifier;
import io.github.dengchen2020.security.permission.SimplePermissionVerifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * 权限校验自动配置
 * @author xiaochen
 * @since 2024/7/22
 */
@ConditionalOnProperty(value = "dc.security.permission.enabled", havingValue = "true")
@Configuration(proxyBeanMethods = false)
public final class PermissionVerifierAutoConfiguration {

    @ConditionalOnMissingBean
    @Bean
    SimplePermissionVerifier permissionVerifier(AuthenticationConvert authenticationConvert) {
        if (!PermissionsInfo.class.isAssignableFrom(authenticationConvert.type())) {
            throw new IllegalArgumentException(authenticationConvert.type() +" 未实现 " + PermissionsInfo.class.getName());
        }
        return new SimplePermissionVerifier();
    }

    @Configuration(proxyBeanMethods = false)
    static final class InterceptorConfiguration implements WebMvcConfigurer {

        private final PermissionVerifier permissionVerifier;

        InterceptorConfiguration(PermissionVerifier permissionVerifier) {
            this.permissionVerifier = permissionVerifier;
        }

        @Override
        public void addInterceptors(InterceptorRegistry registry) {
            registry.addInterceptor(new PermissionVerifyInterceptor(permissionVerifier))
                    .order(Ordered.HIGHEST_PRECEDENCE + 10);
        }

    }

}
