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
 * 在 process-aot 中扫描 {@code EntityManager} 带结果类型的调用点，为实体类注册反射提示：
 * {@code find}/{@code getReference}/{@code createQuery}/{@code createNamedQuery}/{@code createNativeQuery}/{@code createEntityGraph}。
 * <p>结果类型必须能静态确定，否则构建期直接报错；框架类型直接排除。</p>
 */
@NullMarked
public final class EntityManagerAotProcessor implements BeanFactoryInitializationAotProcessor {

    static final String LABEL = "EntityManager";

    private static final String ENTITY_MANAGER = "jakarta/persistence/EntityManager";

    private static final String CLASS = "Ljava/lang/Class;";
    private static final String OBJECT = "Ljava/lang/Object;";

    private static final List<Rule> RULES = List.of(
            rule("find(" + CLASS + OBJECT + ")", 0),
            rule("find(" + CLASS + OBJECT + "Ljava/util/Map;)", 0),
            rule("find(" + CLASS + OBJECT + "Ljakarta/persistence/LockModeType;)", 0),
            rule("find(" + CLASS + OBJECT + "Ljakarta/persistence/LockModeType;Ljava/util/Map;)", 0),
            rule("find(" + CLASS + OBJECT + "[Ljakarta/persistence/FindOption;)", 0),
            rule("getReference(" + CLASS + OBJECT + ")", 0),
            rule("createQuery(Ljava/lang/String;" + CLASS + ")", 1),
            rule("createNamedQuery(Ljava/lang/String;" + CLASS + ")", 1),
            rule("createNativeQuery(Ljava/lang/String;" + CLASS + ")", 1),
            rule("createEntityGraph(" + CLASS + ")", 0));

    static final Map<String, List<Rule>> OWNER_RULES = Map.of(ENTITY_MANAGER, RULES);

    private static Rule rule(String signature, int index) {
        return new Rule(signature, Map.of(index, Role.CLASS_TARGET));
    }

    @Override
    public @Nullable BeanFactoryInitializationAotContribution processAheadOfTime(ConfigurableListableBeanFactory beanFactory) {
        var loader = beanFactory.getBeanClassLoader();
        if (loader == null) return null;
        if (!ClassUtils.isPresent("jakarta.persistence.EntityManager", loader)) return null;
        var packages = BindingResolver.basePackages(beanFactory);
        if (packages.isEmpty()) return null;
        var calls = BindingCallScanner.scan(loader, packages, OWNER_RULES);
        if (calls.isEmpty()) return null;
        var types = BindingResolver.resolve(calls, loader, LABEL, BindingResolver::isFrameworkClass);
        BindingResolver.logResolved(LABEL, packages, calls.size(), types);
        return BindingResolver.contribution(LABEL, types);
    }
}
