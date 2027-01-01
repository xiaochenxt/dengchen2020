package io.github.dengchen2020.jpa.aot;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * dc-jpa 构建期投影代码生成器。
 * <p>生成的投影工厂与 Q 类字段元数据通过直接调用构造器、setter 与读取字段完成装配，运行期不反射。</p>
 *
 * @author xiaochen
 * @since 2026/12/7
 */
@NullMarked
final class ProjectionSourceGenerator {

    private ProjectionSourceGenerator() {
    }

    static String creatorClassName(ProjectionDescriptor descriptor) {
        return generatedName(descriptor.type(), "_DcCreator");
    }

    static String metaClassName(Class<?> qType) {
        return generatedName(qType, "_DcMeta");
    }

    static String planClassName(ProjectionDescriptor descriptor, Class<?> qType) {
        return generatedName(descriptor.type(), "_" + qType.getSimpleName() + "_DcPlan");
    }

    /**
     * 生成类名，嵌套类型按规范名展开，避免同包下不同外部类的同名嵌套类型撞名
     */
    private static String generatedName(Class<?> type, String suffix) {
        var packageName = type.getPackageName();
        var canonical = type.getCanonicalName();
        var relative = canonical.length() > packageName.length() ? canonical.substring(packageName.length() + 1) : canonical;
        return packageName + "." + relative.replace('.', '_') + suffix;
    }

    /**
     * 投影与 Q 类的匹配结果，槽位直接读 Q 类字段，运行期不查 Map
     *
     * @param descriptor 投影类型信息
     * @param qType Q 类
     * @param fields Q 类中可访问的表达式字段
     * @param creatorClassName 投影工厂类名
     * @param className 生成的计划类名
     * @return 计划类源码
     */
    static String planSource(ProjectionDescriptor descriptor, Class<?> qType, List<Field> fields,
                             String creatorClassName, String className) {
        var qTypeName = qType.getCanonicalName();
        var byName = new java.util.HashMap<String, Field>();
        for (var field : fields) byName.putIfAbsent(field.getName(), field);
        var components = descriptor.components();
        var source = new StringBuilder();
        source.append("package ").append(descriptor.type().getPackageName()).append(";\n\n")
                .append("import com.querydsl.core.types.EntityPath;\n")
                .append("import com.querydsl.core.types.Expression;\n")
                .append("import io.github.dengchen2020.jpa.querydsl.aot.ProjectionCreator;\n")
                .append("import io.github.dengchen2020.jpa.querydsl.aot.ProjectionPlan;\n")
                .append("import org.springframework.aot.generate.Generated;\n\n")
                .append("/** 构建期生成：投影与实体字段的匹配结果，直接读 Q 类字段，运行期不查 Map。 */\n")
                .append("@Generated\n")
                .append("public final class ").append(simpleName(className)).append(" implements ProjectionPlan {\n\n")
                .append("    private static final ProjectionCreator<?> CREATOR = new ").append(creatorClassName).append("();\n\n")
                .append("    @Override\n")
                .append("    public ProjectionCreator<?> creator() {\n")
                .append("        return CREATOR;\n")
                .append("    }\n\n")
                .append("    @Override\n")
                .append("    public Expression<?>[] slots(EntityPath<?> path) {\n")
                .append("        var q = (").append(qTypeName).append(") path;\n")
                .append("        return new Expression<?>[] {");
        for (var i = 0; i < components.size(); i++) {
            if (i > 0) source.append(", ");
            var field = byName.get(components.get(i).name());
            source.append(field == null ? "null"
                    : Modifier.isStatic(field.getModifiers()) ? qTypeName + "." + field.getName() : "q." + field.getName());
        }
        source.append("};\n    }\n\n")
                .append("    static {\n")
                .append("        var q = ").append(pathReference(qType, qTypeName)).append(";\n");
        for (var i = 0; i < components.size(); i++) {
            var component = components.get(i);
            var field = byName.get(component.name());
            if (field == null) continue;
            source.append("        com.querydsl.core.types.Expression<? extends ").append(boxedName(component.type()))
                    .append("> s").append(i).append(" = ")
                    .append(Modifier.isStatic(field.getModifiers()) ? qTypeName + "." + field.getName() : "q." + field.getName())
                    .append(";\n");
        }
        source.append("    }\n}\n");
        return source.toString();
    }

    static String creatorSource(ProjectionDescriptor descriptor, String className) {
        var type = descriptor.type();
        var typeName = type.getCanonicalName();
        var components = descriptor.components();
        var source = new StringBuilder();
        source.append("package ").append(type.getPackageName()).append(";\n\n")
                .append("import io.github.dengchen2020.jpa.querydsl.aot.ProjectionCreator;\n")
                .append("import org.springframework.aot.generate.Generated;\n\n")
                .append("/** 构建期生成：零反射投影工厂。 */\n")
                .append("@Generated\n")
                .append("public final class ").append(simpleName(className))
                .append(" implements ProjectionCreator<").append(typeName).append("> {\n\n")
                .append("    private static final String[] NAMES = {");
        for (var i = 0; i < components.size(); i++) {
            if (i > 0) source.append(", ");
            source.append(quote(components.get(i).name()));
        }
        source.append("};\n\n")
                .append("    private static final Class<?>[] TYPES = {");
        for (var i = 0; i < components.size(); i++) {
            if (i > 0) source.append(", ");
            source.append(classLiteral(components.get(i).type()));
        }
        source.append("};\n\n")
                .append("    @Override\n")
                .append("    public Class<").append(typeName).append("> type() {\n")
                .append("        return ").append(typeName).append(".class;\n")
                .append("    }\n\n")
                .append("    @Override\n")
                .append("    public String[] names() {\n")
                .append("        return NAMES;\n")
                .append("    }\n\n")
                .append("    @Override\n")
                .append("    public Class<?>[] types() {\n")
                .append("        return TYPES;\n")
                .append("    }\n\n")
                .append("    @Override\n")
                .append("    public boolean isRecord() {\n")
                .append("        return ").append(descriptor.isRecord()).append(";\n")
                .append("    }\n\n")
                .append("    @Override\n")
                .append("    public ").append(typeName).append(" create(Object[] values) {\n");
        if (descriptor.kind() == ProjectionDescriptor.Kind.BEAN) {
            source.append("        var bean = new ").append(typeName).append("();\n");
            for (var i = 0; i < components.size(); i++) {
                var component = components.get(i);
                source.append("        if (values[").append(i).append("] != null) bean.")
                        .append(Objects.requireNonNull(component.setter()).getName()).append("(")
                        .append(cast(component.type(), "values[" + i + "]")).append(");\n");
            }
            source.append("        return bean;\n");
        } else {
            source.append("        return new ").append(typeName).append("(");
            for (var i = 0; i < components.size(); i++) {
                if (i > 0) source.append(", ");
                source.append(nullSafeCast(components.get(i).type(), "values[" + i + "]"));
            }
            source.append(");\n");
        }
        source.append("    }\n");
        if (descriptor.kind() == ProjectionDescriptor.Kind.CONSTRUCTOR) {
            var constructors = descriptor.constructors();
            source.append("\n    private static final Class<?>[][] CONSTRUCTORS = {");
            for (var i = 0; i < constructors.size(); i++) {
                if (i > 0) source.append(", ");
                source.append("{");
                var parameters = constructors.get(i);
                for (var j = 0; j < parameters.size(); j++) {
                    if (j > 0) source.append(", ");
                    source.append(classLiteral(parameters.get(j).type()));
                }
                source.append("}");
            }
            source.append("};\n\n")
                    .append("    @Override\n")
                    .append("    public Class<?>[][] constructors() {\n")
                    .append("        return CONSTRUCTORS;\n")
                    .append("    }\n\n")
                    .append("    @Override\n")
                    .append("    public ").append(typeName).append(" create(Object[] values, int constructor) {\n")
                    .append("        return switch (constructor) {\n");
            for (var i = 0; i < constructors.size(); i++) {
                var parameters = constructors.get(i);
                source.append("            case ").append(i).append(" -> new ").append(typeName).append("(");
                for (var j = 0; j < parameters.size(); j++) {
                    if (j > 0) source.append(", ");
                    source.append(nullSafeCast(parameters.get(j).type(), "values[" + j + "]"));
                }
                source.append(");\n");
            }
            source.append("            default -> throw new IllegalArgumentException(\"未知的构造器下标：\" + constructor);\n")
                    .append("        };\n")
                    .append("    }\n");
        }
        source.append("}\n");
        return source.toString();
    }

    static String metaSource(Class<?> qType, List<Field> fields, String className) {
        var qTypeName = qType.getCanonicalName();
        var source = new StringBuilder();
        source.append("package ").append(qType.getPackageName()).append(";\n\n")
                .append("import com.querydsl.core.types.Expression;\n")
                .append("import io.github.dengchen2020.jpa.querydsl.aot.EntityMeta;\n")
                .append("import org.springframework.aot.generate.Generated;\n\n")
                .append("/** 构建期生成：Q 类字段元数据，直接读取字段，运行期不反射。 */\n")
                .append("@Generated\n")
                .append("public final class ").append(simpleName(className)).append(" implements EntityMeta {\n\n")
                .append("    private final ").append(qTypeName).append(" path;\n\n")
                .append("    public ").append(simpleName(className)).append("(").append(qTypeName).append(" path) {\n")
                .append("        this.path = path;\n")
                .append("    }\n\n")
                .append("    @Override\n")
                .append("    public Expression<?> field(String name) {\n")
                .append("        return switch (name) {\n");
        for (var field : fields) {
            source.append("            case ").append(quote(field.getName())).append(" -> ")
                    .append(fieldAccess(field, qTypeName)).append(";\n");
        }
        source.append("            default -> null;\n")
                .append("        };\n")
                .append("    }\n}\n");
        return source.toString();
    }

    static String projectionRegistrySource(String packageName, String simpleName, Map<Class<?>, String> creators,
                                           Map<Class<?>, Map<Class<?>, String>> plans) {
        var source = new StringBuilder();
        source.append("package ").append(packageName).append(";\n\n")
                .append("import io.github.dengchen2020.jpa.querydsl.aot.ProjectionCreator;\n")
                .append("import io.github.dengchen2020.jpa.querydsl.aot.ProjectionPlan;\n")
                .append("import io.github.dengchen2020.jpa.querydsl.aot.ProjectionRegistry;\n")
                .append("import java.util.Map;\n")
                .append("import org.springframework.aot.generate.Generated;\n\n")
                .append("/** 构建期生成：投影工厂注册表。 */\n")
                .append("@Generated\n")
                .append("public final class ").append(simpleName).append(" implements ProjectionRegistry {\n\n")
                .append("    private static final Map<Class<?>, ProjectionCreator<?>> CREATORS = Map.ofEntries(");
        var first = true;
        for (var entry : creators.entrySet()) {
            if (!first) source.append(", ");
            first = false;
            source.append("Map.entry(").append(entry.getKey().getCanonicalName()).append(".class, new ")
                    .append(entry.getValue()).append("())");
        }
        source.append(");\n\n")
                .append("    private static final Map<Class<?>, Map<Class<?>, ProjectionPlan>> PLANS = Map.ofEntries(");
        first = true;
        for (var byPathType : plans.entrySet()) {
            if (!first) source.append(", ");
            first = false;
            source.append("Map.entry(").append(byPathType.getKey().getCanonicalName()).append(".class, Map.ofEntries(");
            var inner = true;
            for (var entry : byPathType.getValue().entrySet()) {
                if (!inner) source.append(", ");
                inner = false;
                source.append("Map.entry(").append(entry.getKey().getCanonicalName()).append(".class, new ")
                        .append(entry.getValue()).append("())");
            }
            source.append("))");
        }
        source.append(");\n\n")
                .append("    @Override\n")
                .append("    public ProjectionCreator<?> creator(Class<?> type) {\n")
                .append("        return CREATORS.get(type);\n")
                .append("    }\n\n")
                .append("    @Override\n")
                .append("    public ProjectionPlan plan(Class<?> type, Class<?> pathType) {\n")
                .append("        var byPathType = PLANS.get(type);\n")
                .append("        return byPathType != null ? byPathType.get(pathType) : null;\n")
                .append("    }\n}\n");
        return source.toString();
    }

    static String entityMetaRegistrySource(String packageName, String simpleName, Map<Class<?>, String> metas) {
        var source = new StringBuilder();
        source.append("package ").append(packageName).append(";\n\n")
                .append("import com.querydsl.core.types.EntityPath;\n")
                .append("import io.github.dengchen2020.jpa.querydsl.aot.EntityMeta;\n")
                .append("import io.github.dengchen2020.jpa.querydsl.aot.EntityMetaRegistry;\n")
                .append("import org.springframework.aot.generate.Generated;\n\n")
                .append("/** 构建期生成：Q 类字段元数据注册表。 */\n")
                .append("@Generated\n")
                .append("public final class ").append(simpleName).append(" implements EntityMetaRegistry {\n\n")
                .append("    @Override\n")
                .append("    public EntityMeta meta(EntityPath<?> path) {\n");
        for (var entry : metas.entrySet()) {
            source.append("        if (path instanceof ").append(entry.getKey().getCanonicalName())
                    .append(" q) return new ").append(entry.getValue()).append("(q);\n");
        }
        source.append("        return null;\n")
                .append("    }\n}\n");
        return source.toString();
    }

    static String entityPathResolverSource(String packageName, String simpleName, Map<Class<?>, String> paths) {
        var source = new StringBuilder();
        source.append("package ").append(packageName).append(";\n\n")
                .append("import com.querydsl.core.types.EntityPath;\n")
                .append("import org.springframework.aot.generate.Generated;\n")
                .append("import org.springframework.data.querydsl.EntityPathResolver;\n")
                .append("import org.springframework.data.querydsl.SimpleEntityPathResolver;\n\n")
                .append("/** 构建期生成：实体与 Q 类静态常量映射，未命中时回退反射实现。 */\n")
                .append("@Generated\n")
                .append("public final class ").append(simpleName).append(" implements EntityPathResolver {\n\n")
                .append("    @Override\n")
                .append("    @SuppressWarnings(\"unchecked\")\n")
                .append("    public <T> EntityPath<T> createPath(Class<T> domainClass) {\n");
        for (var entry : paths.entrySet()) {
            source.append("        if (domainClass == ").append(entry.getKey().getCanonicalName())
                    .append(".class) return (EntityPath<T>) ").append(entry.getValue()).append(";\n");
        }
        source.append("        return SimpleEntityPathResolver.INSTANCE.createPath(domainClass);\n")
                .append("    }\n}\n");
        return source.toString();
    }

    static String installerSource(String packageName, String simpleName, String projectionRegistry,
                                  String entityMetaRegistry) {
        return "package " + packageName + ";\n\n"
                + "import org.springframework.aot.generate.Generated;\n\n"
                + "/** 构建期生成：安装投影注册表。 */\n"
                + "@Generated\n"
                + "public final class " + simpleName + " {\n\n"
                + "    public static void install() {\n"
                + "        DcProjections.install(new " + projectionRegistry + "(), new " + entityMetaRegistry + "());\n"
                + "    }\n}\n";
    }

    private static String fieldAccess(Field field, String qTypeName) {
        return Modifier.isStatic(field.getModifiers()) ? qTypeName + "." + field.getName() : "path." + field.getName();
    }

    private static String cast(Class<?> type, String value) {
        if (!type.isPrimitive()) return "(" + type.getCanonicalName() + ") " + value;
        return "((" + wrapper(type) + ") " + value + ")." + unbox(type) + "()";
    }

    /**
     * 与 {@code ConstructorExpression} 的 {@code PrimitiveTransformer} 一致：基本类型参数为 null 时取默认值
     */
    private static String nullSafeCast(Class<?> type, String value) {
        if (!type.isPrimitive()) return "(" + type.getCanonicalName() + ") " + value;
        return "(" + value + " == null ? " + defaultValue(type) + " : ((" + wrapper(type) + ") " + value + ")."
                + unbox(type) + "())";
    }

    private static String defaultValue(Class<?> type) {
        if (type == boolean.class) return "false";
        if (type == char.class) return "'\\0'";
        if (type == byte.class) return "(byte) 0";
        if (type == short.class) return "(short) 0";
        if (type == int.class) return "0";
        if (type == long.class) return "0L";
        if (type == float.class) return "0.0F";
        return "0.0";
    }

    private static String classLiteral(Class<?> type) {
        return type.getCanonicalName() + ".class";
    }

    private static String boxedName(Class<?> type) {
        return type.isPrimitive() ? wrapper(type) : type.getCanonicalName();
    }

    /**
     * 优先复用 Q 类已有的静态常量，避免额外分配实例
     */
    private static String pathReference(Class<?> qType, String qTypeName) {
        var field = pathField(qType);
        return field != null ? qTypeName + "." + field.getName() : "new " + qTypeName + "(\"dc\")";
    }

    /**
     * 与 {@code SimpleEntityPathResolver} 相同的静态字段查找规则，只取 public 字段以便跨包引用
     */
    static @Nullable Field pathField(Class<?> qType) {
        for (var type = qType; type != null && type != Object.class; type = type.getSuperclass()) {
            for (var field : type.getDeclaredFields()) {
                var modifiers = field.getModifiers();
                if (Modifier.isStatic(modifiers) && Modifier.isPublic(modifiers) && field.getType() == type) return field;
            }
        }
        return null;
    }

    private static String wrapper(Class<?> type) {
        if (type == boolean.class) return "java.lang.Boolean";
        if (type == byte.class) return "java.lang.Byte";
        if (type == char.class) return "java.lang.Character";
        if (type == short.class) return "java.lang.Short";
        if (type == int.class) return "java.lang.Integer";
        if (type == long.class) return "java.lang.Long";
        if (type == float.class) return "java.lang.Float";
        return "java.lang.Double";
    }

    private static String unbox(Class<?> type) {
        if (type == boolean.class) return "booleanValue";
        if (type == byte.class) return "byteValue";
        if (type == char.class) return "charValue";
        if (type == short.class) return "shortValue";
        if (type == int.class) return "intValue";
        if (type == long.class) return "longValue";
        if (type == float.class) return "floatValue";
        return "doubleValue";
    }

    private static String simpleName(String className) {
        return className.substring(className.lastIndexOf('.') + 1);
    }

    private static String quote(String value) {
        return '"' + value.replace("\\", "\\\\").replace("\"", "\\\"") + '"';
    }
}
