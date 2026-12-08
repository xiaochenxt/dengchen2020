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
 * 在 process-aot 中扫描 {@code JsonUtils}/{@code JsonHelper} 的调用点，为 Jackson 序列化与反序列化涉及的类型注册绑定反射提示。
 * <p>调用点类型必须能静态确定，否则构建期直接报错；JDK 与树模型类型由 Jackson 内建处理，直接排除。</p>
 */
@NullMarked
public final class JsonAotProcessor implements BeanFactoryInitializationAotProcessor {

    static final String LABEL = "JsonUtils/JsonHelper";

    private static final String UTILS = "io/github/dengchen2020/core/utils/JsonUtils";
    private static final String HELPER = "io/github/dengchen2020/core/utils/JsonHelper";

    private static final List<Rule> RULES = List.of(
            rule("toJson(Ljava/util/function/Supplier;)", 0, Role.SUPPLIER_SOURCE),
            rule("toJsonIgnoreNull(Ljava/util/function/Supplier;)", 0, Role.SUPPLIER_SOURCE),
            rule("serialize(Ljava/util/function/Supplier;)", 0, Role.SUPPLIER_SOURCE),
            rule("valueToTree(Ljava/util/function/Supplier;)", 0, Role.SUPPLIER_SOURCE),
            rule("convertValue(Ljava/util/function/Supplier;Ljava/lang/Class;)",
                    0, Role.SUPPLIER_SOURCE, 1, Role.CLASS_TARGET),
            rule("convertValue(Ljava/util/function/Supplier;Ltools/jackson/core/type/TypeReference;)",
                    0, Role.SUPPLIER_SOURCE, 1, Role.REFERENCE),
            rule("fromJson(Ljava/lang/String;Ljava/lang/Class;)", 1, Role.CLASS_TARGET),
            rule("fromJson(Ljava/lang/String;Ltools/jackson/core/type/TypeReference;)", 1, Role.REFERENCE),
            rule("deserialize([BLjava/lang/Class;)", 1, Role.CLASS_TARGET),
            rule("deserialize([BLtools/jackson/core/type/TypeReference;)", 1, Role.REFERENCE),
            rule("readStreamHandleObject(Ljava/io/InputStream;Ljava/lang/Class;Ljava/util/function/Consumer;)",
                    1, Role.CLASS_TARGET),
            rule("readStreamHandleObject(Ljava/io/InputStream;Ltools/jackson/core/type/TypeReference;Ljava/util/function/Consumer;)",
                    1, Role.REFERENCE));

    static final Map<String, List<Rule>> OWNER_RULES = Map.of(UTILS, RULES, HELPER, RULES);

    private static Rule rule(String signature, int index, Role role) {
        return new Rule(signature, Map.of(index, role));
    }

    private static Rule rule(String signature, int first, Role firstRole, int second, Role secondRole) {
        return new Rule(signature, Map.of(first, firstRole, second, secondRole));
    }

    @Override
    public @Nullable BeanFactoryInitializationAotContribution processAheadOfTime(ConfigurableListableBeanFactory beanFactory) {
        var loader = beanFactory.getBeanClassLoader();
        if (loader == null) return null;
        // 业务项目未引入 Jackson 时不做任何扫描，Jackson 类型只通过 JacksonJdkTypes 隔离加载
        if (!ClassUtils.isPresent("tools.jackson.databind.util.ClassUtil", loader)) return null;
        var packages = BindingResolver.basePackages(beanFactory);
        if (packages.isEmpty()) return null;
        var calls = BindingCallScanner.scan(loader, packages, OWNER_RULES);
        if (calls.isEmpty()) return null;
        var types = BindingResolver.resolve(calls, loader, LABEL);
        BindingResolver.logResolved(LABEL, packages, calls.size(), types);
        return BindingResolver.contribution(types);
    }
}
