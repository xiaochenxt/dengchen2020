package io.github.dengchen2020.aot.exclude.config;

import io.github.dengchen2020.aot.exclude.AotBeanSupport;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.aot.BeanFactoryInitializationAotContribution;
import org.springframework.beans.factory.aot.BeanFactoryInitializationAotProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.beans.factory.support.AbstractBeanDefinition;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.core.Ordered;
import org.springframework.core.env.Environment;

import java.util.ArrayList;
import java.util.List;

/**
 * 飞书 / 钉钉 / 微信三个消息客户端都没有被注入时，移除 {@code MessageAutoConfiguration}
 * （配置类自身与其 {@code @Bean} 产物）。
 * <p>这三个客户端可以自行 {@code new} 出来使用，所以判定只看注入点（{@code @Autowired} / {@code @Inject} /
 * {@code @Resource} 的字段、方法参数与构造器参数），不看类型引用。</p>
 * <p>{@code @EnableConfigurationProperties} 注册的 {@code DcMessageBuilder} 不归属该配置类：
 * 邮件自动配置仍在（或它仍被任何 bean 注入）时保留，供 {@code EmailClientAutoConfiguration} 注入；
 * 邮件自动配置已排除且无注入时，它没有消费者，一并移除。</p>
 *
 * @author xiaochen
 * @since 2026/12/11
 */
@NullMarked
final class UnusedMessageAutoConfigurationExcludeAotProcessor implements BeanFactoryInitializationAotProcessor, Ordered {

    private static final Logger log = LoggerFactory.getLogger(UnusedMessageAutoConfigurationExcludeAotProcessor.class);

    /** 三个消息客户端都未被注入时是否移除消息自动配置。 */
    static final String ENABLED = "dc.aot.auto-exclude.message";

    private static final String CONFIGURATION = "io.github.dengchen2020.message.config.MessageAutoConfiguration";

    private static final String EMAIL_AUTO_CONFIGURATION =
            "io.github.dengchen2020.message.config.EmailClientAutoConfiguration";

    private static final String DC_MESSAGE_BUILDER = "io.github.dengchen2020.message.properties.DcMessageBuilder";

    private static final List<String> CLIENT_TYPES = List.of(
            "io.github.dengchen2020.message.feishu.FeiShuClientImpl",
            "io.github.dengchen2020.message.dingtalk.DingTalkClientImpl",
            "io.github.dengchen2020.message.wechat.WeChatClientImpl");

    @Override
    public @Nullable BeanFactoryInitializationAotContribution processAheadOfTime(ConfigurableListableBeanFactory beanFactory) {
        if (!(beanFactory instanceof BeanDefinitionRegistry registry)) return null;
        if (!beanFactory.getBean(Environment.class).getProperty(ENABLED, Boolean.class, true)) return null;
        // 任一客户端被注入（字段/方法/构造器参数/@Bean 参数）即保留
        if (AotBeanSupport.isTypeReferencedInInjectionPoints(beanFactory, CLIENT_TYPES)) return null;
        var removed = new ArrayList<String>();
        // 先移除配置类与 @Bean，避免它们的构造器/工厂方法参数被当成 DcMessageBuilder 的注入点
        for (var beanName : beanFactory.getBeanDefinitionNames()) {
            if (AotBeanSupport.belongsToConfiguration(beanFactory, beanName, CONFIGURATION)) {
                removed.add(beanName);
                registry.removeBeanDefinition(beanName);
            }
        }
        // 邮件自动配置也已排除时，DcMessageBuilder 没有消费者，可一并移除
        if (!registry.containsBeanDefinition(EMAIL_AUTO_CONFIGURATION)
                && !AotBeanSupport.isTypeReferencedInInjectionPoints(beanFactory, List.of(DC_MESSAGE_BUILDER))) {
            for (var beanName : beanFactory.getBeanDefinitionNames()) {
                if (beanFactory.getBeanDefinition(beanName) instanceof AbstractBeanDefinition abstractDefinition
                        && DC_MESSAGE_BUILDER.equals(abstractDefinition.getBeanClassName())) {
                    removed.add(beanName);
                    registry.removeBeanDefinition(beanName);
                }
            }
        }
        for (var beanName : removed) {
            AotBeanSupport.removeDependsOn(beanFactory, beanName);
        }
        if (!removed.isEmpty()) {
            log.info("[dc-aot] 三个消息客户端均未被注入，已移除消息自动配置：{}", removed);
        }
        return null;
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }

}
