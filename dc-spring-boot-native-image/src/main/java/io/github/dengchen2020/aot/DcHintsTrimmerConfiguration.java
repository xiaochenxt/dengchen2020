package io.github.dengchen2020.aot;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.ImportRuntimeHints;
import org.springframework.context.aot.AbstractAotProcessor;

/**
 * 注册 {@link DcHintsTrimmer}：{@code @ImportRuntimeHints} 的 registrar 排在 {@code aot.factories}
 * 的 registrar 之后，此时其它的 registrar 已注册完条目，才能移除。
 *
 * @author xiaochen
 * @since 2026/12/11
 */
@ConditionalOnBooleanProperty(value = AbstractAotProcessor.AOT_PROCESSING)
@ImportRuntimeHints(DcHintsTrimmer.class)
@Configuration(proxyBeanMethods = false)
final class DcHintsTrimmerConfiguration {
}
