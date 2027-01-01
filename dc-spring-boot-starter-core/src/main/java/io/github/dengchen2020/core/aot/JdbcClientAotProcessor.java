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
 * 在 process-aot 中扫描 {@code JdbcClient.query(Class)} 的调用点，为结果映射类型注册绑定反射提示
 * （默认 RowMapper 是 {@code SimplePropertyRowMapper} / {@code SingleColumnRowMapper}，均依赖反射写属性）。
 * <p>目标类型必须能静态确定，否则构建期直接报错；框架类型直接排除。</p>
 */
@NullMarked
public final class JdbcClientAotProcessor implements BeanFactoryInitializationAotProcessor {

    static final String LABEL = "JdbcClient";

    private static final String STATEMENT_SPEC = "org/springframework/jdbc/core/simple/JdbcClient$StatementSpec";

    private static final List<Rule> RULES = List.of(
            new Rule("query(Ljava/lang/Class;)", Map.of(0, Role.CLASS_TARGET)));

    static final Map<String, List<Rule>> OWNER_RULES = Map.of(STATEMENT_SPEC, RULES);

    @Override
    public @Nullable BeanFactoryInitializationAotContribution processAheadOfTime(ConfigurableListableBeanFactory beanFactory) {
        var loader = beanFactory.getBeanClassLoader();
        if (loader == null) return null;
        if (!ClassUtils.isPresent("org.springframework.jdbc.core.simple.JdbcClient", loader)) return null;
        var packages = BindingResolver.basePackages(beanFactory);
        if (packages.isEmpty()) return null;
        var calls = BindingCallScanner.scan(loader, packages, OWNER_RULES);
        if (calls.isEmpty()) return null;
        var types = BindingResolver.resolve(calls, loader, LABEL, BindingResolver::isFrameworkClass);
        BindingResolver.logResolved(LABEL, packages, calls.size(), types);
        return BindingResolver.contribution(LABEL, types);
    }
}
