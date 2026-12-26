package io.github.dengchen2020.aot.exclude.autoconfiguration;

import java.util.List;

/**
 * 内置的自动配置排除规则：自动配置类与其提供的 bean 类型。
 * <p>用户包（含同包名的业务二方库）未引用这些类型时，process-aot 阶段排除对应自动配置。</p>
 *
 * @author xiaochen
 * @since 2026/12/10
 */
final class AutoConfigurationExcludeRules {

    /**
     * @param autoConfiguration 自动配置类全限定名
     * @param types             该自动配置提供的 bean 类型全限定名（含可注入的接口），用户代码引用任一即视为已使用
     * @param dependsOn         该自动配置生效所依赖的其它自动配置类，保留本自动配置时必须一并保留
     */
    record Rule(String autoConfiguration, List<String> types, List<String> dependsOn) {

        Rule(String autoConfiguration, List<String> types) {
            this(autoConfiguration, types, List.of());
        }

    }

    /**
     * 属性驱动的规则：这些属性前缀下没有任何配置时排除对应自动配置。
     *
     * @param autoConfiguration 自动配置类全限定名
     * @param propertyPrefixes  判定为「已配置」的属性前缀，任一前缀下存在属性即保留
     * @param types             该自动配置提供的 bean 类型全限定名，用于构建期校验
     */
    record PropertyRule(String autoConfiguration, List<String> propertyPrefixes, List<String> types) {}

    private static final String JDBC_TEMPLATE_AUTO_CONFIGURATION =
            "org.springframework.boot.jdbc.autoconfigure.JdbcTemplateAutoConfiguration";

    private static final List<Rule> RULES = List.of(
            new Rule(JDBC_TEMPLATE_AUTO_CONFIGURATION, List.of(
                    "org.springframework.jdbc.core.JdbcOperations",
                    "org.springframework.jdbc.core.JdbcTemplate",
                    "org.springframework.jdbc.core.namedparam.NamedParameterJdbcOperations",
                    "org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate")),
            // JdbcClient 由 JdbcClientAutoConfiguration 提供，其 @Bean 依赖 NamedParameterJdbcTemplate
            new Rule("org.springframework.boot.jdbc.autoconfigure.JdbcClientAutoConfiguration",
                    List.of("org.springframework.jdbc.core.simple.JdbcClient"),
                    List.of(JDBC_TEMPLATE_AUTO_CONFIGURATION)),
            new Rule("org.springframework.boot.restclient.autoconfigure.RestTemplateAutoConfiguration", List.of(
                    "org.springframework.web.client.RestOperations",
                    "org.springframework.web.client.RestTemplate",
                    "org.springframework.boot.restclient.RestTemplateBuilder")));

    private static final List<PropertyRule> PROPERTY_RULES = List.of(
            // 未定义任何 SSL bundle 时注册的是空 registry，连带 SslProperties 也一并消失
            new PropertyRule("org.springframework.boot.autoconfigure.ssl.SslAutoConfiguration",
                    List.of("spring.ssl.bundle.pem", "spring.ssl.bundle.jks"),
                    List.of("org.springframework.boot.ssl.SslBundles",
                            "org.springframework.boot.ssl.SslBundleRegistry",
                            "org.springframework.boot.autoconfigure.ssl.SslProperties")),
            // 未配置 spring.info 时移除 GitProperties / BuildProperties，主要供 actuator info 端点使用
            new PropertyRule("org.springframework.boot.autoconfigure.info.ProjectInfoAutoConfiguration",
                    List.of("spring.info"),
                    List.of("org.springframework.boot.info.GitProperties",
                            "org.springframework.boot.info.BuildProperties")),
            // 未配置 spring.netty 时构造器不做任何事，只剩一个懒加载排除过滤器
            new PropertyRule("org.springframework.boot.netty.autoconfigure.NettyAutoConfiguration",
                    List.of("spring.netty"),
                    List.of("org.springframework.boot.netty.autoconfigure.NettyProperties")));

    private AutoConfigurationExcludeRules() {}

    static List<Rule> rules() {
        return RULES;
    }

    static List<PropertyRule> propertyRules() {
        return PROPERTY_RULES;
    }

}
