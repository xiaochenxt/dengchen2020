package io.github.dengchen2020.aot.exclude.autoconfiguration;

import io.github.dengchen2020.aot.exclude.AutoConfigurationExcludeContext;
import io.github.dengchen2020.aot.exclude.AutoConfigurationExcludeStrategy;
import io.github.dengchen2020.aot.exclude.AutoConfigurationExclusion;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * 按类型引用裁剪邮件相关自动配置：
 * <ul>
 *     <li>未引用 {@code EmailClient} / {@code EmailClientImpl} → 移除 {@code EmailClientAutoConfiguration}</li>
 *     <li>同时未引用 {@code JavaMailSender} → 一并移除 {@code MailSenderAutoConfiguration}</li>
 *     <li>引用了 {@code EmailClient} / {@code EmailClientImpl} → 两者全部保留</li>
 * </ul>
 * <p>{@code JavaMailSender} 可以单独使用：只引用它时保留 {@code MailSenderAutoConfiguration}，
 * 仅移除邮件客户端自动配置。判定基于用户包字节码中的类型引用，不依赖运行期实例。</p>
 *
 * @author xiaochen
 * @since 2026/12/11
 */
public final class UnusedEmailAutoConfigurationExcludeStrategy implements AutoConfigurationExcludeStrategy {

    private static final List<String> EMAIL_CLIENT_TYPES = List.of(
            "io.github.dengchen2020.message.email.EmailClientImpl",
            "io.github.dengchen2020.message.email.EmailClient");

    private static final String EMAIL_AUTO_CONFIGURATION =
            "io.github.dengchen2020.message.config.EmailClientAutoConfiguration";

    private static final String MAIL_SENDER_AUTO_CONFIGURATION =
            "org.springframework.boot.mail.autoconfigure.MailSenderAutoConfiguration";

    private static final String EMAIL_CLIENT_IMPL = "io.github.dengchen2020.message.email.EmailClientImpl";

    private static final String JAVA_MAIL_SENDER = "org.springframework.mail.javamail.JavaMailSender";

    @Override
    public Collection<AutoConfigurationExclusion> getExclusions(AutoConfigurationExcludeContext context) {
        var emailClientUsed = context.isAnyTypeReferenced(EMAIL_CLIENT_TYPES);
        var exclusions = new ArrayList<AutoConfigurationExclusion>();
        // 没有使用 EmailClient / EmailClientImpl 时移除邮件客户端自动配置
        if (!emailClientUsed && context.isPresent(EMAIL_AUTO_CONFIGURATION)) {
            exclusions.add(new AutoConfigurationExclusion(EMAIL_AUTO_CONFIGURATION, List.of(EMAIL_CLIENT_IMPL)));
        }
        // JavaMailSender 可以单独使用：没有引用它且没有使用 EmailClient 时才移除
        // （使用了 EmailClient 时它依赖 JavaMailSender，必须保留）
        if (!emailClientUsed && !context.isAnyTypeReferenced(List.of(JAVA_MAIL_SENDER))
                && context.isPresent(MAIL_SENDER_AUTO_CONFIGURATION)) {
            exclusions.add(new AutoConfigurationExclusion(MAIL_SENDER_AUTO_CONFIGURATION, List.of(JAVA_MAIL_SENDER)));
        }
        return exclusions;
    }

}
