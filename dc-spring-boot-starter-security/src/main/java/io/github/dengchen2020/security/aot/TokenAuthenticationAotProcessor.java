package io.github.dengchen2020.security.aot;

import io.github.dengchen2020.core.aot.BindingCallScanner;
import io.github.dengchen2020.core.aot.BindingCallScanner.Role;
import io.github.dengchen2020.core.aot.BindingCallScanner.Rule;
import io.github.dengchen2020.core.aot.BindingResolver;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.aot.BeanFactoryInitializationAotContribution;
import org.springframework.beans.factory.aot.BeanFactoryInitializationAotProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.util.ClassUtils;

import java.util.List;
import java.util.Map;

/**
 * 在 process-aot 中扫描 {@code TokenService.createToken} 与 {@code refreshAuthentication} 的调用点，
 * 为传入的认证信息真实类型注册绑定反射提示。
 * <p>三个 starter 内部调用点无法被 core 的业务包扫描命中，而 {@code AuthenticationConvert.serialize}
 * 按对象的实际运行时类型序列化，因此在业务调用点按传入参数的静态类型注册；规则与 Jackson 链路一致。</p>
 */
@NullMarked
final class TokenAuthenticationAotProcessor implements BeanFactoryInitializationAotProcessor {

    static final String LABEL = "TokenAuth";

    private static final String AUTHENTICATION = "Lio/github/dengchen2020/core/security/principal/Authentication;";
    private static final String TOKEN_SERVICE = "io/github/dengchen2020/security/authentication/token/TokenService";
    private static final String REDIS_TOKEN_SERVICE =
            "io/github/dengchen2020/security/authentication/token/RedisTokenService";
    private static final String REDIS_SIMPLE_TOKEN_SERVICE =
            "io/github/dengchen2020/security/authentication/token/RedisSimpleTokenService";

    private static final Rule CREATE_TOKEN = rule("createToken(" + AUTHENTICATION + ")");
    private static final Rule REFRESH_AUTHENTICATION = rule("refreshAuthentication(" + AUTHENTICATION + ")");

    static final Map<String, List<Rule>> OWNER_RULES = Map.of(
            TOKEN_SERVICE, List.of(CREATE_TOKEN),
            REDIS_TOKEN_SERVICE, List.of(
                    CREATE_TOKEN,
                    rule("createToken(" + AUTHENTICATION + "I)"),
                    rule("createToken(" + AUTHENTICATION + "IJ)"),
                    REFRESH_AUTHENTICATION),
            REDIS_SIMPLE_TOKEN_SERVICE, List.of(
                    CREATE_TOKEN,
                    rule("createToken(" + AUTHENTICATION + "J)"),
                    REFRESH_AUTHENTICATION));

    /**
     * 认证信息都是第 1 个参数。
     */
    private static Rule rule(String signature) {
        return new Rule(signature, Map.of(0, Role.OBJECT_SOURCE));
    }

    @Override
    public @Nullable BeanFactoryInitializationAotContribution processAheadOfTime(ConfigurableListableBeanFactory beanFactory) {
        var loader = beanFactory.getBeanClassLoader();
        if (loader == null) return null;
        if (!ClassUtils.isPresent("io.github.dengchen2020.security.authentication.token.TokenService", loader)) return null;
        // 认证信息由 AuthenticationConvert 的 Jackson 序列化处理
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
