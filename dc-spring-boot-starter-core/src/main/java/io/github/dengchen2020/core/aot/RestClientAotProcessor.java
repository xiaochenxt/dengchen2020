package io.github.dengchen2020.core.aot;

import io.github.dengchen2020.core.aot.BindingCallScanner.Role;
import io.github.dengchen2020.core.aot.BindingCallScanner.Rule;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.aot.BeanFactoryInitializationAotContribution;
import org.springframework.beans.factory.aot.BeanFactoryInitializationAotProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.util.ClassUtils;

import java.util.List;
import java.util.Map;

/**
 * 在 process-aot 中扫描 {@code RestClient} 的 {@code body(...)} 调用点，为 JSON 请求与响应涉及的类型注册绑定反射提示。
 * <p>请求体取其静态声明类型，响应体取 {@code Class} 字面量或泛型引用；无法静态确定时构建期直接报错，
 * JDK 与树模型类型由 Jackson 内建处理，直接排除。</p>
 */
@NullMarked
final class RestClientAotProcessor implements BeanFactoryInitializationAotProcessor {

    static final String LABEL = "RestClient";

    private static final String REQUEST_BODY_SPEC = "org/springframework/web/client/RestClient$RequestBodySpec";
    private static final String REQUEST_BODY_URI_SPEC = "org/springframework/web/client/RestClient$RequestBodyUriSpec";
    private static final String RESPONSE_SPEC = "org/springframework/web/client/RestClient$ResponseSpec";
    private static final String CONVERTIBLE_RESPONSE =
            "org/springframework/web/client/RestClient$RequestHeadersSpec$ConvertibleClientHttpResponse";

    private static final String PARAMETERIZED_TYPE_REFERENCE = "Lorg/springframework/core/ParameterizedTypeReference;";

    private static final List<Rule> REQUEST_RULES = List.of(
            rule("body(Ljava/lang/Object;)", Role.OBJECT_SOURCE),
            new Rule("body(Ljava/lang/Object;" + PARAMETERIZED_TYPE_REFERENCE + ")",
                    Map.of(0, Role.OBJECT_SOURCE, 1, Role.REFERENCE)));

    private static final List<Rule> RESPONSE_RULES = List.of(
            rule("body(Ljava/lang/Class;)", Role.CLASS_TARGET),
            rule("requiredBody(Ljava/lang/Class;)", Role.CLASS_TARGET),
            rule("body(" + PARAMETERIZED_TYPE_REFERENCE + ")", Role.REFERENCE),
            rule("requiredBody(" + PARAMETERIZED_TYPE_REFERENCE + ")", Role.REFERENCE));

    private static final List<Rule> EXCHANGE_RULES = List.of(
            rule("bodyTo(Ljava/lang/Class;)", Role.CLASS_TARGET),
            rule("bodyTo(" + PARAMETERIZED_TYPE_REFERENCE + ")", Role.REFERENCE));

    static final Map<String, List<Rule>> OWNER_RULES = Map.of(
            REQUEST_BODY_SPEC, REQUEST_RULES,
            REQUEST_BODY_URI_SPEC, REQUEST_RULES,
            RESPONSE_SPEC, RESPONSE_RULES,
            CONVERTIBLE_RESPONSE, EXCHANGE_RULES);

    private static Rule rule(String signature, Role role) {
        return new Rule(signature, Map.of(0, role));
    }

    @Override
    public @Nullable BeanFactoryInitializationAotContribution processAheadOfTime(ConfigurableListableBeanFactory beanFactory) {
        var loader = beanFactory.getBeanClassLoader();
        if (loader == null) return null;
        // RestClient 与 Jackson 都存在时才处理，转换器才可能是 JSON
        if (!ClassUtils.isPresent("org.springframework.web.client.RestClient", loader)) return null;
        if (!ClassUtils.isPresent("tools.jackson.databind.util.ClassUtil", loader)) return null;
        var packages = BindingResolver.basePackages(beanFactory);
        if (packages.isEmpty()) return null;
        var calls = BindingCallScanner.scan(loader, packages, OWNER_RULES);
        if (calls.isEmpty()) return null;
        var types = BindingResolver.resolve(calls, loader, LABEL);
        BindingResolver.logResolved(LABEL, packages, calls.size(), types);
        return BindingResolver.contribution(LABEL, types);
    }
}
