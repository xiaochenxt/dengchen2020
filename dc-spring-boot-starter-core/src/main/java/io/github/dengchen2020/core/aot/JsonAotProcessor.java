package io.github.dengchen2020.core.aot;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.aot.BeanFactoryInitializationAotContribution;
import org.springframework.beans.factory.aot.BeanFactoryInitializationAotProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.util.ClassUtils;

import java.util.Set;

/**
 * 在 process-aot 中扫描 {@code JsonUtils}/{@code JsonHelper} 的调用点，为 Jackson 序列化与反序列化涉及的类型注册绑定反射提示。
 * <p>调用点类型必须能静态确定，否则构建期直接报错；JDK 类型由 Jackson 内建处理，直接排除。</p>
 */
@NullMarked
public final class JsonAotProcessor implements BeanFactoryInitializationAotProcessor {

    static final String LABEL = "JsonUtils/JsonHelper";

    static final Set<String> OWNERS = Set.of(
            "io/github/dengchen2020/core/utils/JsonUtils",
            "io/github/dengchen2020/core/utils/JsonHelper");

    static final Set<String> SIGNATURES = Set.of(
            "toJson(Ljava/util/function/Supplier;)",
            "toJsonIgnoreNull(Ljava/util/function/Supplier;)",
            "serialize(Ljava/util/function/Supplier;)",
            "valueToTree(Ljava/util/function/Supplier;)",
            "convertValue(Ljava/util/function/Supplier;Ljava/lang/Class;)",
            "convertValue(Ljava/util/function/Supplier;Ltools/jackson/core/type/TypeReference;)",
            "fromJson(Ljava/lang/String;Ljava/lang/Class;)",
            "fromJson(Ljava/lang/String;Ltools/jackson/core/type/TypeReference;)",
            "deserialize([BLjava/lang/Class;)",
            "deserialize([BLtools/jackson/core/type/TypeReference;)",
            "readStreamHandleObject(Ljava/io/InputStream;Ljava/lang/Class;Ljava/util/function/Consumer;)",
            "readStreamHandleObject(Ljava/io/InputStream;Ltools/jackson/core/type/TypeReference;Ljava/util/function/Consumer;)");

    @Override
    public @Nullable BeanFactoryInitializationAotContribution processAheadOfTime(ConfigurableListableBeanFactory beanFactory) {
        var loader = beanFactory.getBeanClassLoader();
        if (loader == null) return null;
        // 业务项目未引入 Jackson 时不做任何扫描，Jackson 类型只通过 JacksonJdkTypes 隔离加载
        if (!ClassUtils.isPresent("tools.jackson.databind.util.ClassUtil", loader)) return null;
        var packages = BindingResolver.basePackages(beanFactory);
        if (packages.isEmpty()) return null;
        var calls = BindingCallScanner.scan(loader, packages, OWNERS, SIGNATURES);
        if (calls.isEmpty()) return null;
        var types = BindingResolver.resolve(calls, loader, LABEL);
        BindingResolver.logResolved(LABEL, packages, calls.size(), types);
        return BindingResolver.contribution(types);
    }
}
