package io.github.dengchen2020.core.aot;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.aot.BeanFactoryInitializationAotContribution;
import org.springframework.beans.factory.aot.BeanFactoryInitializationAotProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.util.ClassUtils;

import java.util.Set;

/**
 * 在 process-aot 中扫描 {@code XmlUtils}/{@code XmlHelper} 的调用点，为 XML 序列化与反序列化涉及的类型注册绑定反射提示。
 * <p>调用点类型必须能静态确定，否则构建期直接报错；JDK 类型由 Jackson 内建处理，直接排除。</p>
 */
@NullMarked
public final class XmlAotProcessor implements BeanFactoryInitializationAotProcessor {

    static final String LABEL = "XmlUtils/XmlHelper";

    static final Set<String> OWNERS = Set.of(
            "io/github/dengchen2020/core/utils/XmlUtils",
            "io/github/dengchen2020/core/utils/XmlHelper");

    static final Set<String> SIGNATURES = Set.of(
            "toXml(Ljava/util/function/Supplier;)",
            "toXmlIgnoreNull(Ljava/util/function/Supplier;)",
            "fromXml(Ljava/lang/String;Ljava/lang/Class;)",
            "fromXml(Ljava/lang/String;Ltools/jackson/core/type/TypeReference;)");

    @Override
    public @Nullable BeanFactoryInitializationAotContribution processAheadOfTime(ConfigurableListableBeanFactory beanFactory) {
        var loader = beanFactory.getBeanClassLoader();
        if (loader == null) return null;
        // 业务项目未引入 jackson-dataformat-xml 时不做任何扫描
        if (!ClassUtils.isPresent("tools.jackson.dataformat.xml.XmlMapper", loader)) return null;
        var packages = BindingResolver.basePackages(beanFactory);
        if (packages.isEmpty()) return null;
        var calls = BindingCallScanner.scan(loader, packages, OWNERS, SIGNATURES);
        if (calls.isEmpty()) return null;
        var types = BindingResolver.resolve(calls, loader, LABEL);
        BindingResolver.logResolved(LABEL, packages, calls.size(), types);
        return BindingResolver.contribution(types);
    }
}
