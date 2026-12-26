package io.github.dengchen2020.core.utils.bean;

import org.springframework.asm.ClassVisitor;
import org.springframework.asm.Type;
import org.springframework.cglib.core.*;

import java.beans.PropertyDescriptor;
import java.security.ProtectionDomain;
import java.util.HashMap;
import java.util.Map;
import java.util.List;
import java.util.Set;

/**
 * 基于 CGLib 字节码生成的高性能 Record 拷贝器，详见：{@link BeanCopier}
 * @author xiaochen
 * @since 2025/3/16
 */
@SuppressWarnings({"rawtypes"})
public abstract class RecordCopier<T> {

    private static final RecordCopierKey KEY_FACTORY =
            (RecordCopierKey) KeyFactory.create(RecordCopierKey.class);
    private static final Type CONVERTER =
            TypeUtils.parseType("io.github.dengchen2020.core.utils.bean.Converter");
    private static final Type RECORD_COPIER =
            TypeUtils.parseType("io.github.dengchen2020.core.utils.bean.RecordCopier");
    private static final Signature COPY =
            new Signature("copy", Constants.TYPE_OBJECT, new Type[]{Constants.TYPE_OBJECT, CONVERTER});
    private static final Signature CONVERT =
            TypeUtils.parseSignature("Object convert(Object, Class, Object, String)");

    interface RecordCopierKey {
        Object newInstance(String source, String target, boolean useConverter);
    }

    public static RecordCopier create(Class source, Class<? extends Record> target, boolean useConverter) {
        Generator gen = new Generator();
        gen.setSource(source);
        gen.setTarget(target);
        gen.setUseConverter(useConverter);
        return gen.create();
    }

    /** 被忽略组件不读取源属性，保留新 Record 的对应零值。 */
    static RecordCopier<?> create(Class<?> source, Class<? extends Record> target, Set<String> ignored) {
        if (ignored.isEmpty()) return create(source, target, false);
        Generator gen = new Generator();
        gen.setSource(source);
        gen.setTarget(target);
        gen.ignored = Set.copyOf(ignored);
        return gen.create();
    }

    abstract public T copy(Object source, Converter converter);

    public static class Generator extends AbstractClassGenerator {
        private static final Source SOURCE = new Source(RecordCopier.class.getName());
        private static final Set<Class<?>> PRIMITIVE_WRAPPERS = Set.of(
                Boolean.class, Byte.class, Short.class, Character.class,
                Integer.class, Long.class, Float.class, Double.class);
        private Class source;
        private Class target;
        private boolean useConverter;
        private Set<String> ignored = Set.of();

        public Generator() {
            super(SOURCE);
        }

        public void setSource(Class source) {
            this.source = source;
            // spring补丁开始
            setContextClass(source);
            setNamePrefix(source.getName());
            // spring补丁结束
        }

        public void setTarget(Class target) {
            this.target = target;
            // spring补丁开始
            setContextClass(target);
            setNamePrefix(target.getName());
            // spring补丁结束
        }

        public void setUseConverter(boolean useConverter) {
            this.useConverter = useConverter;
        }

        public RecordCopier create() {
            Object key = KEY_FACTORY.newInstance(source.getName(), target.getName(), useConverter);
            if (!ignored.isEmpty()) key = List.of(key, ignored);
            return (RecordCopier) super.create(key);
        }

        @Override
        protected ClassLoader getDefaultClassLoader() {
            return source.getClassLoader();
        }

        @Override
        protected ProtectionDomain getProtectionDomain() {
            return ReflectUtils.getProtectionDomain(source);
        }

        @Override
        public void generateClass(ClassVisitor v) {
            var components = target.getRecordComponents();
            var ctorArgTypes = new Type[components.length];
            for (int i = 0; i < components.length; i++) {
                ctorArgTypes[i] = Type.getType(components[i].getType());
            }

            Map<String, PropertyDescriptor> getterMap = new HashMap<>();
            if (source.isRecord()) {
                for (var rc : source.getRecordComponents()) {
                    if (!getterMap.containsKey(rc.getName())) {
                        try {
                            getterMap.put(rc.getName(), new PropertyDescriptor(rc.getName(), rc.getAccessor(), null));
                        } catch (java.beans.IntrospectionException ex) {
                            throw new IllegalArgumentException("Failed to read Record component accessor: " + rc.getName(), ex);
                        }
                    }
                }
            } else {
                var getters = ReflectUtils.getBeanGetters(source);
                for (var getter : getters) {
                    getterMap.put(getter.getName(), getter);
                }
            }
            var ctorSig = new Signature("<init>", Type.VOID_TYPE, ctorArgTypes);

            var sourceType = Type.getType(source);
            var targetType = Type.getType(target);

            var ce = new ClassEmitter(v);
            ce.begin_class(
                    Constants.V1_8,
                    Constants.ACC_PUBLIC,
                    getClassName(),
                    RECORD_COPIER,
                    null,
                    Constants.SOURCE_FILE);

            EmitUtils.null_constructor(ce);

            var e = ce.begin_method(Constants.ACC_PUBLIC, COPY, null);

            var sourceLocal = e.make_local(sourceType);
            e.load_arg(0);
            e.checkcast(sourceType);
            e.store_local(sourceLocal);

            var argLocals = new Local[components.length];
            var readSignatures = new Signature[components.length];
            var isPrimitive = new boolean[components.length];

            for (int i = 0; i < components.length; i++) {
                var componentType = components[i].getType();
                var asmType = ctorArgTypes[i];
                isPrimitive[i] = componentType.isPrimitive();
                var pd = ignored.contains(components[i].getName()) ? null : getterMap.get(components[i].getName());

                argLocals[i] = e.make_local(asmType);
                if (isPrimitive[i]) {
                    switch (componentType.getName()) {
                        case "boolean" -> { e.push(false); e.store_local(argLocals[i]); }
                        case "byte", "int", "short" -> { e.push(0); e.store_local(argLocals[i]); }
                        case "long"    -> { e.push(0L); e.store_local(argLocals[i]); }
                        case "float"   -> { e.push(0F); e.store_local(argLocals[i]); }
                        case "double"  -> { e.push(0D); e.store_local(argLocals[i]); }
                        case "char"    -> { e.push('\0'); e.store_local(argLocals[i]); }
                    }
                } else {
                    e.aconst_null();
                    e.store_local(argLocals[i]);
                }

                if (pd != null && pd.getReadMethod() != null) {
                    readSignatures[i] = ReflectUtils.getMethodInfo(pd.getReadMethod()).getSignature();
                    var componentName = components[i].getName();

                    if (useConverter) {
                        if (isPrimitive[i]) {
                            var afterConvert = e.make_label();
                            var convertedPrim = e.make_local(Constants.TYPE_OBJECT);
                            e.load_arg(1);
                            e.load_local(sourceLocal);
                            e.invoke_virtual(sourceType, readSignatures[i]);
                            e.box(readSignatures[i].getReturnType());
                            EmitUtils.load_class(e, asmType);
                            e.push(componentName);
                            e.push(componentName);
                            e.invoke_interface(CONVERTER, CONVERT);
                            e.store_local(convertedPrim);
                            e.load_local(convertedPrim);
                            e.ifnull(afterConvert);
                            e.load_local(convertedPrim);
                            e.unbox(asmType);
                            e.store_local(argLocals[i]);
                            e.mark(afterConvert);
                        } else {
                            var skipStore = e.make_label();
                            var convertedVal = e.make_local(Constants.TYPE_OBJECT);
                            e.load_arg(1);
                            e.load_local(sourceLocal);
                            e.invoke_virtual(sourceType, readSignatures[i]);
                            EmitUtils.load_class(e, asmType);
                            e.push(componentName);
                            e.push(componentName);
                            e.invoke_interface(CONVERTER, CONVERT);
                            e.store_local(convertedVal);
                            e.load_local(convertedVal);
                            e.ifnull(skipStore);
                            e.load_local(convertedVal);
                            e.checkcast(asmType);
                            e.store_local(argLocals[i]);
                            e.mark(skipStore);
                        }
                    } else if (compatible(pd, components[i])) {
                        if (isPrimitive[i] && pd.getPropertyType().isPrimitive()) {
                            e.load_local(sourceLocal);
                            e.invoke_virtual(sourceType, readSignatures[i]);
                            e.store_local(argLocals[i]);
                        } else if (pd.getPropertyType().isPrimitive() && componentType == String.class) {
                            // 基本类型 → String：直接调用包装类 toString(基本类型)，不装箱也不判空
                            e.load_local(sourceLocal);
                            e.invoke_virtual(sourceType, readSignatures[i]);
                            e.invoke_static(Type.getType(getWrapperType(pd.getPropertyType())), new Signature("toString",
                                    Type.getType(String.class), new Type[]{readSignatures[i].getReturnType()}), false);
                            e.store_local(argLocals[i]);
                        } else {
                            var skipStore = e.make_label();
                            var tmpVal = e.make_local(Constants.TYPE_OBJECT);
                            e.load_local(sourceLocal);
                            e.invoke_virtual(sourceType, readSignatures[i]);
                            e.box(readSignatures[i].getReturnType());
                            e.store_local(tmpVal);
                            e.load_local(tmpVal);
                            e.ifnull(skipStore);
                            e.load_local(tmpVal);
                            if (isTextConvertible(pd.getPropertyType(), componentType)) {
                                if (pd.getPropertyType() == String.class) {
                                    parseText(e, componentType, asmType);
                                } else {
                                    e.invoke_static(Type.getType(String.class), new Signature("valueOf",
                                            Type.getType(String.class), new Type[]{Constants.TYPE_OBJECT}), false);
                                }
                            } else if (isPrimitive[i]) e.unbox_or_zero(asmType);
                            e.store_local(argLocals[i]);
                            e.mark(skipStore);
                        }
                    }
                }
            }

            e.new_instance(targetType);
            e.dup();
            for (int i = 0; i < components.length; i++) {
                e.load_local(argLocals[i]);
            }
            e.invoke_constructor(targetType, ctorSig);

            e.return_value();
            e.end_method();
            ce.end_class();
        }

        @SuppressWarnings("unchecked")
        private static boolean compatible(PropertyDescriptor getter, java.lang.reflect.RecordComponent component) {
            Class getterType = getter.getPropertyType();
            Class componentType = component.getType();
            if (componentType.isAssignableFrom(getterType)) return true;
            if (isPrimitiveWrapperPair(getterType, componentType)) return true;
            return isTextConvertible(getterType, componentType);
        }

        private static boolean isTextConvertible(Class getterType, Class componentType) {
            if (componentType == String.class) {
                return getterType != void.class && (getterType.isPrimitive() || PRIMITIVE_WRAPPERS.contains(getterType));
            }
            if (getterType == String.class) {
                return componentType != void.class && (componentType.isPrimitive() || PRIMITIVE_WRAPPERS.contains(componentType));
            }
            return false;
        }

        /** 栈顶为 Object 类型的源 String，解析为目标基本类型/包装类；格式非法时运行期直接抛出。 */
        private static void parseText(CodeEmitter e, Class componentType, Type asmType) {
            e.checkcast(Type.getType(String.class));
            if (componentType == char.class || componentType == Character.class) {
                e.push(0);
                e.invoke_virtual(Type.getType(String.class), new Signature("charAt", Type.CHAR_TYPE, new Type[]{Type.INT_TYPE}));
                if (componentType == Character.class) e.box(Type.CHAR_TYPE);
                return;
            }
            var primitive = componentType.isPrimitive() ? componentType : primitiveOf(componentType);
            var wrapperType = Type.getType(getWrapperType(primitive));
            if (componentType.isPrimitive()) {
                // 原始类型组件用 parseXxx(String) 直接得原始值，避免 valueOf 装箱再拆箱
                e.invoke_static(wrapperType, new Signature(parseMethodName(primitive), asmType,
                        new Type[]{Type.getType(String.class)}), false);
            } else {
                e.invoke_static(wrapperType, new Signature("valueOf", wrapperType, new Type[]{Type.getType(String.class)}), false);
            }
        }

        private static String parseMethodName(Class primitive) {
            if (primitive == boolean.class) return "parseBoolean";
            if (primitive == byte.class) return "parseByte";
            if (primitive == short.class) return "parseShort";
            if (primitive == int.class) return "parseInt";
            if (primitive == long.class) return "parseLong";
            if (primitive == float.class) return "parseFloat";
            if (primitive == double.class) return "parseDouble";
            throw new IllegalArgumentException("Not a parsable primitive type: " + primitive);
        }

        private static Class primitiveOf(Class wrapperType) {
            if (wrapperType == Integer.class) return int.class;
            if (wrapperType == Long.class) return long.class;
            if (wrapperType == Double.class) return double.class;
            if (wrapperType == Float.class) return float.class;
            if (wrapperType == Boolean.class) return boolean.class;
            if (wrapperType == Byte.class) return byte.class;
            if (wrapperType == Short.class) return short.class;
            if (wrapperType == Character.class) return char.class;
            throw new IllegalArgumentException("Not a primitive wrapper type: " + wrapperType);
        }

        private static boolean isPrimitiveWrapperPair(Class getterType, Class componentType) {
            if (getterType.isPrimitive()) return getWrapperType(getterType) == componentType;
            if (componentType.isPrimitive()) return getWrapperType(componentType) == getterType;
            return false;
        }

        private static Class getWrapperType(Class primitiveType) {
            if (primitiveType == int.class) return Integer.class;
            if (primitiveType == long.class) return Long.class;
            if (primitiveType == double.class) return Double.class;
            if (primitiveType == float.class) return Float.class;
            if (primitiveType == boolean.class) return Boolean.class;
            if (primitiveType == byte.class) return Byte.class;
            if (primitiveType == short.class) return Short.class;
            if (primitiveType == char.class) return Character.class;
            throw new IllegalArgumentException("Not a primitive type: " + primitiveType);
        }

        @Override
        protected Object firstInstance(Class type) {
            return ReflectUtils.newInstance(type);
        }

        @Override
        protected Object nextInstance(Object instance) {
            return instance;
        }

    }
}
