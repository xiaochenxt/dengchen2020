package io.github.dengchen2020.jpa.aot;

import com.querydsl.core.types.Expression;
import io.github.dengchen2020.jpa.base.QuerydslJpaRepository;
import io.github.dengchen2020.jpa.base.QuerydslPagingJpaRepository;
import io.github.dengchen2020.jpa.querydsl.DcProjections;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.aot.generate.GenerationContext;
import org.springframework.beans.factory.aot.BeanFactoryInitializationAotContribution;
import org.springframework.beans.factory.aot.BeanFactoryInitializationAotProcessor;
import org.springframework.beans.factory.aot.BeanFactoryInitializationCode;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurationPackages;
import org.springframework.core.ResolvableType;
import org.springframework.data.querydsl.EntityPathResolver;
import org.springframework.util.ClassUtils;

import javax.lang.model.element.Modifier;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 构建期把 {@code selectBean}/{@code selectRecord}/{@code selectConstructor} 的投影装配与实体字段匹配全部算好，
 * 并生成运行时代码。
 * <p>
 * 生成内容：每个投影类型一个零反射的投影工厂、每个「投影类型 × Q 类」一个字段匹配计划（直接读 Q 类字段）、
 * 每个 Q 类一个字段元数据（未生成计划时的兜底），以及两个注册表；由 initializer 在 refresh 之前安装到
 * {@code DcProjections}，运行期查表即可，不再需要投影类型与 Q 类的任何反射提示。
 *
 * @author xiaochen
 * @since 2026/12/7
 */
@NullMarked
public class ProjectionAotProcessor implements BeanFactoryInitializationAotProcessor {

    private static final String QUERYDSL_REPOSITORY = QuerydslJpaRepository.class.getName();

    private static final String GENERATED_PACKAGE = ProjectionAotProcessor.class.getPackageName();

    private static final String PROJECTION_REGISTRY_SIMPLE_NAME = "ProjectionRegistryImpl__Dc";

    private static final String ENTITY_META_REGISTRY_SIMPLE_NAME = "EntityMetaRegistryImpl__Dc";

    private static final String ENTITY_PATH_RESOLVER_SIMPLE_NAME = "EntityPathResolverImpl__Dc";

    private static final String ENTITY_PATH_RESOLVER_BEAN_NAME = "entityPathResolver";

    private static final String PROJECTIONS_PACKAGE = DcProjections.class.getPackageName();

    private static final String INSTALLER_SIMPLE_NAME = "ProjectionRegistries__Dc";

    @Override
    public @Nullable BeanFactoryInitializationAotContribution processAheadOfTime(ConfigurableListableBeanFactory beanFactory) {
        var classLoader = beanFactory.getBeanClassLoader();
        if (classLoader == null || !ClassUtils.isPresent(QUERYDSL_REPOSITORY, classLoader)) return null;
        var basePackages = basePackages(beanFactory);
        if (basePackages.isEmpty()) return null;
        var scan = ProjectionCallScanner.scan(classLoader, basePackages);
        var creators = new LinkedHashMap<Class<?>, ProjectionDescriptor>();
        var plans = new LinkedHashMap<Class<?>, Map<Class<?>, ProjectionDescriptor>>();
        var unresolved = new ArrayList<String>();
        for (var call : scan.callSites()) {
            if (call.projectionType() == null) {
                unresolved.add(call.source() + " -> " + call.owner() + "." + call.method());
                continue;
            }
            var type = load(call.projectionType(), classLoader);
            if (type == null) continue;
            if (ProjectionCallScanner.SELECT_BEAN.equals(call.method()) && type.isRecord()) {
                throw new IllegalStateException("投影类型是 record，应使用 selectRecord：" + call.source()
                        + " -> " + call.owner() + "." + call.method() + "(" + type.getName() + ".class)");
            }
            var descriptor = ProjectionCallScanner.SELECT_CONSTRUCTOR.equals(call.method())
                    ? ProjectionDescriptor.constructor(type)
                    : ProjectionDescriptor.of(type);
            if (descriptor == null) continue;
            var existing = creators.get(type);
            if (existing != null && existing.kind() != descriptor.kind()) {
                throw new IllegalStateException("投影类型 " + type.getName() + " 不能同时用于 " + existing.kind()
                        + " 与 " + descriptor.kind() + " 投影：" + call.source());
            }
            creators.put(type, descriptor);
            if (ProjectionCallScanner.SELECT_CONSTRUCTOR.equals(call.method())) continue;
            var qType = qType(call.owner(), classLoader);
            if (qType != null) plans.computeIfAbsent(type, unused -> new LinkedHashMap<>()).putIfAbsent(qType, descriptor);
        }
        var entityQTypes = entityQTypes(scan, classLoader);
        var metas = new LinkedHashMap<Class<?>, List<Field>>();
        var paths = new LinkedHashMap<Class<?>, String>();
        for (var entry : entityQTypes.entrySet()) {
            var qType = entry.getValue();
            var fields = expressionFields(qType);
            if (!fields.isEmpty()) metas.put(qType, fields);
            var field = pathField(qType);
            if (field != null) paths.put(entry.getKey(), qType.getCanonicalName() + "." + field.getName());
        }
        for (var name : scan.entityPathTypes()) {
            var qType = load(name, classLoader);
            if (qType == null) continue;
            var fields = expressionFields(qType);
            if (!fields.isEmpty()) metas.putIfAbsent(qType, fields);
        }
        if (creators.isEmpty() && metas.isEmpty() && paths.isEmpty()) return null;
        var registerResolver = !paths.isEmpty() && !hasResolverBean(beanFactory);
        System.out.println("[dc-projection] packages=" + basePackages + " projections=" + creators.size()
                + " plans=" + plans.values().stream().mapToInt(Map::size).sum() + " entityMetas=" + metas.size()
                + " entityPaths=" + paths.size() + " pathResolver=" + registerResolver);
        unresolved.forEach(call -> System.out.println("[dc-projection] 投影类型不是类字面量，构建期无法生成投影工厂：" + call));
        return new Contribution(creators, plans, metas, paths, registerResolver);
    }

    /**
     * 启动类所在包及自动配置包
     */
    private static Set<String> basePackages(ConfigurableListableBeanFactory beanFactory) {
        var basePackages = new LinkedHashSet<String>();
        for (var beanName : beanFactory.getBeanNamesForAnnotation(SpringBootConfiguration.class)) {
            var beanType = beanFactory.getType(beanName);
            if (beanType != null) basePackages.add(ClassUtils.getPackageName(ClassUtils.getUserClass(beanType)));
        }
        if (basePackages.isEmpty()) {
            try {
                basePackages.addAll(AutoConfigurationPackages.get(beanFactory));
            } catch (IllegalStateException ignored) {
                // 未启用自动配置时没有可扫描的包
            }
        }
        return basePackages;
    }

    /**
     * 调用点所属仓库对应的 Q 类，解析不出实体时返回 {@code null}
     */
    private static @Nullable Class<?> qType(String owner, ClassLoader classLoader) {
        var repository = load(owner, classLoader);
        if (repository == null) return null;
        var domain = domainType(repository);
        return domain == null ? null : load(queryClassName(domain), classLoader);
    }

    /**
     * 仓库接口的实体类型，同时兼容 {@code QuerydslJpaRepository} 与 {@code QuerydslPagingJpaRepository}
     */
    private static @Nullable Class<?> domainType(Class<?> repository) {
        for (var type : List.of(QuerydslJpaRepository.class, QuerydslPagingJpaRepository.class)) {
            if (!type.isAssignableFrom(repository)) continue;
            var domain = ResolvableType.forClass(repository).as(type).getGeneric(0).resolve();
            if (domain != null) return domain;
        }
        return null;
    }

    /**
     * 仓库接口的实体类型与 Q 类
     */
    private static Map<Class<?>, Class<?>> entityQTypes(ProjectionCallScanner.Result scan, ClassLoader classLoader) {
        var types = new LinkedHashMap<Class<?>, Class<?>>();
        for (var name : scan.repositoryTypes()) {
            var repository = load(name, classLoader);
            if (repository == null) continue;
            var domain = domainType(repository);
            if (domain == null) continue;
            var qType = load(queryClassName(domain), classLoader);
            if (qType != null) types.putIfAbsent(domain, qType);
        }
        return types;
    }

    /**
     * 与 {@code SimpleEntityPathResolver} 相同的静态字段查找规则，只取 public 字段以便跨包引用
     */
    static @Nullable Field pathField(Class<?> qType) {
        for (var type = qType; type != null && type != Object.class; type = type.getSuperclass()) {
            for (var field : type.getDeclaredFields()) {
                var modifiers = field.getModifiers();
                if (java.lang.reflect.Modifier.isStatic(modifiers) && java.lang.reflect.Modifier.isPublic(modifiers)
                        && field.getType() == type) return field;
            }
        }
        return null;
    }

    /**
     * 容器里是否已有 {@code EntityPathResolver} bean，有则不覆盖用户自定义实现
     */
    private static boolean hasResolverBean(ConfigurableListableBeanFactory beanFactory) {
        return beanFactory.getBeanNamesForType(EntityPathResolver.class).length > 0;
    }

    /**
     * 与 {@code SimpleEntityPathResolver} 的 Q 类命名规则保持一致
     */
    private static String queryClassName(Class<?> domain) {
        var shortName = ClassUtils.getShortName(domain);
        var separator = shortName.indexOf('.');
        var outerPrefix = separator < 0 ? "" : shortName.substring(0, separator) + "_";
        return domain.getPackageName() + ".Q" + outerPrefix + domain.getSimpleName();
    }

    /**
     * Q 类中所有 QueryDSL 表达式字段，只保留生成的元数据类可访问的字段
     */
    private static List<Field> expressionFields(Class<?> qType) {
        if (!java.lang.reflect.Modifier.isPublic(qType.getModifiers()) || qType.getEnclosingClass() != null) {
            return List.of();
        }
        var fields = new LinkedHashMap<String, Field>();
        for (var field : qType.getDeclaredFields()) {
            if (field.isSynthetic() || !Expression.class.isAssignableFrom(field.getType())) continue;
            if (!accessible(field, qType)) continue;
            fields.putIfAbsent(field.getName(), field);
        }
        return List.copyOf(fields.values());
    }

    /**
     * 匹配计划生成在投影类型所在包，只有 public 字段能跨包读取，存在非 public 表达式字段时放弃生成计划
     */
    private static @Nullable List<Field> planFields(Class<?> qType) {
        if (!java.lang.reflect.Modifier.isPublic(qType.getModifiers()) || qType.getEnclosingClass() != null) {
            return null;
        }
        var fields = new ArrayList<Field>();
        for (var field : qType.getDeclaredFields()) {
            if (field.isSynthetic() || !Expression.class.isAssignableFrom(field.getType())) continue;
            if (!java.lang.reflect.Modifier.isPublic(field.getModifiers())) return null;
            fields.add(field);
        }
        return fields.isEmpty() ? null : List.copyOf(fields);
    }

    private static boolean accessible(Field field, Class<?> qType) {
        var modifiers = field.getModifiers();
        if (java.lang.reflect.Modifier.isPublic(modifiers)) return true;
        if (java.lang.reflect.Modifier.isPrivate(modifiers)) return false;
        return field.getDeclaringClass().getPackageName().equals(qType.getPackageName());
    }

    private static @Nullable Class<?> load(String className, ClassLoader classLoader) {
        try {
            return Class.forName(className, false, classLoader);
        } catch (ClassNotFoundException | LinkageError e) {
            return null;
        }
    }

    private record Contribution(Map<Class<?>, ProjectionDescriptor> creators,
                                Map<Class<?>, Map<Class<?>, ProjectionDescriptor>> plans,
                                Map<Class<?>, List<Field>> metas,
                                Map<Class<?>, String> paths,
                                boolean registerResolver) implements BeanFactoryInitializationAotContribution {

        @Override
        public void applyTo(GenerationContext generationContext, BeanFactoryInitializationCode beanFactoryInitializationCode) {
            var files = generationContext.getGeneratedFiles();
            var creatorNames = new LinkedHashMap<Class<?>, String>();
            for (var entry : creators.entrySet()) {
                var className = ProjectionSourceGenerator.creatorClassName(entry.getValue());
                files.addSourceFile(className, ProjectionSourceGenerator.creatorSource(entry.getValue(), className));
                creatorNames.put(entry.getKey(), className);
            }
            var planNames = new LinkedHashMap<Class<?>, Map<Class<?>, String>>();
            for (var byPathType : plans.entrySet()) {
                var names = new LinkedHashMap<Class<?>, String>();
                for (var entry : byPathType.getValue().entrySet()) {
                    var fields = planFields(entry.getKey());
                    if (fields == null) continue;
                    var className = ProjectionSourceGenerator.planClassName(entry.getValue(), entry.getKey());
                    files.addSourceFile(className, ProjectionSourceGenerator.planSource(
                            entry.getValue(), entry.getKey(), fields, creatorNames.get(byPathType.getKey()), className));
                    names.put(entry.getKey(), className);
                }
                if (!names.isEmpty()) planNames.put(byPathType.getKey(), names);
            }
            var metaNames = new LinkedHashMap<Class<?>, String>();
            for (var entry : metas.entrySet()) {
                var className = ProjectionSourceGenerator.metaClassName(entry.getKey());
                files.addSourceFile(className, ProjectionSourceGenerator.metaSource(entry.getKey(), entry.getValue(), className));
                metaNames.put(entry.getKey(), className);
            }
            var projectionRegistry = GENERATED_PACKAGE + "." + PROJECTION_REGISTRY_SIMPLE_NAME;
            files.addSourceFile(projectionRegistry, ProjectionSourceGenerator.projectionRegistrySource(
                    GENERATED_PACKAGE, PROJECTION_REGISTRY_SIMPLE_NAME, creatorNames, planNames));
            var entityMetaRegistry = GENERATED_PACKAGE + "." + ENTITY_META_REGISTRY_SIMPLE_NAME;
            files.addSourceFile(entityMetaRegistry, ProjectionSourceGenerator.entityMetaRegistrySource(
                    GENERATED_PACKAGE, ENTITY_META_REGISTRY_SIMPLE_NAME, metaNames));
            var entityPathResolver = GENERATED_PACKAGE + "." + ENTITY_PATH_RESOLVER_SIMPLE_NAME;
            if (registerResolver) {
                files.addSourceFile(entityPathResolver, ProjectionSourceGenerator.entityPathResolverSource(
                        GENERATED_PACKAGE, ENTITY_PATH_RESOLVER_SIMPLE_NAME, paths));
            }
            var installer = PROJECTIONS_PACKAGE + "." + INSTALLER_SIMPLE_NAME;
            files.addSourceFile(installer, ProjectionSourceGenerator.installerSource(
                    PROJECTIONS_PACKAGE, INSTALLER_SIMPLE_NAME, projectionRegistry, entityMetaRegistry));
            var method = beanFactoryInitializationCode.getMethods().add("installDcProjections", builder -> {
                builder.addModifiers(Modifier.PUBLIC, Modifier.STATIC)
                        .addParameter(ConfigurableListableBeanFactory.class, BeanFactoryInitializationCode.BEAN_FACTORY_VARIABLE)
                        .addStatement("$L.install()", installer);
                if (registerResolver) {
                    builder.addStatement("$L.registerSingleton($S, new $L())", BeanFactoryInitializationCode.BEAN_FACTORY_VARIABLE,
                            ENTITY_PATH_RESOLVER_BEAN_NAME, entityPathResolver);
                }
            });
            beanFactoryInitializationCode.addInitializer(method.toMethodReference());
        }
    }
}
