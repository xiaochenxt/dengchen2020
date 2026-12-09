package io.github.dengchen2020.security.aot;

import io.github.dengchen2020.aot.utils.AotUtils;
import io.github.dengchen2020.security.authentication.token.AuthenticationConvert;
import io.github.dengchen2020.security.properties.SecurityProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.aot.BeanFactoryInitializationAotContribution;
import org.springframework.beans.factory.aot.BeanFactoryInitializationAotProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.bind.PropertySourcesPlaceholdersResolver;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.core.env.Environment;

/**
 * 构建期为 {@link AuthenticationConvert#type()} 返回的认证信息类型注册反射提示。
 * <p>该类型只以类名出现在配置里，运行期既需要按名加载，又要交给 Jackson 序列化与反序列化，
 * 不注册提示时原生镜像中两者都不可用。</p>
 * <p>类型以容器里的 {@link AuthenticationConvert} bean 为准：默认实现是
 * {@code securityProperties::getAuthenticationType}，而 AOT 阶段配置属性尚未绑定，
 * 所以 {@code type()} 取不到值时先按运行期同一套规则绑定 {@link SecurityProperties} 再取。</p>
 *
 * @author xiaochen
 * @since 2026/12/8
 */
public final class AuthenticationTypeAotProcessor implements BeanFactoryInitializationAotProcessor {

    private static final Logger log = LoggerFactory.getLogger(AuthenticationTypeAotProcessor.class);

    @Override
    public BeanFactoryInitializationAotContribution processAheadOfTime(ConfigurableListableBeanFactory beanFactory) {
        var convert = beanFactory.getBeanProvider(AuthenticationConvert.class).getIfAvailable();
        if (convert == null) return null;
        var type = convert.type();
        if (type == null) {
            bindSecurityProperties(beanFactory);
            type = convert.type();
            if (type == null) {
                throw new IllegalStateException(AuthenticationConvert.class.getSimpleName() + ".type() 返回空，无法注册反射提示");
            }
        }
        var authenticationType = type;
        return (context, _) -> {
            AotUtils.REGISTRAR.registerReflectionHints(context.getRuntimeHints().reflection(), authenticationType);
            log.info("[dc-security] AuthenticationConvert.type()={} 反射提示已注册", authenticationType.getName());
        };
    }

    /**
     * 按运行期 {@code @ConfigurationProperties} 的绑定方式填充容器里的 {@link SecurityProperties} 实例
     */
    private static void bindSecurityProperties(ConfigurableListableBeanFactory beanFactory) {
        var environment = beanFactory.getBean(Environment.class);
        var binder = new Binder(ConfigurationPropertySources.get(environment),
                new PropertySourcesPlaceholdersResolver(environment), ApplicationConversionService.getSharedInstance());
        binder.bind("dc.security", Bindable.ofInstance(beanFactory.getBean(SecurityProperties.class)));
    }

}
